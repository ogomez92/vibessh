package com.ogomez92.vibessh.ui.macros

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.SwitchRow
import com.ogomez92.vibessh.ui.common.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacroEditScreen(macroId: String?, onDone: () -> Unit, onAddServer: () -> Unit) {
    val vm = appViewModel(key = "macro-edit-$macroId") { MacroEditViewModel(it, macroId) }
    val form by vm.form.collectAsStateWithLifecycle()
    val servers by vm.servers.collectAsStateWithLifecycle()
    var serverMenu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle(if (vm.isNew) "New macro" else "Edit macro") },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = { TextButton(onClick = { vm.save(onDone) }) { Text("Save") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val nameError = form.nameError.takeIf { form.showErrors }
            OutlinedTextField(
                value = form.name,
                onValueChange = { v -> vm.edit { it.copy(name = v) } },
                label = { Text("Name") },
                singleLine = true,
                isError = nameError != null,
                supportingText = nameError?.let { { Text(it) } },
                modifier = Modifier.fillMaxWidth().semantics { if (nameError != null) error(nameError) },
            )

            val serverError = form.serverError.takeIf { form.showErrors }
            ExposedDropdownMenuBox(expanded = serverMenu, onExpandedChange = { serverMenu = it }) {
                OutlinedTextField(
                    value = servers.firstOrNull { it.id == form.serverId }?.displayName.orEmpty(),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Server") },
                    placeholder = { Text(if (servers.isEmpty()) "No saved servers" else "Choose a server") },
                    isError = serverError != null,
                    supportingText = serverError?.let { { Text(it) } },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(serverMenu) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(expanded = serverMenu, onDismissRequest = { serverMenu = false }) {
                    servers.forEach { server ->
                        DropdownMenuItem(text = { Text(server.displayName) }, onClick = {
                            vm.edit { it.copy(serverId = server.id) }
                            serverMenu = false
                        })
                    }
                }
            }
            if (servers.isEmpty()) OutlinedButton(onClick = onAddServer) { Text("Add a server") }

            val commandError = form.commandError.takeIf { form.showErrors }
            OutlinedTextField(
                value = form.command,
                onValueChange = { v -> vm.edit { it.copy(command = v) } },
                label = { Text("Command") },
                isError = commandError != null,
                supportingText = { Text(commandError ?: "Runs in a non-interactive shell. Exit code 0 means success.") },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                minLines = 3,
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).semantics { if (commandError != null) error(commandError) },
            )

            val timeoutError = form.timeoutError.takeIf { form.showErrors }
            OutlinedTextField(
                value = form.timeoutSeconds,
                onValueChange = { v -> vm.edit { it.copy(timeoutSeconds = v.filter(Char::isDigit)) } },
                label = { Text("Time limit in seconds") },
                singleLine = true,
                isError = timeoutError != null,
                supportingText = timeoutError?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow(
                title = "Run with a terminal (TTY)",
                description = "Needed by sudo on servers that require a TTY, and by programs that change their output " +
                    "without one. Errors then appear mixed with the normal output, and a command that waits " +
                    "for input (like a password prompt) waits until the time limit.",
                checked = form.useTty,
                onCheckedChange = { v -> vm.edit { it.copy(useTty = v) } },
            )
            Text(
                "Tip: macros run without asking questions when the server has a saved password or a key without a passphrase.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = { vm.save(onDone) }) { Text("Save macro") }
        }
    }
}
