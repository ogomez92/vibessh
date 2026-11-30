package com.ogomez92.vibessh.ui.terminal

import android.content.res.Configuration
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Subject
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ogomez92.vibessh.data.settings.AppSettings
import com.ogomez92.vibessh.data.settings.ExtraKeysMode
import com.ogomez92.vibessh.data.settings.InputMode
import com.ogomez92.vibessh.ssh.SessionState
import com.ogomez92.vibessh.ssh.SshSession
import com.ogomez92.vibessh.terminal.TerminalPalette
import com.ogomez92.vibessh.ui.common.EmptyState
import com.ogomez92.vibessh.ui.common.appViewModel
import android.view.KeyEvent as AndroidKeyEvent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(onOpenServers: () -> Unit, onOpenFiles: () -> Unit) {
    val vm = appViewModel { TerminalViewModel(it) }
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val active by vm.active.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var showReview by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }

    LaunchedEffect(vm) {
        vm.events.collect { event ->
            when (event) {
                TerminalEvent.ShowReview -> showReview = true
                TerminalEvent.ConfirmDisconnect -> confirmDisconnect = true
                TerminalEvent.OpenFiles -> onOpenFiles()
            }
        }
    }

    val session = active
    Scaffold(
        topBar = {
            TopAppBar(
                title = { TerminalTitle(session) },
                actions = {
                    if (session != null) {
                        TerminalActions(
                            settings = settings,
                            vm = vm,
                            onReview = { showReview = true },
                            onOpenFiles = onOpenFiles,
                            onDisconnect = { confirmDisconnect = true },
                        )
                    }
                },
            )
        },
    ) { padding ->
        if (session == null) {
            EmptyState(
                title = "No open sessions",
                message = "Connect to a saved server to start a terminal.",
                modifier = Modifier.padding(padding),
                action = { Button(onClick = onOpenServers) { Text("Go to servers") } },
            )
            return@Scaffold
        }
        TerminalContent(
            session = session,
            sessions = sessions,
            settings = settings,
            vm = vm,
            padding = padding,
        )
    }

    if (showReview && session != null) {
        OutputReviewDialog(
            text = session.terminal.transcriptText(),
            onCopy = vm::copyAll,
            onDismiss = { showReview = false },
        )
    }
    if (confirmDisconnect && session != null) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect from ${session.profile.displayName}?") },
            text = { Text("Programs running in this shell will be stopped unless they run inside tmux or screen.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.close(session)
                    confirmDisconnect = false
                }) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TerminalTitle(session: SshSession?) {
    if (session == null) {
        Text("Terminal", modifier = Modifier.semantics { heading() })
        return
    }
    val state by session.state.collectAsStateWithLifecycle()
    val title by session.terminal.title.collectAsStateWithLifecycle()
    Column(Modifier.semantics(mergeDescendants = true) { heading() }) {
        Text(session.profile.displayName, style = MaterialTheme.typography.titleMedium)
        Text(title ?: state.label, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

@Composable
private fun TerminalActions(
    settings: AppSettings,
    vm: TerminalViewModel,
    onReview: () -> Unit,
    onOpenFiles: () -> Unit,
    onDisconnect: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    IconButton(onClick = vm::pasteFromClipboard) { Icon(Icons.Filled.ContentPaste, contentDescription = "Paste") }
    IconButton(onClick = onReview) { Icon(Icons.Filled.Subject, contentDescription = "Review output as text") }
    IconButton(onClick = vm::toggleAnnouncements) {
        if (settings.announceOutput) {
            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Mute output announcements")
        } else {
            Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = "Unmute output announcements")
        }
    }
    Box {
        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More terminal options") }
        val items: List<Pair<String, () -> Unit>> = listOf(
            "Read current line" to vm::readCursorLine,
            "Read screen" to vm::readScreen,
            "Copy screen" to vm::copyScreen,
            "Copy all output" to vm::copyAll,
            "Larger text" to { vm.zoom(1f) },
            "Smaller text" to { vm.zoom(-1f) },
            (if (settings.inputMode == InputMode.Direct) "Switch to line input" else "Switch to direct input") to vm::toggleInputMode,
            "Browse files" to onOpenFiles,
            "Disconnect" to onDisconnect,
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            items.forEach { (label, action) ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    menuOpen = false
                    action()
                })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TerminalContent(
    session: SshSession,
    sessions: List<SshSession>,
    settings: AppSettings,
    vm: TerminalViewModel,
    padding: PaddingValues,
) {
    val state by session.state.collectAsStateWithLifecycle()
    val sticky by vm.sticky.collectAsStateWithLifecycle()
    val palette = remember(settings.terminalTheme) { TerminalPalette.forTheme(settings.terminalTheme) }
    var inputView by remember { mutableStateOf<TerminalInputView?>(null) }
    val lineFocus = remember { FocusRequester() }
    val showExtraKeys = when (settings.extraKeys) {
        ExtraKeysMode.Always -> true
        ExtraKeysMode.Never -> false
        ExtraKeysMode.Auto -> !hasHardwareKeyboard(LocalConfiguration.current)
    }

    Column(
        modifier = Modifier
            .padding(padding)
            .consumeWindowInsets(padding)
            .imePadding()
            .fillMaxSize(),
    ) {
        if (sessions.size > 1) {
            PrimaryScrollableTabRow(selectedTabIndex = sessions.indexOf(session).coerceAtLeast(0), edgePadding = 8.dp) {
                sessions.forEach { s ->
                    Tab(selected = s == session, onClick = { vm.select(s.id) }, text = { Text(s.profile.displayName) })
                }
            }
        }
        if (state != SessionState.Connected) {
            StatusBanner(state, onReconnect = { vm.reconnect(session) }, onClose = { vm.close(session) })
        }

        TerminalOutputView(
            terminal = session.terminal,
            palette = palette,
            fontSize = settings.terminalFontSize,
            ignoreColors = settings.ignoreAnsiColors,
            scrollCommands = vm.scrollCommands,
            onGridSize = session::resize,
            onTap = {
                if (settings.inputMode == InputMode.Direct) inputView?.showKeyboard() else lineFocus.requestFocus()
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )

        if (showExtraKeys) {
            ExtraKeysBar(sticky = sticky, onToggleCtrl = vm::toggleCtrl, onToggleAlt = vm::toggleAlt, onKey = vm::onExtraKey)
        }

        when (settings.inputMode) {
            InputMode.Direct -> DirectInput(vm, onViewCreated = { inputView = it })
            InputMode.Line -> LineInput(vm, lineFocus)
        }
    }

    // Take keyboard focus when a session opens so a hardware keyboard works immediately.
    LaunchedEffect(session.id, settings.inputMode, inputView) {
        if (settings.inputMode == InputMode.Direct) inputView?.requestFocus() else runCatching { lineFocus.requestFocus() }
    }
}

@Composable
private fun StatusBanner(state: SessionState, onReconnect: () -> Unit, onClose: () -> Unit) {
    val disconnected = state is SessionState.Disconnected
    Surface(
        color = if (disconnected) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (disconnected) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(state.label, style = MaterialTheme.typography.bodyLarge)
            if (disconnected) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = onReconnect) { Text("Reconnect") }
                    OutlinedButton(onClick = onClose) { Text("Close session") }
                }
            }
        }
    }
}

@Composable
private fun DirectInput(vm: TerminalViewModel, onViewCreated: (TerminalInputView) -> Unit) {
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    // Leaving the terminal must not leave its keyboard covering the next screen. The host view is
    // used because the input view is already detached from the window when it is released.
    val hostView = LocalView.current
    DisposableEffect(hostView) {
        onDispose {
            hostView.context.getSystemService(InputMethodManager::class.java)
                .hideSoftInputFromWindow(hostView.windowToken, 0)
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Keyboard, contentDescription = null, modifier = Modifier.padding(start = 16.dp))
            AndroidView(
                factory = { context ->
                    TerminalInputView(
                        context,
                        object : TerminalInputView.Listener {
                            override fun onKey(event: AndroidKeyEvent) = vm.onKey(event)
                            override fun onText(text: String) = vm.onText(text)
                            override fun onDeleteBackward(count: Int) = vm.onDeleteBackward(count)
                        },
                    ).also(onViewCreated)
                },
                update = { view ->
                    view.hint = "Terminal keyboard input. Double tap to type."
                    view.textColor = textColor
                },
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp),
            )
        }
    }
}

@Composable
private fun LineInput(vm: TerminalViewModel, focus: FocusRequester) {
    var text by rememberSaveable { mutableStateOf("") }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Command") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false,
                capitalization = KeyboardCapitalization.None,
                imeAction = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = {
                vm.sendLine(text)
                text = ""
            }),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    when (vm.onLineFieldKey(event.nativeKeyEvent, text)) {
                        LineKeyResult.NotHandled -> false
                        LineKeyResult.Handled -> true
                        LineKeyResult.HandledAndClear -> {
                            text = ""
                            true
                        }
                    }
                },
        )
        IconButton(onClick = {
            vm.sendLine(text)
            text = ""
        }) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send command") }
    }
}

private fun hasHardwareKeyboard(configuration: Configuration): Boolean =
    configuration.keyboard == Configuration.KEYBOARD_QWERTY &&
        configuration.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
