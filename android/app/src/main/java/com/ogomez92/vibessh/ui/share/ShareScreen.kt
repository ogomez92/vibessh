package com.ogomez92.vibessh.ui.share

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.sftp.TransferState
import com.ogomez92.vibessh.ui.common.EmptyState
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.SectionHeader
import com.ogomez92.vibessh.ui.common.appViewModel
import com.ogomez92.vibessh.ui.common.formatBytes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareScreen(uris: List<Uri>, onFinish: () -> Unit) {
    val vm = appViewModel { ShareViewModel(it, uris) }
    val session by vm.chosenSession.collectAsStateWithLifecycle()
    val transfer by vm.transfer.collectAsStateWithLifecycle()

    BackHandler(enabled = session != null && transfer == null) { vm.back() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle(if (session == null) "Upload to a server" else "Choose a folder") },
                navigationIcon = {
                    if (session != null && transfer == null) {
                        IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Choose another server") }
                    } else {
                        IconButton(onClick = onFinish) { Icon(Icons.Filled.Close, contentDescription = "Close") }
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
            if (uris.isEmpty()) {
                EmptyState("Nothing to upload", "The app that shared did not include any files.")
                return@Column
            }
            Text(
                "${uris.size} ${if (uris.size == 1) "item" else "items"}: ${vm.fileNames.joinToString()}",
                modifier = Modifier.padding(16.dp),
            )
            val current = session
            when {
                transfer != null -> UploadProgress(vm, onFinish)
                current == null -> TargetList(vm)
                else -> FolderPicker(vm)
            }
        }
    }
}

@Composable
private fun TargetList(vm: ShareViewModel) {
    val targets by vm.targets.collectAsStateWithLifecycle()
    if (targets.isEmpty()) {
        EmptyState("No servers", "Open VibeSSH and add a server first.")
        return
    }
    SectionHeader("Server")
    LazyColumn {
        items(targets, key = { it.label }) { target ->
            ListItem(
                headlineContent = { Text(target.label) },
                leadingContent = { Icon(Icons.Filled.Dns, contentDescription = null) },
                modifier = Modifier.clickable(onClickLabel = "Upload here") { vm.choose(target) },
            )
            HorizontalDivider()
        }
    }
    Text(
        "Android's share menu can only send files. To upload a whole folder, use \"Upload a folder here\" in the Files tab.",
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(16.dp),
    )
}

@Composable
private fun FolderPicker(vm: ShareViewModel) {
    val state by vm.browser.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Text(state.path ?: state.status.orEmpty(), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp))
        if (state.loading || !state.connected) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
        Button(
            onClick = vm::uploadHere,
            enabled = state.connected && state.path != null,
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) { Text("Upload to ${state.path ?: "this folder"}") }
        LazyColumn(Modifier.weight(1f)) {
            if (state.path != null && state.path != "/") {
                item {
                    ListItem(
                        headlineContent = { Text("Parent folder") },
                        leadingContent = { Icon(Icons.Filled.ArrowUpward, contentDescription = null) },
                        modifier = Modifier.clickable { vm.browser.up() },
                    )
                }
            }
            items(state.entries.filter { it.isDirectory && !it.isHidden }, key = { it.path }) { dir ->
                ListItem(
                    headlineContent = { Text(dir.name) },
                    leadingContent = { Icon(Icons.Filled.Folder, contentDescription = null) },
                    modifier = Modifier.clickable(onClickLabel = "Open folder") { vm.browser.open(dir.path) },
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun UploadProgress(vm: ShareViewModel, onFinish: () -> Unit) {
    val transfer by vm.transfer.collectAsStateWithLifecycle()
    val t = transfer ?: return
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val status = when (t.state) {
            TransferState.Queued -> "Waiting to upload"
            TransferState.Running -> "Uploading: ${formatBytes(t.bytesDone)}" + if (t.bytesTotal > 0) " of ${formatBytes(t.bytesTotal)}" else ""
            TransferState.Done -> "Upload finished"
            TransferState.Failed -> "Upload failed: ${t.message.orEmpty()}"
            TransferState.Cancelled -> "Upload cancelled"
        }
        // Only the final result is a live region, so progress updates do not flood the screen reader.
        Text(
            status,
            style = MaterialTheme.typography.titleMedium,
            modifier = if (t.isFinished) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
        )
        if (!t.isFinished) {
            val progress = t.progress
            if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Keep this screen open until the upload finishes.", style = MaterialTheme.typography.bodySmall)
        } else {
            Button(onClick = onFinish) { Text("Done") }
        }
    }
}
