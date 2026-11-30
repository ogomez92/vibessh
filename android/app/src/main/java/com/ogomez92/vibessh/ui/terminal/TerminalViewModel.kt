package com.ogomez92.vibessh.ui.terminal

import android.view.KeyEvent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ogomez92.vibessh.AppContainer
import com.ogomez92.vibessh.data.settings.AppSettings
import com.ogomez92.vibessh.data.settings.InputMode
import com.ogomez92.vibessh.ssh.SshSession
import com.ogomez92.vibessh.terminal.KeyMapper
import com.ogomez92.vibessh.terminal.StickyModifiers
import com.ogomez92.vibessh.ui.navigation.GlobalShortcut
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface TerminalEvent {
    data object ShowReview : TerminalEvent
    data object ConfirmDisconnect : TerminalEvent
    data object OpenFiles : TerminalEvent
}

/** What the line-mode text field should do after a key press. */
enum class LineKeyResult { NotHandled, Handled, HandledAndClear }

class TerminalViewModel(private val container: AppContainer) : ViewModel() {
    val sessions: StateFlow<List<SshSession>> = container.sessions.sessions
    val active: StateFlow<SshSession?> = container.sessions.activeSession
    val settings: StateFlow<AppSettings> = container.currentSettings

    private val _sticky = MutableStateFlow(StickyModifiers())
    val sticky: StateFlow<StickyModifiers> = _sticky.asStateFlow()

    private val _scrollCommands = MutableSharedFlow<ScrollCommand>(extraBufferCapacity = 8)
    val scrollCommands: SharedFlow<ScrollCommand> = _scrollCommands.asSharedFlow()

    private val _events = MutableSharedFlow<TerminalEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<TerminalEvent> = _events.asSharedFlow()

    private val keyMapper = KeyMapper()

    // ---- Direct input -------------------------------------------------------------------------

    /** A key press from the hardware keyboard (or a key event sent by the soft keyboard). */
    fun onKey(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (GlobalShortcut.from(event) != null) return false // Left for the activity.
        if (handleShortcut(event)) return true
        val session = active.value ?: return false
        val terminal = session.terminal
        val code = keyMapper.map(event, terminal.isCursorKeysApplicationMode, terminal.isKeypadApplicationMode, _sticky.value)
            ?: return false
        clearSticky()
        sendKey(session, event.keyCode, code)
        return true
    }

    /** Text committed by the on-screen keyboard. */
    fun onText(text: String) {
        val session = active.value ?: return
        val sticky = _sticky.value
        clearSticky()
        val normalized = text.replace("\n", "\r")
        session.type(KeyMapper.applyModifiers(normalized, sticky.ctrl, sticky.alt))
        _scrollCommands.tryEmit(ScrollCommand.Bottom)
    }

    fun onDeleteBackward(count: Int) {
        val session = active.value ?: return
        repeat(count) {
            session.speech.onBackspace()
            session.send(DEL)
        }
    }

    fun onExtraKey(key: ExtraKey) {
        val session = active.value ?: return
        val sticky = _sticky.value
        clearSticky()
        val terminal = session.terminal
        val code = key.keyCode?.let { keyMapper.special(it, terminal.isCursorKeysApplicationMode, terminal.isKeypadApplicationMode, sticky) }
            ?: key.text?.let { KeyMapper.applyModifiers(it, sticky.ctrl, sticky.alt) }
            ?: return
        sendKey(session, key.keyCode ?: 0, code)
    }

    fun toggleCtrl() = _sticky.update { it.copy(ctrl = !it.ctrl) }
    fun toggleAlt() = _sticky.update { it.copy(alt = !it.alt) }

    private fun clearSticky() {
        if (_sticky.value.any) _sticky.value = StickyModifiers()
    }

    private fun sendKey(session: SshSession, keyCode: Int, code: String) {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> session.speech.onCursorKey()
            KeyEvent.KEYCODE_DEL -> session.speech.onBackspace()
        }
        if (code.length == 1 && code[0] >= ' ' && code[0] != DEL[0]) session.type(code) else session.send(code)
        _scrollCommands.tryEmit(ScrollCommand.Bottom)
    }

    // ---- Line input -----------------------------------------------------------------------------

    fun sendLine(text: String) {
        val session = active.value ?: return
        session.type(text + "\r")
        _scrollCommands.tryEmit(ScrollCommand.Bottom)
    }

    /**
     * Keys pressed while the line-mode field has focus. Editing keys stay local; keys a shell needs
     * (Enter, Tab completion, Ctrl+C, history arrows on an empty line) go to the server.
     */
    fun onLineFieldKey(event: KeyEvent, currentText: String): LineKeyResult {
        if (event.action != KeyEvent.ACTION_DOWN) return LineKeyResult.NotHandled
        if (handleShortcut(event)) return LineKeyResult.Handled
        val session = active.value ?: return LineKeyResult.NotHandled
        val empty = currentText.isEmpty()
        return when {
            event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                sendLine(currentText)
                LineKeyResult.HandledAndClear
            }
            event.keyCode == KeyEvent.KEYCODE_TAB && !event.isShiftPressed -> {
                session.type(currentText + "\t")
                LineKeyResult.HandledAndClear
            }
            event.isCtrlPressed && event.keyCode == KeyEvent.KEYCODE_C -> {
                session.send(CTRL_C)
                LineKeyResult.HandledAndClear
            }
            empty && (event.isCtrlPressed || event.keyCode in PASSTHROUGH_WHEN_EMPTY) ->
                if (onKey(event)) LineKeyResult.Handled else LineKeyResult.NotHandled
            event.keyCode == KeyEvent.KEYCODE_ESCAPE -> {
                session.send(ESC)
                LineKeyResult.Handled
            }
            else -> LineKeyResult.NotHandled
        }
    }

    // ---- Shortcuts and commands -------------------------------------------------------------------

    private fun handleShortcut(event: KeyEvent): Boolean {
        val ctrl = event.isCtrlPressed
        val shift = event.isShiftPressed
        if (ctrl && event.keyCode == KeyEvent.KEYCODE_TAB) {
            container.sessions.cycle(if (shift) -1 else 1)
            return true
        }
        if (shift && !ctrl) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_PAGE_UP -> _scrollCommands.tryEmit(ScrollCommand.PageUp)
                KeyEvent.KEYCODE_PAGE_DOWN -> _scrollCommands.tryEmit(ScrollCommand.PageDown)
                else -> return false
            }
            return true
        }
        if (!ctrl || !shift) return false
        when (event.keyCode) {
            KeyEvent.KEYCODE_C -> copyScreen()
            KeyEvent.KEYCODE_V -> pasteFromClipboard()
            KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> zoom(1f)
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> zoom(-1f)
            KeyEvent.KEYCODE_0 -> resetZoom()
            KeyEvent.KEYCODE_M -> toggleAnnouncements()
            KeyEvent.KEYCODE_R -> active.value?.speech?.repeatLast()
            KeyEvent.KEYCODE_L -> readCursorLine()
            KeyEvent.KEYCODE_S -> readScreen()
            KeyEvent.KEYCODE_O -> _events.tryEmit(TerminalEvent.ShowReview)
            KeyEvent.KEYCODE_I -> toggleInputMode()
            KeyEvent.KEYCODE_W -> _events.tryEmit(TerminalEvent.ConfirmDisconnect)
            KeyEvent.KEYCODE_F -> _events.tryEmit(TerminalEvent.OpenFiles)
            else -> return false
        }
        return true
    }

    fun copyScreen() {
        val terminal = active.value?.terminal ?: return
        container.clipboard.copy("Terminal screen", terminal.screenText())
        say("Screen copied")
    }

    fun copyAll() {
        val terminal = active.value?.terminal ?: return
        container.clipboard.copy("Terminal output", terminal.transcriptText())
        say("All output copied")
    }

    fun pasteFromClipboard() {
        val session = active.value ?: return
        val text = container.clipboard.readText()
        if (text.isNullOrEmpty()) say("Clipboard is empty") else session.paste(text)
    }

    fun readCursorLine() {
        val line = active.value?.terminal?.cursorLineText() ?: return
        say(line.ifBlank { "blank" })
    }

    fun readScreen() {
        val text = active.value?.terminal?.screenText() ?: return
        say(text.ifBlank { "Screen is empty" })
    }

    fun zoom(delta: Float) = updateSettings { s ->
        val size = (s.terminalFontSize + delta).coerceIn(AppSettings.MIN_FONT_SIZE, AppSettings.MAX_FONT_SIZE)
        say("Text size ${size.toInt()}")
        s.copy(terminalFontSize = size)
    }

    private fun resetZoom() = updateSettings {
        say("Text size reset")
        it.copy(terminalFontSize = AppSettings.DEFAULT_FONT_SIZE)
    }

    fun toggleAnnouncements() = updateSettings {
        val on = !it.announceOutput
        // Always confirm, even when turning speech off.
        container.announcer.announce(if (on) "Output announcements on" else "Output announcements off")
        it.copy(announceOutput = on)
    }

    fun toggleInputMode() = updateSettings {
        val mode = if (it.inputMode == InputMode.Direct) InputMode.Line else InputMode.Direct
        say(if (mode == InputMode.Line) "Line input" else "Direct input")
        it.copy(inputMode = mode)
    }

    fun select(sessionId: String) = container.sessions.select(sessionId)
    fun reconnect(session: SshSession) = session.reconnect()
    fun close(session: SshSession) = container.sessions.close(session.id)

    private fun say(text: String) = container.announcer.announce(text)

    private fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { container.settings.update(transform) }
    }

    private companion object {
        const val DEL = "\u007f"
        const val ESC = "\u001b"
        const val CTRL_C = "\u0003"
        val PASSTHROUGH_WHEN_EMPTY = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END,
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL, KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_F1, KeyEvent.KEYCODE_F2, KeyEvent.KEYCODE_F3, KeyEvent.KEYCODE_F4, KeyEvent.KEYCODE_F5,
            KeyEvent.KEYCODE_F6, KeyEvent.KEYCODE_F7, KeyEvent.KEYCODE_F8, KeyEvent.KEYCODE_F9, KeyEvent.KEYCODE_F10,
            KeyEvent.KEYCODE_F11, KeyEvent.KEYCODE_F12,
        )
    }
}
