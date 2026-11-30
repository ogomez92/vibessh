package com.ogomez92.vibessh.ui.terminal

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ogomez92.vibessh.ui.common.ScreenTitle

/**
 * The whole scrollback in a read-only text field. Screen readers can then read it by character,
 * word or line, select and copy parts, and braille displays can pan through it freely.
 * The cursor starts at the end, where the newest output is.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutputReviewDialog(text: String, onCopy: () -> Unit, onDismiss: () -> Unit) {
    var value by remember(text) { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { ScreenTitle("Output review") },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") } },
                    actions = { TextButton(onClick = onCopy) { Text("Copy all") } },
                )
            },
        ) { padding ->
            OutlinedTextField(
                value = value,
                // Read-only: accept cursor and selection moves, never text changes.
                onValueChange = { value = it.copy(text = text) },
                readOnly = true,
                label = { Text("Terminal output") },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier
                    .padding(padding)
                    .padding(8.dp)
                    .fillMaxSize(),
            )
        }
    }
}
