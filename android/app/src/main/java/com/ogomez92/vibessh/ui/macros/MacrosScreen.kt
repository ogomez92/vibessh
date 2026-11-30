package com.ogomez92.vibessh.ui.macros

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.data.model.Macro
import com.ogomez92.vibessh.data.model.MacroRun
import com.ogomez92.vibessh.data.model.MacroRunStatus
import com.ogomez92.vibessh.ui.common.ConfirmDialog
import com.ogomez92.vibessh.ui.common.EmptyState
import com.ogomez92.vibessh.ui.common.ScreenTitle
import com.ogomez92.vibessh.ui.common.SectionHeader
import com.ogomez92.vibessh.ui.common.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MacrosScreen(onAddMacro: () -> Unit, onEditMacro: (String) -> Unit, onOpenRun: (String) -> Unit) {
    val vm = appViewModel { MacrosViewModel(it) }
    val rows by vm.rows.collectAsStateWithLifecycle()
    val runs by vm.recentRuns.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<Macro?>(null) }

    Scaffold(
        topBar = { TopAppBar(title = { ScreenTitle("Macros") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddMacro,
                // The extended FAB hides its text from screen readers; the icon carries the name.
                icon = { Icon(Icons.Filled.Add, contentDescription = "New macro") },
                text = { Text("New macro") },
            )
        },
    ) { padding ->
        val list = rows ?: return@Scaffold
        if (list.isEmpty()) {
            EmptyState(
                title = "No macros",
                message = "A macro runs one command on a server and tells you how it went, even when the app is in the background.",
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(list, key = { it.macro.id }) { row ->
                MacroCard(
                    row = row,
                    onRun = { onOpenRun(vm.run(row.macro)) },
                    onShowLast = { row.lastRun?.let { onOpenRun(it.id) } },
                    onEdit = { onEditMacro(row.macro.id) },
                    onDelete = { pendingDelete = row.macro },
                )
            }
            if (runs.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionHeader("Recent runs", Modifier.weight(1f))
                        TextButton(onClick = vm::clearHistory) { Text("Clear history") }
                    }
                }
                items(runs, key = { "run-${it.id}" }) { run -> RunItem(run, onClick = { onOpenRun(run.id) }) }
            }
        }
    }

    pendingDelete?.let { macro ->
        ConfirmDialog(
            title = "Delete ${macro.name}?",
            message = "The macro and its run history will be removed.",
            confirmLabel = "Delete",
            onConfirm = { vm.delete(macro) },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun MacroCard(row: MacroRow, onRun: () -> Unit, onShowLast: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Run") { onRun(); true },
                    CustomAccessibilityAction("Edit") { onEdit(); true },
                    CustomAccessibilityAction("Delete") { onDelete(); true },
                )
            },
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(row.macro.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More options for ${row.macro.name}")
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Edit") }, onClick = { menuOpen = false; onEdit() })
                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menuOpen = false; onDelete() })
                    }
                }
            }
            Text(
                "On ${row.serverName ?: "a deleted server"}" + if (row.macro.useTty) ", with a terminal (TTY)" else "",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(row.macro.command, fontFamily = FontFamily.Monospace, maxLines = 3, style = MaterialTheme.typography.bodyMedium)
            row.lastRun?.let { Text("Last run: ${it.statusLine()}", style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(
                    onClick = onRun,
                    enabled = !row.running && row.serverName != null,
                    modifier = Modifier.semantics {
                        contentDescription = if (row.running) "${row.macro.name} is running" else "Run ${row.macro.name}"
                    },
                ) {
                    if (row.running) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("  Running")
                    } else {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Text("Run")
                    }
                }
                if (row.lastRun != null) {
                    OutlinedButton(
                        onClick = onShowLast,
                        modifier = Modifier.semantics { contentDescription = "Last result of ${row.macro.name}" },
                    ) { Text("Last result") }
                }
            }
        }
    }
}

@Composable
private fun RunItem(run: MacroRun, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(run.macroName) },
        supportingContent = { Text(run.statusLine()) },
        leadingContent = { Icon(run.statusIcon(), contentDescription = null, tint = run.statusColor()) },
        modifier = Modifier.clickable(onClickLabel = "Show result", onClick = onClick),
    )
}

fun MacroRun.statusLine(): String {
    val ago = DateUtils.getRelativeTimeSpanString(startedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    return when (status) {
        MacroRunStatus.Running -> "running, started $ago"
        MacroRunStatus.Succeeded -> "succeeded $ago"
        MacroRunStatus.Failed -> "failed $ago" + (exitCode?.let { ", exit code $it" } ?: error?.let { ", $it" } ?: "")
    }
}

fun MacroRun.statusIcon(): ImageVector = when (status) {
    MacroRunStatus.Running -> Icons.Filled.HourglassTop
    MacroRunStatus.Succeeded -> Icons.Filled.CheckCircle
    MacroRunStatus.Failed -> Icons.Filled.Error
}

@Composable
fun MacroRun.statusColor() = when (status) {
    MacroRunStatus.Running -> MaterialTheme.colorScheme.onSurfaceVariant
    MacroRunStatus.Succeeded -> MaterialTheme.colorScheme.primary
    MacroRunStatus.Failed -> MaterialTheme.colorScheme.error
}
