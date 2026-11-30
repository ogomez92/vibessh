package com.ogomez92.vibessh.terminal

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

/**
 * Turns a raw terminal byte stream into plain text suitable for speech and braille.
 *
 * Escape sequences are dropped, carriage returns overwrite the current pending line (so progress
 * bars collapse to their latest value), backspaces erase, and characters the user just typed can be
 * filtered out so the server's echo is not spoken back.
 *
 * Text accumulates until [drain] is called. Not thread-safe.
 */
class AnsiTextExtractor(private val clock: () -> Long = System::currentTimeMillis) {

    private enum class State { Text, Escape, Csi, OscOrString, OscOrStringEscape, Charset }

    private val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPLACE)
        .onUnmappableCharacter(CodingErrorAction.REPLACE)
    private var leftover = ByteArray(0)
    private var state = State.Text
    private var carriageReturnPending = false
    private val pending = StringBuilder()
    private val expectedEcho = ArrayDeque<Char>()
    private var echoExpiresAt = 0L

    val hasPendingText: Boolean get() = pending.isNotEmpty()

    fun feed(bytes: ByteArray, length: Int = bytes.size) {
        val input = ByteBuffer.wrap(leftover + bytes.copyOf(length))
        val chars = CharBuffer.allocate(input.remaining() + 1)
        decoder.decode(input, chars, false)
        leftover = ByteArray(input.remaining()).also { input.get(it) }
        chars.flip()
        while (chars.hasRemaining()) process(chars.get())
    }

    /** Returns everything collected since the last call and clears it. */
    fun drain(): String = pending.toString().also { pending.setLength(0) }

    /** Discards collected text but keeps parser state, so a sequence split across chunks still parses. */
    fun discard() {
        pending.setLength(0)
    }

    /** The next printable characters equal to [text] will be treated as the server's echo and dropped. */
    fun expectEcho(text: String) {
        if (clock() > echoExpiresAt) expectedEcho.clear()
        text.filter { it >= ' ' && it != DEL }.forEach(expectedEcho::addLast)
        echoExpiresAt = clock() + ECHO_WINDOW_MS
    }

    private fun process(c: Char) {
        when (state) {
            State.Text -> processText(c)
            State.Escape -> state = when (c) {
                '[' -> State.Csi
                ']', 'P', 'X', '^', '_' -> State.OscOrString
                '(', ')', '*', '+', '-', '.', '/', '#', '%', ' ' -> State.Charset
                else -> State.Text
            }
            State.Csi -> if (c.code in 0x40..0x7E) state = State.Text
            State.OscOrString -> when (c) {
                BEL -> state = State.Text
                ESC -> state = State.OscOrStringEscape
            }
            State.OscOrStringEscape -> state = if (c == '\\') State.Text else State.OscOrString
            State.Charset -> state = State.Text
        }
    }

    private fun processText(c: Char) {
        when {
            c == ESC -> state = State.Escape
            c == CSI_C1 -> state = State.Csi
            c == '\n' -> {
                carriageReturnPending = false
                pending.append('\n')
            }
            c == '\r' -> carriageReturnPending = true
            c == '\b' -> eraseLastCharOnLine()
            c == '\t' -> appendPrintable(' ')
            c < ' ' || c == DEL || c.code in 0x80..0x9F -> Unit
            else -> appendPrintable(c)
        }
    }

    private fun appendPrintable(c: Char) {
        if (consumeEcho(c)) return
        if (carriageReturnPending) {
            carriageReturnPending = false
            pending.setLength(pending.lastIndexOf('\n') + 1)
        }
        pending.append(c)
    }

    private fun consumeEcho(c: Char): Boolean {
        if (expectedEcho.isEmpty()) return false
        if (clock() > echoExpiresAt) {
            expectedEcho.clear()
            return false
        }
        if (expectedEcho.first() == c) {
            expectedEcho.removeFirst()
            return true
        }
        expectedEcho.clear()
        return false
    }

    private fun eraseLastCharOnLine() {
        if (pending.isNotEmpty() && pending.last() != '\n') pending.setLength(pending.length - 1)
    }

    private companion object {
        const val ESC = '\u001b'
        const val BEL = '\u0007'
        const val DEL = '\u007f'
        const val CSI_C1 = '\u009b'
        const val ECHO_WINDOW_MS = 2_000L
    }
}

/**
 * Converts complete terminal output (from a command run with a TTY) into plain text: escape
 * sequences removed, CRLF turned into newlines, overwritten progress lines collapsed.
 */
fun terminalOutputToPlainText(bytes: ByteArray): String =
    AnsiTextExtractor().apply { feed(bytes) }.drain()

/** Collapses whitespace and blank lines so speech output is compact. */
fun normalizeForSpeech(text: String): String =
    text.lineSequence()
        .map { it.replace(MULTIPLE_SPACES, " ").trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")

private val MULTIPLE_SPACES = Regex(" {2,}")
