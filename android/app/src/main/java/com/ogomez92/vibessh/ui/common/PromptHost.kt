package com.ogomez92.vibessh.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.ssh.PendingPrompt
import com.ogomez92.vibessh.ssh.Prompt
import com.ogomez92.vibessh.ssh.SecretAnswer
import com.ogomez92.vibessh.ssh.UserPrompter

/** Shows the questions the SSH layer is waiting on. Place once per activity. */
@Composable
fun PromptHost(prompter: UserPrompter) {
    val pending by prompter.pending.collectAsStateWithLifecycle()
    val current = pending.firstOrNull() ?: return
    when (val prompt = current.prompt) {
        is Prompt.HostKey -> HostKeyDialog(prompt, onAnswer = { prompter.answerHostKey(current, it) })
        is Prompt.Secret -> SecretDialog(current, prompt, onAnswer = { prompter.answerSecret(current, it) })
    }
}

@Composable
private fun HostKeyDialog(prompt: Prompt.HostKey, onAnswer: (Boolean) -> Unit) {
    val target = if (prompt.port == 22) prompt.host else "${prompt.host}:${prompt.port}"
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text(if (prompt.isChanged) "Warning: host key changed" else "Unknown server") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (prompt.isChanged) {
                    Text(
                        "The key of $target is different from the one saved before. This can mean someone is " +
                            "intercepting the connection. Only continue if you know the server was reinstalled or its keys changed.",
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text("Previous fingerprint:")
                    Text(prompt.previousFingerprint.orEmpty(), fontFamily = FontFamily.Monospace)
                } else {
                    Text("This is the first connection to $target. Check that the fingerprint matches the server before trusting it.")
                }
                Spacer(Modifier.height(12.dp))
                Text("${prompt.keyType} fingerprint:")
                Text(prompt.fingerprint, fontFamily = FontFamily.Monospace)
            }
        },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(if (prompt.isChanged) "Trust new key" else "Trust and connect") } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("Cancel") } },
    )
}

@Composable
private fun SecretDialog(pending: PendingPrompt, prompt: Prompt.Secret, onAnswer: (SecretAnswer?) -> Unit) {
    var value by remember(pending) { mutableStateOf("") }
    var remember by rememberSaveable(pending) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(pending) { focus.requestFocus() }
    val submit = { if (value.isNotEmpty()) onAnswer(SecretAnswer(value, remember)) }
    AlertDialog(
        onDismissRequest = { onAnswer(null) },
        title = { Text(prompt.title) },
        text = {
            Column {
                Text(prompt.message)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(prompt.label) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.focusRequester(focus),
                )
                if (prompt.allowRemember) {
                    SwitchRow(title = "Remember on this device", checked = remember, onCheckedChange = { remember = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = submit, enabled = value.isNotEmpty()) { Text("OK") } },
        dismissButton = { TextButton(onClick = { onAnswer(null) }) { Text("Cancel") } },
    )
}
