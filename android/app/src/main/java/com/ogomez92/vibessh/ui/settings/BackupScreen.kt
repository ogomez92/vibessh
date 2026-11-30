package com.ogomez92.vibessh.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.SectionHeader
import com.ogomez92.vibessh.ui.common.appViewModel
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(onBack: () -> Unit) {
    val vm = appViewModel { BackupViewModel(it) }
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var restorePassword by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }

    fun runTask(task: suspend () -> String) {
        busy = true
        scope.launch {
            result = task()
            busy = false
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) runTask { vm.export(uri, password) }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) runTask { vm.restore(uri, restorePassword) }
    }

    val passwordProblem = when {
        password.length < vm.minPasswordLength -> "Use at least ${vm.minPasswordLength} characters"
        password != confirm -> "The passwords do not match"
        else -> null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle("Backup and restore") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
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
            Text(
                "Saved data is encrypted with a key that never leaves this phone, so it cannot move to a new device on its own. " +
                    "A backup file holds your servers, saved passwords, SSH keys, macros and trusted host keys, encrypted with a password you choose.",
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            result?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }

            SectionHeader("Create a backup")
            PasswordInput("Backup password", password) { password = it }
            PasswordInput("Repeat the password", confirm) { confirm = it }
            if (password.isNotEmpty() && passwordProblem != null) Text(passwordProblem, color = MaterialTheme.colorScheme.error)
            Button(
                enabled = passwordProblem == null && !busy,
                onClick = { exportLauncher.launch("vibessh-backup-${LocalDate.now()}.json") },
            ) { Text("Save backup file") }

            SectionHeader("Restore a backup")
            Text("Servers, keys and macros in the file are added; entries that already exist are replaced by the backup's version.")
            PasswordInput("Password of the backup", restorePassword) { restorePassword = it }
            OutlinedButton(
                enabled = restorePassword.isNotEmpty() && !busy,
                onClick = { restoreLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*")) },
            ) { Text("Choose backup file") }
        }
    }
}

@Composable
private fun PasswordInput(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}
