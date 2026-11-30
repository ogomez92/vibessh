package com.ogomez92.vibessh.sftp

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.ogomez92.vibessh.data.model.newId
import com.ogomez92.vibessh.ssh.SshSession
import com.ogomez92.vibessh.system.AccessibilityAnnouncer
import com.ogomez92.vibessh.system.AppVisibility
import com.ogomez92.vibessh.system.Notifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.SFTPClient
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.EnumSet

enum class TransferDirection { Upload, Download }

enum class TransferState { Queued, Running, Done, Failed, Cancelled }

data class Transfer(
    val id: String,
    val label: String,
    val direction: TransferDirection,
    val state: TransferState = TransferState.Queued,
    val bytesDone: Long = 0,
    /** -1 when unknown, e.g. for folders. */
    val bytesTotal: Long = -1,
    val filesDone: Int = 0,
    val message: String? = null,
) {
    val isFinished: Boolean get() = state == TransferState.Done || state == TransferState.Failed || state == TransferState.Cancelled
    val progress: Float? get() = if (bytesTotal > 0) (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f) else null
}

/** Runs uploads and downloads over SFTP, reporting progress for the UI and the notification. */
class TransferManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val announcer: AccessibilityAnnouncer,
    private val notifier: Notifier,
    private val visibility: AppVisibility,
) {
    private val resolver = context.contentResolver
    private val _transfers = MutableStateFlow<List<Transfer>>(emptyList())
    val transfers: StateFlow<List<Transfer>> = _transfers.asStateFlow()
    val hasActive: Flow<Boolean> = transfers.map { list -> list.any { !it.isFinished } }.distinctUntilChanged()

    private val jobs = mutableMapOf<String, Job>()
    private val parallelism = Semaphore(MAX_PARALLEL)
    private val shareRoot get() = File(context.cacheDir, "shared")

    /** Returns the id of the new transfer. */
    fun upload(session: SshSession, sources: List<Uri>, remoteDirectory: String): String {
        val label = if (sources.size == 1) displayName(sources.first()) else "${sources.size} files"
        val total = sources.sumOf { sizeOf(it).coerceAtLeast(0) }
        return launchTransfer(label, TransferDirection.Upload, total) { progress ->
            val sftp = session.sftp()
            for (uri in sources) {
                val target = RemotePath.join(remoteDirectory, RemotePath.sanitizeName(displayName(uri)))
                uploadStream(sftp, openInput(uri), target, progress)
            }
        }
    }

    /** Uploads a folder picked with the system folder picker, recursively. */
    fun uploadTree(session: SshSession, treeUri: Uri, remoteDirectory: String): String? {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        val name = RemotePath.sanitizeName(root.name ?: "folder")
        return launchTransfer(name, TransferDirection.Upload, -1) { progress ->
            uploadDocumentTree(session.sftp(), root, RemotePath.join(remoteDirectory, name), progress)
        }
    }

    /** Downloads a file or a whole folder into a folder the user granted access to. */
    fun download(session: SshSession, entry: RemoteEntry, destinationTree: Uri) {
        val destination = DocumentFile.fromTreeUri(context, destinationTree)
            ?: throw IOException("The download folder is no longer accessible")
        launchTransfer(entry.name, TransferDirection.Download, if (entry.isDirectory) -1 else entry.size) { progress ->
            downloadInto(session.sftp(), entry, destination, progress)
        }
    }

    /**
     * Downloads [entry] to the app cache and returns an intent that shares it with other apps.
     * Folders are shared as all of the files inside them.
     */
    suspend fun prepareShare(session: SshSession, entry: RemoteEntry): Intent {
        val folder = File(shareRoot, newId()).apply { mkdirs() }
        val id = newId()
        _transfers.update { it + Transfer(id, entry.name, TransferDirection.Download, TransferState.Running, bytesTotal = if (entry.isDirectory) -1 else entry.size) }
        try {
            val files = downloadToCache(session.sftp(), entry, folder, progressFor(id))
            finish(id, TransferState.Done, null)
            return shareIntent(files, entry.name)
        } catch (e: CancellationException) {
            finish(id, TransferState.Cancelled, null)
            throw e
        } catch (e: Exception) {
            finish(id, TransferState.Failed, e.message)
            throw e
        }
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
    }

    fun clearFinished() {
        _transfers.update { list -> list.filterNot { it.isFinished } }
    }

    /** Removes shared copies older than a day; the receiving apps have had time to read them. */
    fun cleanShareCache() {
        scope.launch(Dispatchers.IO) {
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            shareRoot.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
        }
    }

    private fun launchTransfer(
        label: String,
        direction: TransferDirection,
        total: Long,
        work: suspend (progress: Progress) -> Unit,
    ): String {
        val id = newId()
        _transfers.update { it + Transfer(id, label, direction, bytesTotal = total) }
        jobs[id] = scope.launch {
            try {
                parallelism.withPermit {
                    update(id) { it.copy(state = TransferState.Running) }
                    work(progressFor(id))
                }
                finish(id, TransferState.Done, null)
            } catch (e: CancellationException) {
                finish(id, TransferState.Cancelled, null)
            } catch (e: Exception) {
                finish(id, TransferState.Failed, e.message ?: e.javaClass.simpleName)
            } finally {
                jobs.remove(id)
            }
        }
        return id
    }

    private fun finish(id: String, state: TransferState, message: String?) {
        update(id) { it.copy(state = state, message = message) }
        val transfer = _transfers.value.firstOrNull { it.id == id } ?: return
        val verb = if (transfer.direction == TransferDirection.Upload) "Upload" else "Download"
        val text = when (state) {
            TransferState.Done -> "$verb finished: ${transfer.label}"
            TransferState.Failed -> "$verb failed: ${transfer.label}. ${message.orEmpty()}"
            TransferState.Cancelled -> "$verb cancelled: ${transfer.label}"
            else -> return
        }
        if (visibility.isForeground) announcer.announce(text) else notifier.transferFinished(text, message ?: transfer.label)
    }

    private fun update(id: String, transform: (Transfer) -> Transfer) {
        _transfers.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    /** Receives byte counts and finished-file events from the copy loops. */
    private inner class Progress(private val id: String) {
        private var lastReport = 0L
        private var bytes = 0L
        private var files = 0

        fun addBytes(count: Long) {
            bytes += count
            val now = System.currentTimeMillis()
            if (now - lastReport >= PROGRESS_INTERVAL_MS) {
                lastReport = now
                publish()
            }
        }

        fun fileDone() {
            files++
            publish()
        }

        private fun publish() {
            val snapshotBytes = bytes
            val snapshotFiles = files
            update(id) { it.copy(bytesDone = snapshotBytes, filesDone = snapshotFiles) }
        }
    }

    private fun progressFor(id: String) = Progress(id)

    private suspend fun uploadStream(sftp: SFTPClient, input: InputStream, remotePath: String, progress: Progress) =
        withContext(Dispatchers.IO) {
            input.use { source ->
                sftp.open(remotePath, EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)).use { file ->
                    file.RemoteFileOutputStream(0, MAX_UNCONFIRMED).use { copy(source, it, progress) }
                }
            }
            progress.fileDone()
        }

    private suspend fun uploadDocumentTree(sftp: SFTPClient, folder: DocumentFile, remotePath: String, progress: Progress) {
        withContext(Dispatchers.IO) { sftp.mkdirs(remotePath) }
        for (child in folder.listFiles()) {
            val childName = RemotePath.sanitizeName(child.name ?: continue)
            val childPath = RemotePath.join(remotePath, childName)
            if (child.isDirectory) {
                uploadDocumentTree(sftp, child, childPath, progress)
            } else {
                uploadStream(sftp, openInput(child.uri), childPath, progress)
            }
        }
    }

    private suspend fun downloadInto(sftp: SFTPClient, entry: RemoteEntry, folder: DocumentFile, progress: Progress) {
        if (entry.isDirectory) {
            val target = folder.findFile(entry.name)?.takeIf { it.isDirectory } ?: folder.createDirectory(entry.name)
                ?: throw IOException("Cannot create folder ${entry.name}")
            for (child in RemoteFiles.list(sftp, entry.path)) downloadInto(sftp, child, target, progress)
        } else {
            val file = folder.createFile(mimeTypeOf(entry.name), entry.name)
                ?: throw IOException("Cannot create ${entry.name}")
            val output = resolver.openOutputStream(file.uri, "w") ?: throw IOException("Cannot write ${entry.name}")
            downloadStream(sftp, entry.path, output, progress)
        }
    }

    private suspend fun downloadToCache(sftp: SFTPClient, entry: RemoteEntry, folder: File, progress: Progress): List<File> {
        val target = File(folder, RemotePath.sanitizeName(entry.name))
        if (!entry.isDirectory) {
            downloadStream(sftp, entry.path, target.outputStream(), progress)
            return listOf(target)
        }
        target.mkdirs()
        return RemoteFiles.list(sftp, entry.path).flatMap { downloadToCache(sftp, it, target, progress) }
    }

    private suspend fun downloadStream(sftp: SFTPClient, remotePath: String, output: OutputStream, progress: Progress) =
        withContext(Dispatchers.IO) {
            output.use { sink ->
                sftp.open(remotePath).use { file ->
                    file.ReadAheadRemoteFileInputStream(MAX_UNCONFIRMED).use { copy(it, sink, progress) }
                }
            }
            progress.fileDone()
        }

    private suspend fun copy(input: InputStream, output: OutputStream, progress: Progress) {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            progress.addBytes(read.toLong())
        }
    }

    private fun shareIntent(files: List<File>, title: String): Intent {
        require(files.isNotEmpty()) { "Nothing to share in $title" }
        val authority = "${context.packageName}.files"
        val uris = files.map { FileProvider.getUriForFile(context, authority, it) }
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).setType(mimeTypeOf(files.first().name)).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        send.clipData = ClipData.newRawUri(title, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(send, "Share $title")
    }

    private fun openInput(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw IOException("Cannot read $uri")

    fun displayName(uri: Uri): String =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    private fun sizeOf(uri: Uri): Long =
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1
        } ?: -1

    private fun mimeTypeOf(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"

    private companion object {
        const val MAX_PARALLEL = 2
        const val MAX_UNCONFIRMED = 16
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val PROGRESS_INTERVAL_MS = 250L
    }
}
