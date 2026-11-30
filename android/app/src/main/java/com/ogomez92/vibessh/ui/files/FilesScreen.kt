package com.ogomez92.vibessh.ui.files

import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DriveFolderUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.sftp.RemoteEntry
import com.ogomez92.vibessh.sftp.Transfer
import com.ogomez92.vibessh.sftp.TransferDirection
import com.ogomez92.vibessh.sftp.TransferState
import com.ogomez92.vibessh.ui.common.ConfirmDialog
import com.ogomez92.vibessh.ui.common.EmptyState
import com.ogomez92.vibessh.ui.common.SwitchRow
import com.ogomez92.vibessh.ui.common.appViewModel
import com.ogomez92.vibessh.ui.common.formatBytes
import java.util.Date

private sealed interface FileDialog {
    data object NewFolder : FileDialog
    data class Rename(val entry: RemoteEntry) : FileDialog
    data class Delete(val entry: RemoteEntry) : FileDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(onOpenServers: () -> Unit) {
    val vm = appViewModel { FilesViewModel(it) }
    val state by vm.browser.state.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val transfers by vm.transfers.collectAsStateWithLifecycle()
    val showHidden by vm.showHidden.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var dialog by remember { mutableStateOf<FileDialog?>(null) }
    var pendingDownload by remember { mutableStateOf<RemoteEntry?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.upload(it) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::uploadFolder) }
    val pickDownloadFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            vm.onDownloadFolderChosen(uri, pendingDownload)
        }
        pendingDownload = null
    }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                is FilesEvent.Message -> snackbar.showSnackbar(event.text)
                is FilesEvent.LaunchShare -> context.startActivity(event.intent)
                is FilesEvent.ChooseDownloadFolder -> {
                    pendingDownload = event.entry
                    snackbar.showSnackbar("Choose a folder on this device for downloads")
                    pickDownloadFolder.launch(null)
                }
            }
        }
    }
    // Uploads land in the folder on screen; show them when they finish.
    val finishedUploads = transfers.count { it.direction == TransferDirection.Upload && it.state == TransferState.Done }
    LaunchedEffect(finishedUploads) { if (finishedUploads > 0) vm.onTransfersChanged() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
                        Text("Files", style = MaterialTheme.typography.titleMedium)
                        Text(state.path ?: state.status ?: "", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                },
                actions = {
                    if (state.connected) {
                        IconButton(onClick = vm.browser::up, enabled = state.path != "/") {
                            Icon(Icons.Filled.ArrowUpward, contentDescription = "Parent folder")
                        }
                        IconButton(onClick = vm.browser::refresh) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
                        IconButton(onClick = { pickFiles.launch(arrayOf("*/*")) }) {
                            Icon(Icons.Filled.Upload, contentDescription = "Upload files here")
                        }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More file options") }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("New folder") },
                                    leadingIcon = { Icon(Icons.Filled.CreateNewFolder, null) },
                                    onClick = { menuOpen = false; dialog = FileDialog.NewFolder },
                                )
                                DropdownMenuItem(
                                    text = { Text("Upload a folder here") },
                                    leadingIcon = { Icon(Icons.Filled.DriveFolderUpload, null) },
                                    onClick = { menuOpen = false; pickFolder.launch(null) },
                                )
                                DropdownMenuItem(
                                    text = { Text(if (showHidden) "Hide hidden files" else "Show hidden files") },
                                    onClick = { menuOpen = false; vm.setShowHidden(!showHidden) },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            if (sessions.isEmpty()) {
                EmptyState(
                    title = "Not connected",
                    message = "Connect to a server to browse, upload and download its files.",
                    action = { Button(onClick = onOpenServers) { Text("Go to servers") } },
                )
                return@Column
            }
            if (sessions.size > 1) {
                PrimaryScrollableTabRow(selectedTabIndex = sessions.indexOf(state.session).coerceAtLeast(0), edgePadding = 8.dp) {
                    sessions.forEach { s ->
                        Tab(selected = s == state.session, onClick = { vm.selectSession(s.id) }, text = { Text(s.profile.displayName) })
                    }
                }
            }
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
            if (!state.connected) {
                Text(state.status.orEmpty(), modifier = Modifier.padding(16.dp))
            }

            val visible = if (showHidden) state.entries else state.entries.filterNot { it.isHidden }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .onKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Backspace) {
                            vm.browser.up()
                            true
                        } else {
                            false
                        }
                    },
            ) {
                if (state.connected && visible.isEmpty() && !state.loading) {
                    item { Text("This folder is empty.", modifier = Modifier.padding(16.dp)) }
                }
                items(visible, key = { it.path }) { entry ->
                    FileItem(
                        entry = entry,
                        onOpen = { vm.browser.open(entry.path) },
                        onDownload = { vm.download(entry) },
                        onShare = { vm.share(entry) },
                        onRename = { dialog = FileDialog.Rename(entry) },
                        onDelete = { dialog = FileDialog.Delete(entry) },
                        onCopyPath = { vm.copyPath(entry) },
                    )
                    HorizontalDivider()
                }
            }
            if (transfers.isNotEmpty()) {
                TransfersPanel(transfers, onCancel = vm::cancelTransfer, onClear = vm::clearFinishedTransfers)
            }
        }
    }

    when (val d = dialog) {
        FileDialog.NewFolder -> NameDialog("New folder", "Folder name", "", "Create", { vm.createFolder(it) }) { dialog = null }
        is FileDialog.Rename -> NameDialog("Rename ${d.entry.name}", "New name", d.entry.name, "Rename", { vm.rename(d.entry, it) }) { dialog = null }
        is FileDialog.Delete -> ConfirmDialog(
            title = "Delete ${d.entry.name}?",
            message = if (d.entry.isDirectory && !d.entry.isSymlink) "The folder and everything inside it will be deleted from the server." else "The file will be deleted from the server.",
            confirmLabel = "Delete",
            onConfirm = { vm.delete(d.entry) },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun FileItem(
    entry: RemoteEntry,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onCopyPath: () -> Unit,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    val date = remember(entry.modifiedAt) { DateFormat.getMediumDateFormat(context).format(Date(entry.modifiedAt)) }
    val kind = when {
        entry.isDirectory && entry.isSymlink -> "Folder link"
        entry.isDirectory -> "Folder"
        entry.isSymlink -> "Link, ${formatBytes(entry.size)}"
        else -> formatBytes(entry.size)
    }
    val actions = listOf(
        "Download" to onDownload,
        "Share" to onShare,
        "Rename" to onRename,
        "Delete" to onDelete,
        "Copy path" to onCopyPath,
    )
    ListItem(
        headlineContent = { Text(entry.name) },
        supportingContent = { Text("$kind, modified $date") },
        leadingContent = {
            Icon(if (entry.isDirectory) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null)
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Actions for ${entry.name}")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    actions.forEach { (label, action) ->
                        DropdownMenuItem(text = { Text(label) }, onClick = { menuOpen = false; action() })
                    }
                }
            }
        },
        modifier = Modifier
            .clickable(onClickLabel = if (entry.isDirectory) "Open folder" else "Show actions") {
                if (entry.isDirectory) onOpen() else menuOpen = true
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.F2 -> onRename()
                    Key.Delete -> onDelete()
                    else -> return@onKeyEvent false
                }
                true
            }
            .semantics {
                customActions = actions.map { (label, action) -> CustomAccessibilityAction(label) { action(); true } }
            },
    )
}

@Composable
private fun TransfersPanel(transfers: List<Transfer>, onCancel: (String) -> Unit, onClear: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Transfers", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).semantics { heading() })
                if (transfers.any { it.isFinished }) TextButton(onClick = onClear) { Text("Clear finished") }
            }
            LazyColumn(Modifier.heightIn(max = 180.dp)) {
                items(transfers.asReversed(), key = { it.id }) { transfer ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("${if (transfer.direction == TransferDirection.Upload) "Upload" else "Download"}: ${transfer.label}")
                            Text(transfer.statusText(), style = MaterialTheme.typography.bodySmall)
                            if (transfer.state == TransferState.Running) {
                                val progress = transfer.progress
                                if (progress != null) {
                                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                                } else {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                            }
                        }
                        if (!transfer.isFinished) {
                            IconButton(onClick = { onCancel(transfer.id) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Cancel ${transfer.label}")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun Transfer.statusText(): String = when (state) {
    TransferState.Queued -> "Waiting"
    TransferState.Running -> buildString {
        append(formatBytes(bytesDone))
        if (bytesTotal > 0) append(" of ${formatBytes(bytesTotal)}")
        if (filesDone > 0) append(", $filesDone files")
    }
    TransferState.Done -> "Finished"
    TransferState.Failed -> "Failed: ${message.orEmpty()}"
    TransferState.Cancelled -> "Cancelled"
}

@Composable
fun NameDialog(
    title: String,
    label: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(label) }, singleLine = true)
        },
        confirmButton = {
            TextButton(
                enabled = value.isNotBlank(),
                onClick = {
                    onConfirm(value.trim())
                    onDismiss()
                },
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
