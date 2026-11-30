package com.ogomez92.vibessh.terminal

import org.junit.Assert.assertEquals
import org.junit.Test

class AnsiTextExtractorTest {
    private var now = 0L
    private val extractor = AnsiTextExtractor { now }

    private fun feed(text: String) = extractor.feed(text.toByteArray())

    @Test
    fun `plain text passes through`() {
        feed("hello world\r\n")
        assertEquals("hello world\n", extractor.drain())
    }

    @Test
    fun `color and cursor sequences are removed`() {
        feed("\u001b[1;31merror\u001b[0m: \u001b[2Kfile\u001b[10;5H not found")
        assertEquals("error: file not found", extractor.drain())
    }

    @Test
    fun `osc window title is removed whether ended by BEL or ST`() {
        feed("\u001b]0;user@host: ~\u0007prompt$ \u001b]2;title\u001b\\done")
        assertEquals("prompt$ done", extractor.drain())
    }

    @Test
    fun `carriage return overwrites the pending line`() {
        feed("Downloading 10%\rDownloading 50%\rDownloading 100%\r\n")
        assertEquals("Downloading 100%\n", extractor.drain())
    }

    @Test
    fun `carriage return does not erase earlier lines`() {
        feed("first line\r\nsecond\rthird")
        assertEquals("first line\nthird", extractor.drain())
    }

    @Test
    fun `backspace erases the previous character`() {
        feed("abc\b \bd")
        assertEquals("abd", extractor.drain())
    }

    @Test
    fun `escape sequence split across chunks is still removed`() {
        feed("before\u001b[3")
        feed("1mred")
        assertEquals("beforered", extractor.drain())
    }

    @Test
    fun `utf8 character split across chunks is decoded`() {
        val bytes = "año".toByteArray()
        extractor.feed(bytes.copyOfRange(0, 2))
        extractor.feed(bytes.copyOfRange(2, bytes.size))
        assertEquals("año", extractor.drain())
    }

    @Test
    fun `charset designation is removed`() {
        feed("\u001b(Bok\u001b)0")
        assertEquals("ok", extractor.drain())
    }

    @Test
    fun `echo of typed text is dropped`() {
        extractor.expectEcho("ls -la\r")
        feed("ls -la\r\ntotal 0\r\n")
        assertEquals("\ntotal 0\n", extractor.drain())
    }

    @Test
    fun `mismatching output cancels echo filtering`() {
        extractor.expectEcho("abc")
        feed("xyz")
        assertEquals("xyz", extractor.drain())
    }

    @Test
    fun `expected echo expires`() {
        extractor.expectEcho("secret")
        now += 5_000
        feed("secret")
        assertEquals("secret", extractor.drain())
    }

    @Test
    fun `normalizeForSpeech collapses whitespace and blank lines`() {
        assertEquals("a b\nc", normalizeForSpeech("  a    b  \n\n\n   c   \n"))
    }

    @Test
    fun `tty output becomes plain text`() {
        val raw = "\u001b[1;32mok\u001b[0m\r\nstep 1/3\rstep 3/3\r\ndone\r\n".toByteArray()
        assertEquals("ok\nstep 3/3\ndone\n", terminalOutputToPlainText(raw))
    }
}
