package com.ogomez92.vibessh.ui.files

import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ogomez92.vibessh.AppContainer
import com.ogomez92.vibessh.sftp.RemoteEntry
import com.ogomez92.vibessh.sftp.RemoteFiles
import com.ogomez92.vibessh.sftp.RemotePath
import com.ogomez92.vibessh.sftp.Transfer
import com.ogomez92.vibessh.ssh.SshSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface FilesEvent {
    data class Message(val text: String) : FilesEvent
    data class LaunchShare(val intent: Intent) : FilesEvent
    /** The user must pick where downloads go before [entry] can be saved. */
    data class ChooseDownloadFolder(val entry: RemoteEntry) : FilesEvent
}

class FilesViewModel(private val container: AppContainer) : ViewModel() {
    val browser = RemoteBrowser(viewModelScope).also { it.bind(container.sessions.activeSession) }
    val sessions: StateFlow<List<SshSession>> = container.sessions.sessions
    val transfers: StateFlow<List<Transfer>> = container.transfers.transfers
    val showHidden: StateFlow<Boolean> = container.currentSettings.map { it.showHiddenFiles }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _events = MutableSharedFlow<FilesEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<FilesEvent> = _events.asSharedFlow()

    private val session: SshSession? get() = browser.state.value.session
    private val currentPath: String? get() = browser.state.value.path

    fun selectSession(id: String) = container.sessions.select(id)

    fun setShowHidden(show: Boolean) {
        viewModelScope.launch { container.settings.update { it.copy(showHiddenFiles = show) } }
    }

    fun createFolder(name: String) = sftpAction("Created folder $name") { sftp ->
        sftp.mkdir(RemotePath.join(requireNotNull(currentPath), RemotePath.sanitizeName(name)))
    }

    fun rename(entry: RemoteEntry, newName: String) = sftpAction("Renamed to $newName") { sftp ->
        val parent = RemotePath.parent(entry.path) ?: "/"
        sftp.rename(entry.path, RemotePath.join(parent, RemotePath.sanitizeName(newName)))
    }

    fun delete(entry: RemoteEntry) {
        val active = session ?: return
        viewModelScope.launch {
            runReporting("Deleted ${entry.name}") { RemoteFiles.deleteRecursively(active.sftp(), entry) }
            browser.refresh()
        }
    }

    fun copyPath(entry: RemoteEntry) {
        container.clipboard.copy("Remote path", entry.path)
        _events.tryEmit(FilesEvent.Message("Path copied"))
    }

    fun download(entry: RemoteEntry) {
        val folder = container.currentSettings.value.downloadTreeUri
        if (folder == null) {
            _events.tryEmit(FilesEvent.ChooseDownloadFolder(entry))
            return
        }
        val active = session ?: return
        try {
            container.transfers.download(active, entry, folder.toUri())
            _events.tryEmit(FilesEvent.Message("Downloading ${entry.name}"))
        } catch (e: Exception) {
            _events.tryEmit(FilesEvent.Message("${e.message}. Choose the download folder again in Settings."))
        }
    }

    /** Called after the user granted a download folder; remembers it and resumes the download. */
    fun onDownloadFolderChosen(uri: Uri, pending: RemoteEntry?) {
        viewModelScope.launch {
            container.settings.update { it.copy(downloadTreeUri = uri.toString()) }
            pending?.let { download(it) }
        }
    }

    fun share(entry: RemoteEntry) {
        val active = session ?: return
        viewModelScope.launch {
            _events.tryEmit(FilesEvent.Message("Preparing ${entry.name} for sharing"))
            try {
                _events.tryEmit(FilesEvent.LaunchShare(container.transfers.prepareShare(active, entry)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _events.tryEmit(FilesEvent.Message("Cannot share ${entry.name}: ${e.message}"))
            }
        }
    }

    fun upload(uris: List<Uri>) {
        val active = session ?: return
        val path = currentPath ?: return
        if (uris.isEmpty()) return
        container.transfers.upload(active, uris, path)
        _events.tryEmit(FilesEvent.Message("Uploading to $path"))
    }

    fun uploadFolder(tree: Uri) {
        val active = session ?: return
        val path = currentPath ?: return
        container.transfers.uploadTree(active, tree, path)
        _events.tryEmit(FilesEvent.Message("Uploading folder to $path"))
    }

    fun cancelTransfer(id: String) = container.transfers.cancel(id)
    fun clearFinishedTransfers() = container.transfers.clearFinished()

    /** Refresh the listing when uploads into the current folder finish. */
    fun onTransfersChanged() = browser.refresh()

    private fun sftpAction(success: String, action: suspend (net.schmizz.sshj.sftp.SFTPClient) -> Unit) {
        val active = session ?: return
        viewModelScope.launch {
            runReporting(success) {
                val sftp = active.sftp()
                withContext(Dispatchers.IO) { action(sftp) }
            }
            browser.refresh()
        }
    }

    private suspend fun runReporting(success: String, block: suspend () -> Unit) {
        try {
            block()
            _events.tryEmit(FilesEvent.Message(success))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _events.tryEmit(FilesEvent.Message("Failed: ${e.message ?: e.javaClass.simpleName}"))
        }
    }
}
