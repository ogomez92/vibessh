package com.ogomez92.vibessh.ui.macros

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.data.model.MacroRun
import com.ogomez92.vibessh.data.model.MacroRunStatus
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.SectionHeader
import com.ogomez92.vibessh.ui.common.appViewModel
import kotlinx.coroutines.launch
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacroRunScreen(runId: String, onBack: () -> Unit, onRunAgain: (String) -> Unit) {
    val vm = appViewModel(key = "macro-run-$runId") { MacroRunViewModel(it, runId) }
    val run by vm.run.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { ScreenTitle(run?.macroName ?: "Macro result") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        val current = run
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (current == null) {
                Text("Starting…")
                LinearProgressIndicator(Modifier.fillMaxWidth())
                return@Column
            }
            RunSummary(current)
            if (current.status == MacroRunStatus.Running) LinearProgressIndicator(Modifier.fillMaxWidth())

            if (current.stdout.isNotEmpty() || current.status != MacroRunStatus.Running) {
                OutputBlock("Output", current.stdout.ifEmpty { "(no output)" }, onCopy = { vm.copy(current.stdout) })
            }
            if (current.stderr.isNotEmpty()) {
                OutputBlock("Error output", current.stderr, onCopy = { vm.copy(current.stderr) })
            }
            if (current.status != MacroRunStatus.Running) {
                Button(onClick = { scope.launch { vm.runAgain()?.let(onRunAgain) } }) { Text("Run again") }
            }
        }
    }
}

@Composable
private fun RunSummary(run: MacroRun) {
    val context = LocalContext.current
    val started = DateFormat.getTimeFormat(context).format(Date(run.startedAt))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(run.statusIcon(), contentDescription = null, tint = run.statusColor(), modifier = Modifier.padding(end = 12.dp))
        Text(
            text = when (run.status) {
                MacroRunStatus.Running -> "Running"
                MacroRunStatus.Succeeded -> "Succeeded"
                MacroRunStatus.Failed -> "Failed"
            },
            style = MaterialTheme.typography.headlineSmall,
            color = run.statusColor(),
            modifier = Modifier.semantics { heading() },
        )
    }
    run.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyLarge) }
    Text("Server: ${run.serverName}" + if (run.usedTty) ", run with a terminal (TTY)" else "")
    Text("Started at $started")
    run.exitCode?.let { Text("Exit code: $it") }
    run.durationMillis?.let { Text("Took ${formatDuration(it)}") }
    Text("Command:")
    Text(run.command, fontFamily = FontFamily.Monospace)
}

@Composable
private fun OutputBlock(title: String, text: String, onCopy: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionHeader(title, Modifier.weight(1f))
        OutlinedButton(onClick = onCopy) { Text("Copy") }
    }
    // A read-only field lets screen readers and braille displays move through the text freely.
    OutlinedTextField(
        value = text,
        onValueChange = {},
        readOnly = true,
        label = { Text(title) },
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 120.dp, max = 480.dp),
    )
}

private fun formatDuration(millis: Long): String {
    val seconds = millis / 1000.0
    return if (seconds < 60) "%.1f seconds".format(seconds) else "${(seconds / 60).toInt()} min ${(seconds % 60).toInt()} s"
}
