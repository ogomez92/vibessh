package com.ogomez92.vibessh.terminal

import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import com.termux.terminal.TerminalRow
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Owns the VT/xterm emulator for one session. All access must happen on the main thread; the
 * [version] counter changes whenever the screen content changes so the UI can redraw.
 */
class TerminalController(scrollbackLines: Int, private val writeToRemote: (ByteArray) -> Unit) {

    // Declared before the emulator: its constructor already calls back into [output].
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    private val _title = MutableStateFlow<String?>(null)
    val title: StateFlow<String?> = _title.asStateFlow()

    private val output = object : TerminalOutput() {
        override fun write(data: ByteArray, offset: Int, count: Int) {
            writeToRemote(data.copyOfRange(offset, offset + count))
        }

        override fun titleChanged(oldTitle: String?, newTitle: String?) {
            _title.value = newTitle?.takeIf { it.isNotBlank() }
        }

        // Clipboard access from the remote side (OSC 52) is ignored on purpose: a server should not
        // be able to read or silently overwrite the phone's clipboard.
        override fun onCopyTextToClipboard(text: String?) = Unit
        override fun onPasteTextFromClipboard() = Unit
        override fun onBell() = Unit
        override fun onColorsChanged() = bump()
    }

    private val emulator = TerminalEmulator(
        output, DEFAULT_COLUMNS, DEFAULT_ROWS, DEFAULT_CELL_PX, DEFAULT_CELL_PX, scrollbackLines, SilentSessionClient,
    )

    val columns: Int get() = emulator.mColumns
    val rows: Int get() = emulator.mRows
    val transcriptRows: Int get() = emulator.screen.activeTranscriptRows
    val cursorRow: Int get() = emulator.cursorRow
    val cursorCol: Int get() = emulator.cursorCol
    val isCursorVisible: Boolean get() = emulator.shouldCursorBeVisible()
    val isAlternateScreen: Boolean get() = emulator.isAlternateBufferActive
    val isCursorKeysApplicationMode: Boolean get() = emulator.isCursorKeysApplicationMode
    val isKeypadApplicationMode: Boolean get() = emulator.isKeypadApplicationMode

    fun append(bytes: ByteArray) {
        emulator.append(bytes, bytes.size)
        bump()
    }

    /** Returns true when the grid size changed and the remote PTY must be told. */
    fun resize(columns: Int, rows: Int, cellWidthPx: Int, cellHeightPx: Int): Boolean {
        val changed = columns != this.columns || rows != this.rows
        emulator.resize(columns, rows, cellWidthPx, cellHeightPx)
        if (changed) bump()
        return changed
    }

    /** Pastes text, honouring bracketed paste mode. */
    fun paste(text: String) = emulator.paste(text)

    /** True when [row] currently exists; scrollback rows are negative. */
    fun hasRow(row: Int): Boolean = row in -transcriptRows until rows

    /**
     * Row access for rendering. [row] ranges from `-transcriptRows` to `rows - 1`; check [hasRow] first,
     * because the UI may still ask for a row from just before a resize.
     */
    fun rowAt(row: Int): TerminalRow = emulator.screen.allocateFullLineIfNecessary(emulator.screen.externalToInternalRow(row))

    fun styleAt(row: Int, column: Int): Long = emulator.screen.getStyleAt(row, column)

    fun lineText(row: Int): String =
        if (hasRow(row)) emulator.screen.getSelectedText(0, row, columns, row).trimEnd() else ""

    fun cursorLineText(): String = lineText(cursorRow)

    fun screenText(): String = (0 until rows).joinToString("\n") { lineText(it) }.trimEnd()

    fun transcriptText(): String = emulator.screen.transcriptTextWithoutJoinedLines

    fun characterAtCursor(): String = cellText(cursorRow, cursorCol)

    fun characterBeforeCursor(): String = if (cursorCol == 0) "" else cellText(cursorRow, cursorCol - 1)

    private fun cellText(row: Int, column: Int): String =
        emulator.screen.getSelectedText(column, row, column, row).ifEmpty { " " }

    private fun bump() = _version.update { it + 1 }

    private companion object {
        const val DEFAULT_COLUMNS = 80
        const val DEFAULT_ROWS = 24
        const val DEFAULT_CELL_PX = 16
    }
}

/** The emulator requires a client for logging and cursor callbacks; we need none of them. */
private object SilentSessionClient : TerminalSessionClient {
    override fun onTextChanged(changedSession: TerminalSession) = Unit
    override fun onTitleChanged(changedSession: TerminalSession) = Unit
    override fun onSessionFinished(finishedSession: TerminalSession) = Unit
    override fun onCopyTextToClipboard(session: TerminalSession, text: String?) = Unit
    override fun onPasteTextFromClipboard(session: TerminalSession?) = Unit
    override fun onBell(session: TerminalSession) = Unit
    override fun onColorsChanged(session: TerminalSession) = Unit
    override fun onTerminalCursorStateChange(state: Boolean) = Unit
    override fun getTerminalCursorStyle(): Int = TerminalEmulator.TERMINAL_CURSOR_STYLE_BLOCK
    override fun logError(tag: String?, message: String?) = Unit
    override fun logWarn(tag: String?, message: String?) = Unit
    override fun logInfo(tag: String?, message: String?) = Unit
    override fun logDebug(tag: String?, message: String?) = Unit
    override fun logVerbose(tag: String?, message: String?) = Unit
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
    override fun logStackTrace(tag: String?, e: Exception?) = Unit
}
