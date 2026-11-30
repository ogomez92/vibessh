package com.ogomez92.vibessh.ui.servers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.data.model.AuthMethod
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.ui.common.ConfirmDialog
import com.ogomez92.vibessh.ui.common.EmptyState
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(
    onAddServer: () -> Unit,
    onEditServer: (String) -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenFiles: () -> Unit,
    onImport: () -> Unit,
) {
    val vm = appViewModel { ServersViewModel(it) }
    val servers by vm.servers.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<ServerProfile?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle("Servers") },
                actions = {
                    IconButton(onClick = onImport) {
                        Icon(Icons.Filled.FileOpen, contentDescription = "Import from .ssh folder or zip")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddServer,
                // The extended FAB hides its text from screen readers; the icon carries the name.
                icon = { Icon(Icons.Filled.Add, contentDescription = "Add server") },
                text = { Text("Add server") },
            )
        },
    ) { padding ->
        val list = servers ?: return@Scaffold
        if (list.isEmpty()) {
            EmptyState(
                title = "No saved servers",
                message = "Add a server to connect with a password or an SSH key, or import the servers and keys " +
                    "from your computer's .ssh folder. Saved servers stay here between launches.",
                modifier = Modifier.padding(padding),
                action = { OutlinedButton(onClick = onImport) { Text("Import from .ssh") } },
            )
            return@Scaffold
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp), modifier = Modifier.padding(padding)) {
            items(list, key = { it.profile.id }) { row ->
                ServerItem(
                    row = row,
                    onConnect = { newSession ->
                        vm.connect(row.profile, newSession)
                        onOpenTerminal()
                    },
                    onBrowseFiles = {
                        vm.connect(row.profile)
                        onOpenFiles()
                    },
                    onEdit = { onEditServer(row.profile.id) },
                    onDuplicate = { vm.duplicate(row.profile) },
                    onDelete = { pendingDelete = row.profile },
                )
                HorizontalDivider()
            }
        }
    }

    pendingDelete?.let { profile ->
        ConfirmDialog(
            title = "Delete ${profile.displayName}?",
            message = "The saved server and its stored password will be removed. Open sessions stay connected.",
            confirmLabel = "Delete",
            onConfirm = { vm.delete(profile) },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun ServerItem(
    row: ServerRow,
    onConnect: (newSession: Boolean) -> Unit,
    onBrowseFiles: () -> Unit,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    val profile = row.profile
    var menuOpen by remember { mutableStateOf(false) }
    val auth = if (profile.authMethod == AuthMethod.PublicKey) "key" else "password"
    val status = if (row.connected) ", connected" else ""

    ListItem(
        headlineContent = { Text(profile.displayName) },
        supportingContent = { Text("${profile.address}, $auth login$status") },
        leadingContent = {
            Icon(
                if (row.connected) Icons.Filled.Link else Icons.Filled.Dns,
                contentDescription = null,
                tint = if (row.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options for ${profile.displayName}")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Connect") }, onClick = { menuOpen = false; onConnect(false) })
                    DropdownMenuItem(text = { Text("New session") }, onClick = { menuOpen = false; onConnect(true) })
                    DropdownMenuItem(text = { Text("Browse files") }, onClick = { menuOpen = false; onBrowseFiles() })
                    DropdownMenuItem(text = { Text("Edit") }, onClick = { menuOpen = false; onEdit() })
                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuOpen = false; onDuplicate() })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menuOpen = false; onDelete() })
                }
            }
        },
        modifier = Modifier
            .clickable(onClickLabel = if (row.connected) "Open terminal" else "Connect") { onConnect(false) }
            .semantics {
                // Reachable from TalkBack's actions menu without hunting for the overflow button.
                customActions = listOf(
                    CustomAccessibilityAction("New session") { onConnect(true); true },
                    CustomAccessibilityAction("Browse files") { onBrowseFiles(); true },
                    CustomAccessibilityAction("Edit") { onEdit(); true },
                    CustomAccessibilityAction("Duplicate") { onDuplicate(); true },
                    CustomAccessibilityAction("Delete") { onDelete(); true },
                )
            },
    )
}
