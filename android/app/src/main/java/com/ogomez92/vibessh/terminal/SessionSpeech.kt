package com.ogomez92.vibessh.terminal

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What [SessionSpeech] needs to know at the moment it wants to speak. */
interface SpeechPolicy {
    /** Speech for this session is allowed right now (setting on, session active, app visible...). */
    val canSpeak: Boolean
    val speakEcho: Boolean
    val cursorFeedback: Boolean
    val speakFullScreenApps: Boolean
}

/**
 * Screen reader feedback for one terminal session: announces new output (debounced), and gives
 * character feedback when the user moves the cursor or deletes text, like a desktop screen reader.
 * Main thread only.
 */
class SessionSpeech(
    private val scope: CoroutineScope,
    private val terminal: TerminalController,
    private val policy: SpeechPolicy,
    private val speak: (String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val extractor = AnsiTextExtractor(clock)
    private var flushJob: Job? = null
    private var firstPendingAt = 0L
    private var cursorReadoutJob: Job? = null
    private var cursorMoveUntil = 0L

    var lastSpoken: String = ""
        private set

    fun onOutput(bytes: ByteArray) {
        extractor.feed(bytes)
        if (clock() < cursorMoveUntil) {
            // The response to a cursor key is mostly redraw noise; describe the cursor instead.
            extractor.discard()
            scheduleCursorReadout(QUIET_MS)
            return
        }
        if (terminal.isAlternateScreen && !policy.speakFullScreenApps) {
            extractor.discard()
            return
        }
        if (!extractor.hasPendingText) return
        if (flushJob?.isActive != true) firstPendingAt = clock()
        flushJob?.cancel()
        val waited = clock() - firstPendingAt
        flushJob = scope.launch {
            delay(if (waited >= MAX_WAIT_MS) 0 else QUIET_MS)
            flush()
        }
    }

    /** Called before sending text the user typed, so its echo can be skipped. */
    fun onUserTyped(text: String) {
        if (!policy.speakEcho) extractor.expectEcho(text)
    }

    /** Called before sending Left/Right so the character under the new cursor position is spoken. */
    fun onCursorKey() {
        if (!policy.cursorFeedback || terminal.isAlternateScreen) return
        cursorMoveUntil = clock() + CURSOR_WINDOW_MS
        scheduleCursorReadout(CURSOR_WINDOW_MS)
    }

    /** Called before sending Backspace: speaks the character about to be deleted. */
    fun onBackspace() {
        if (!policy.cursorFeedback || terminal.isAlternateScreen) return
        cursorMoveUntil = clock() + CURSOR_WINDOW_MS
        say(describeCharacter(terminal.characterBeforeCursor()))
    }

    fun say(text: String) {
        if (text.isBlank() || !policy.canSpeak) return
        lastSpoken = text
        speak(text)
    }

    fun repeatLast() {
        if (lastSpoken.isNotEmpty()) speak(lastSpoken)
    }

    private fun flush() {
        val text = normalizeForSpeech(extractor.drain())
        if (text.isEmpty()) return
        say(if (text.length > MAX_SPOKEN_CHARS) text.take(MAX_SPOKEN_CHARS) + "… output truncated" else text)
    }

    private fun scheduleCursorReadout(delayMs: Long) {
        cursorReadoutJob?.cancel()
        cursorReadoutJob = scope.launch {
            delay(delayMs)
            cursorMoveUntil = 0
            say(describeCharacter(terminal.characterAtCursor()))
        }
    }

    private companion object {
        const val QUIET_MS = 120L
        const val MAX_WAIT_MS = 600L
        const val CURSOR_WINDOW_MS = 250L
        const val MAX_SPOKEN_CHARS = 2_000
    }
}

fun describeCharacter(c: String): String = when (c) {
    "" -> "blank"
    " " -> "space"
    "\t" -> "tab"
    else -> c
}
