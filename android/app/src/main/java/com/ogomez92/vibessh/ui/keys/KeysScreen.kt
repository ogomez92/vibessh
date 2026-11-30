package com.ogomez92.vibessh.ui.keys

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.data.model.SshKey
import com.ogomez92.vibessh.ui.common.EmptyState
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.SwitchRow
import com.ogomez92.vibessh.ui.common.appViewModel
import com.ogomez92.vibessh.ui.files.NameDialog
import kotlinx.coroutines.launch

private sealed interface KeyDialog {
    data object Generate : KeyDialog
    data class Import(val initialText: String) : KeyDialog
    data class Delete(val key: SshKey, val usedBy: List<String>) : KeyDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeysScreen(onBack: () -> Unit) {
    val vm = appViewModel { KeysViewModel(it) }
    val keys by vm.keys.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var dialog by remember { mutableStateOf<KeyDialog?>(null) }
    var addMenu by remember { mutableStateOf(false) }

    val pickKeyFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = vm.readKeyFile(uri)
                if (text == null) snackbar.showSnackbar("That file could not be read as a key") else dialog = KeyDialog.Import(text)
            }
        }
    }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { ScreenTitle("SSH keys") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
        floatingActionButton = {
            Box {
                ExtendedFloatingActionButton(
                    onClick = { addMenu = true },
                    // The extended FAB hides its text from screen readers; the icon carries the name.
                icon = { Icon(Icons.Filled.Add, contentDescription = "Add key") },
                    text = { Text("Add key") },
                )
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    DropdownMenuItem(text = { Text("Generate a new Ed25519 key") }, onClick = { addMenu = false; dialog = KeyDialog.Generate })
                    DropdownMenuItem(text = { Text("Import from a file") }, onClick = { addMenu = false; pickKeyFile.launch(arrayOf("*/*")) })
                    DropdownMenuItem(text = { Text("Paste a private key") }, onClick = { addMenu = false; dialog = KeyDialog.Import("") })
                }
            }
        },
    ) { padding ->
        val list = keys ?: return@Scaffold
        if (list.isEmpty()) {
            EmptyState(
                title = "No SSH keys",
                message = "Generate a key here and add its public key to the server, or import an existing private key.",
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            items(list, key = { it.id }) { key ->
                KeyItem(
                    key = key,
                    onCopy = { vm.copyPublicKey(key) },
                    onShare = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, key.publicKey)
                        context.startActivity(Intent.createChooser(send, "Share public key"))
                    },
                    onDelete = { scope.launch { dialog = KeyDialog.Delete(key, vm.serversUsing(key)) } },
                )
                HorizontalDivider()
            }
        }
    }

    when (val d = dialog) {
        KeyDialog.Generate -> NameDialog("Generate key", "Key name", "", "Generate", vm::generate) { dialog = null }
        is KeyDialog.Import -> ImportKeyDialog(
            initialText = d.initialText,
            onImport = { name, text, passphrase, remember -> vm.import(name, text, passphrase, remember) },
            onDismiss = { dialog = null },
        )
        is KeyDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Delete ${d.key.name}?") },
            text = {
                Text(
                    if (d.usedBy.isEmpty()) "The private key will be erased from this device. Make sure you have a backup."
                    else "These servers use this key and will not be able to log in: ${d.usedBy.joinToString()}."
                )
            },
            confirmButton = { TextButton(onClick = { vm.delete(d.key); dialog = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
        )
        null -> Unit
    }
}

@Composable
private fun KeyItem(key: SshKey, onCopy: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    val actions = listOf("Copy public key" to onCopy, "Share public key" to onShare, "Delete" to onDelete)
    ListItem(
        headlineContent = { Text(key.name) },
        supportingContent = {
            Column {
                Text(key.type + if (key.encrypted) ", passphrase protected" else "")
                Text(key.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        },
        leadingContent = { Icon(Icons.Filled.Key, contentDescription = null) },
        trailingContent = {
            Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Actions for key ${key.name}") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    actions.forEach { (label, action) -> DropdownMenuItem(text = { Text(label) }, onClick = { menuOpen = false; action() }) }
                }
            }
        },
        modifier = Modifier.semantics {
            customActions = actions.map { (label, action) -> CustomAccessibilityAction(label) { action(); true } }
        },
    )
}

@Composable
private fun ImportKeyDialog(
    initialText: String,
    onImport: suspend (name: String, text: String, passphrase: String?, remember: Boolean) -> String?,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var text by remember { mutableStateOf(initialText) }
    var passphrase by remember { mutableStateOf("") }
    var remember by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import private key") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Key name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Private key (PEM, OpenSSH or PuTTY)") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 240.dp),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Passphrase, if the key has one") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (passphrase.isNotEmpty()) {
                    SwitchRow(title = "Remember passphrase", checked = remember, onCheckedChange = { remember = it })
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && text.isNotBlank(),
                onClick = {
                    scope.launch {
                        error = onImport(name.trim(), text, passphrase.ifEmpty { null }, remember)
                        if (error == null) onDismiss()
                    }
                },
            ) { Text("Import") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
