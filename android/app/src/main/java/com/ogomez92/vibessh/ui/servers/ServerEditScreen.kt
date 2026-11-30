package com.ogomez92.vibessh.ui.servers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.data.model.AuthMethod
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.SwitchRow
import com.ogomez92.vibessh.ui.common.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerEditScreen(serverId: String?, onDone: () -> Unit, onConnected: () -> Unit, onManageKeys: () -> Unit) {
    val vm = appViewModel(key = "server-edit-$serverId") { ServerEditViewModel(it, serverId) }
    val form by vm.form.collectAsStateWithLifecycle()
    val keys by vm.keys.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle(if (vm.isNew) "Add server" else "Edit server") },
                navigationIcon = {
                    IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = { TextButton(onClick = { vm.save { onDone() } }) { Text("Save") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FormField("Name (optional)", form.name, { v -> vm.edit { it.copy(name = v) } }, capitalization = KeyboardCapitalization.Words)
            FormField(
                "Host", form.host, { v -> vm.edit { it.copy(host = v) } },
                error = form.hostError.takeIf { form.showErrors }, keyboardType = KeyboardType.Uri,
            )
            FormField(
                "Port", form.port, { v -> vm.edit { it.copy(port = v.filter(Char::isDigit)) } },
                error = form.portError.takeIf { form.showErrors }, keyboardType = KeyboardType.Number,
            )
            FormField(
                "User name", form.username, { v -> vm.edit { it.copy(username = v) } },
                error = form.usernameError.takeIf { form.showErrors },
            )

            Text("Log in with")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                AuthMethod.entries.forEachIndexed { index, method ->
                    SegmentedButton(
                        selected = form.authMethod == method,
                        onClick = { vm.edit { it.copy(authMethod = method) } },
                        shape = SegmentedButtonDefaults.itemShape(index, AuthMethod.entries.size),
                    ) { Text(if (method == AuthMethod.Password) "Password" else "SSH key") }
                }
            }

            when (form.authMethod) {
                AuthMethod.Password -> {
                    PasswordField(form.password) { v -> vm.edit { it.copy(password = v) } }
                    SwitchRow(
                        title = "Save password",
                        description = "Stored encrypted on this device. Otherwise you are asked on every connection.",
                        checked = form.savePassword,
                        onCheckedChange = { v -> vm.edit { it.copy(savePassword = v) } },
                    )
                }

                AuthMethod.PublicKey -> {
                    KeyPicker(
                        keys = keys.map { it.id to "${it.name} (${it.type})" },
                        selectedId = form.keyId,
                        error = form.keyError.takeIf { form.showErrors },
                        onSelect = { id -> vm.edit { it.copy(keyId = id) } },
                    )
                    OutlinedButton(onClick = onManageKeys) { Text("Manage SSH keys") }
                }
            }

            FormField(
                "Command to run after login (optional)", form.startupCommand,
                { v -> vm.edit { it.copy(startupCommand = v) } },
                supporting = "For example: tmux new -A -s main. A tmux session survives reconnects.",
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { vm.saveAndConnect(onConnected) }) { Text("Save and connect") }
                OutlinedButton(onClick = { vm.save { onDone() } }) { Text("Save") }
            }
        }
    }
}

@Composable
private fun FormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    error: String? = null,
    supporting: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        isError = error != null,
        supportingText = (error ?: supporting)?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            capitalization = capitalization,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { if (error != null) error(error) },
    )
}

@Composable
private fun PasswordField(value: String, onValueChange: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text("Password") },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (visible) "Hide password" else "Show password",
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeyPicker(keys: List<Pair<String, String>>, selectedId: String?, error: String?, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = keys.firstOrNull { it.first == selectedId }?.second ?: ""
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            label = { Text("SSH key") },
            placeholder = { Text(if (keys.isEmpty()) "No keys yet" else "Choose a key") },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            keys.forEach { (id, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    onSelect(id)
                    expanded = false
                })
            }
        }
    }
}
