package com.ogomez92.vibessh.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalControllerTest {
    private val sent = mutableListOf<String>()
    private val terminal = TerminalController(scrollbackLines = 200) { sent += it.decodeToString() }

    private fun append(text: String) = terminal.append(text.toByteArray())

    @Test
    fun `text and cursor position follow output`() {
        append("hello\r\nworld")
        assertEquals("hello", terminal.lineText(0))
        assertEquals("world", terminal.lineText(1))
        assertEquals(1, terminal.cursorRow)
        assertEquals(5, terminal.cursorCol)
        assertEquals("d", terminal.characterBeforeCursor())
    }

    @Test
    fun `cursor movement sequences are applied`() {
        append("abcdef\u001b[3D")
        assertEquals("d", terminal.characterAtCursor())
        assertEquals("c", terminal.characterBeforeCursor())
    }

    @Test
    fun `resize reports changes only once`() {
        assertTrue(terminal.resize(40, 10, 10, 20))
        assertFalse(terminal.resize(40, 10, 10, 20))
        assertEquals(40, terminal.columns)
        assertEquals(10, terminal.rows)
    }

    @Test
    fun `alternate screen is detected`() {
        append("\u001b[?1049h")
        assertTrue(terminal.isAlternateScreen)
        append("\u001b[?1049l")
        assertFalse(terminal.isAlternateScreen)
    }

    @Test
    fun `device status report is answered to the remote side`() {
        append("\u001b[6n")
        assertEquals(listOf("\u001b[1;1R"), sent)
    }

    @Test
    fun `scrolled off lines become transcript`() {
        terminal.resize(20, 4, 10, 20)
        repeat(10) { append("line $it\r\n") }
        assertTrue(terminal.transcriptRows > 0)
        assertTrue(terminal.transcriptText().contains("line 0"))
    }

    @Test
    fun `version increases with output`() {
        val before = terminal.version.value
        append("x")
        assertTrue(terminal.version.value > before)
    }
}
