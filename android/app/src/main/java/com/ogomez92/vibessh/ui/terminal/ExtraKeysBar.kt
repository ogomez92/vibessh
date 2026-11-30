package com.ogomez92.vibessh.ui.terminal

import android.view.KeyEvent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.ogomez92.vibessh.terminal.StickyModifiers

/** Keys most on-screen keyboards lack. Either a key code (mapped like a hardware key) or literal text. */
enum class ExtraKey(val label: String, val spokenName: String, val keyCode: Int? = null, val text: String? = null) {
    Escape("Esc", "Escape", keyCode = KeyEvent.KEYCODE_ESCAPE),
    Tab("Tab", "Tab", keyCode = KeyEvent.KEYCODE_TAB),
    Left("←", "Left arrow", keyCode = KeyEvent.KEYCODE_DPAD_LEFT),
    Down("↓", "Down arrow", keyCode = KeyEvent.KEYCODE_DPAD_DOWN),
    Up("↑", "Up arrow", keyCode = KeyEvent.KEYCODE_DPAD_UP),
    Right("→", "Right arrow", keyCode = KeyEvent.KEYCODE_DPAD_RIGHT),
    Home("Home", "Home", keyCode = KeyEvent.KEYCODE_MOVE_HOME),
    End("End", "End", keyCode = KeyEvent.KEYCODE_MOVE_END),
    PageUp("PgUp", "Page up", keyCode = KeyEvent.KEYCODE_PAGE_UP),
    PageDown("PgDn", "Page down", keyCode = KeyEvent.KEYCODE_PAGE_DOWN),
    Dash("-", "Dash", text = "-"),
    Slash("/", "Slash", text = "/"),
    Pipe("|", "Pipe", text = "|"),
    Tilde("~", "Tilde", text = "~"),
}

@Composable
fun ExtraKeysBar(
    sticky: StickyModifiers,
    onToggleCtrl: () -> Unit,
    onToggleAlt: () -> Unit,
    onKey: (ExtraKey) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModifierChip("Ctrl", "Control", sticky.ctrl, onToggleCtrl)
        ModifierChip("Alt", "Alt", sticky.alt, onToggleAlt)
        ExtraKey.entries.forEach { key ->
            OutlinedButton(
                onClick = { onKey(key) },
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(min = 48.dp)
                    .semantics { contentDescription = key.spokenName },
            ) { Text(key.label, fontFamily = FontFamily.Monospace) }
        }
    }
}

@Composable
private fun ModifierChip(label: String, spokenName: String, active: Boolean, onToggle: () -> Unit) {
    FilterChip(
        selected = active,
        onClick = onToggle,
        label = { Text(label) },
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics {
                contentDescription = "$spokenName modifier"
                stateDescription = if (active) "on, applies to the next key" else "off"
            },
    )
}
