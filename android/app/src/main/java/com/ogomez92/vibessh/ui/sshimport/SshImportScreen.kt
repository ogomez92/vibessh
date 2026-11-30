package com.ogomez92.vibessh.ui.sshimport

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.data.model.DEFAULT_SSH_PORT
import com.ogomez92.vibessh.data.sshimport.PlannedKey
import com.ogomez92.vibessh.data.sshimport.PlannedServer
import com.ogomez92.vibessh.data.sshimport.SshImportPlan
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.SectionHeader
import com.ogomez92.vibessh.ui.common.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SshImportScreen(onBack: () -> Unit, onOpenServers: () -> Unit) {
    val vm = appViewModel { SshImportViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::loadZip) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(vm::loadFolder) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle("Import from .ssh") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            when (val s = state) {
                SshImportState.Choose -> ChooseSource(
                    onZip = { pickZip.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                    onFolder = { pickFolder.launch(null) },
                )
                SshImportState.Working -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
                is SshImportState.Preview -> Preview(vm, s.plan)
                is SshImportState.Done -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(s.result.summary, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    s.result.problems.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                    Button(onClick = onOpenServers) { Text("Go to servers") }
                    OutlinedButton(onClick = vm::startOver) { Text("Import something else") }
                }
                is SshImportState.Failed -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(s.message, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    Button(onClick = vm::startOver) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun ChooseSource(onZip: () -> Unit, onFolder: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Bring in the servers from your OpenSSH config, your private keys and your known hosts. " +
                "Nothing is saved until you review it.",
        )
        Text("On your computer, zip the folder, for example:")
        Text("cd ~ && zip -r ssh.zip .ssh", fontFamily = FontFamily.Monospace)
        Text(
            "Then copy ssh.zip to this phone. Delete the zip afterwards: it contains your private keys.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(onClick = onZip) { Text("Choose a .zip file") }
        OutlinedButton(onClick = onFolder) { Text("Choose a folder instead") }
    }
}

@Composable
private fun Preview(vm: SshImportViewModel, plan: SshImportPlan) {
    val choices by vm.choices.collectAsStateWithLifecycle()
    val missingUsers = vm.missingUsers(plan, choices)
    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
        if (plan.servers.isNotEmpty()) {
            item { SectionHeader("Servers (${plan.servers.size})") }
            items(plan.servers, key = { "server-${it.alias}" }) { server ->
                ServerRow(
                    server = server,
                    selected = server.alias in choices.selectedServers,
                    userName = choices.userNames[server.alias].orEmpty(),
                    onToggle = { vm.toggleServer(server.alias) },
                    onUserName = { vm.setUserName(server.alias, it) },
                )
                HorizontalDivider()
            }
        }
        if (plan.keys.isNotEmpty()) {
            item { SectionHeader("Keys (${plan.keys.size})") }
            items(plan.keys, key = { "key-${it.path}" }) { key ->
                KeyRow(key, choices.passphrases[key.path].orEmpty()) { vm.setPassphrase(key.path, it) }
                HorizontalDivider()
            }
        }
        if (plan.knownHosts.isNotEmpty()) {
            item { SectionHeader("Known hosts") }
            item {
                Text(
                    "${plan.knownHosts.size} trusted host keys will be added, so those servers connect without a fingerprint question.",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
        if (plan.warnings.isNotEmpty()) {
            item { SectionHeader("Notes") }
            items(plan.warnings) { Text(it, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (missingUsers.isNotEmpty()) {
                    Text(
                        "Enter a user name for ${missingUsers.joinToString()}, or untick ${if (missingUsers.size == 1) "it" else "them"}.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Button(onClick = vm::import, enabled = missingUsers.isEmpty()) { Text("Import") }
            }
        }
    }
}

@Composable
private fun ServerRow(
    server: PlannedServer,
    selected: Boolean,
    userName: String,
    onToggle: () -> Unit,
    onUserName: (String) -> Unit,
) {
    val address = buildString {
        append(server.user?.let { "$it@" } ?: "")
        append(server.host)
        if (server.port != DEFAULT_SSH_PORT) append(":${server.port}")
    }
    val login = server.keyPath?.let { "key $it" } ?: "password"
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = selected, onCheckedChange = null)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(server.alias, style = MaterialTheme.typography.bodyLarge)
                Text("$address, $login", style = MaterialTheme.typography.bodyMedium)
                server.duplicateOf?.let { Text("Already saved as $it", style = MaterialTheme.typography.bodySmall) }
                server.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (selected && server.user == null) {
            OutlinedTextField(
                value = userName,
                onValueChange = onUserName,
                label = { Text("User name for ${server.alias}") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun KeyRow(key: PlannedKey, passphrase: String, onPassphrase: (String) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(key.path, style = MaterialTheme.typography.bodyLarge)
        Text(
            when {
                !key.encrypted -> "Ready to import"
                key.needsPassphrase -> "Protected by a passphrase and has no .pub file: enter the passphrase to import it, or it will be skipped."
                else -> "Protected by a passphrase; you will be asked for it when connecting."
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        if (key.needsPassphrase) {
            OutlinedTextField(
                value = passphrase,
                onValueChange = onPassphrase,
                label = { Text("Passphrase for ${key.path}") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
