package com.ogomez92.vibessh.terminal

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionSpeechTest {
    private val spoken = mutableListOf<String>()
    private val terminal = TerminalController(100) {}

    private class Policy(
        override var canSpeak: Boolean = true,
        override var speakEcho: Boolean = false,
        override var cursorFeedback: Boolean = true,
        override var speakFullScreenApps: Boolean = true,
    ) : SpeechPolicy

    private fun TestScope.speech(policy: Policy = Policy()) =
        SessionSpeech(this, terminal, policy, speak = { spoken += it }, clock = { currentTime })

    private fun SessionSpeech.output(text: String) {
        terminal.append(text.toByteArray())
        onOutput(text.toByteArray())
    }

    @Test
    fun `bursts of output are spoken once`() = runTest {
        val speech = speech()
        speech.output("one\r\n")
        speech.output("two\r\n")
        advanceUntilIdle()
        assertEquals(listOf("one\ntwo"), spoken)
    }

    @Test
    fun `nothing is spoken when the policy forbids it`() = runTest {
        val speech = speech(Policy(canSpeak = false))
        speech.output("quiet\r\n")
        advanceUntilIdle()
        assertTrue(spoken.isEmpty())
    }

    @Test
    fun `typed echo is not spoken`() = runTest {
        val speech = speech()
        speech.onUserTyped("pwd\r")
        speech.output("pwd\r\n/home/user\r\n")
        advanceUntilIdle()
        assertEquals(listOf("/home/user"), spoken)
    }

    @Test
    fun `cursor keys speak the character under the cursor instead of the redraw`() = runTest {
        val speech = speech()
        terminal.append("echo hi".toByteArray())
        advanceUntilIdle()
        speech.onCursorKey()
        speech.output("\b")
        advanceUntilIdle()
        assertEquals(listOf("i"), spoken)
    }

    @Test
    fun `backspace speaks the deleted character`() = runTest {
        val speech = speech()
        terminal.append("abc".toByteArray())
        speech.onBackspace()
        assertEquals(listOf("c"), spoken)
    }

    @Test
    fun `full screen programs can be silenced`() = runTest {
        val speech = speech(Policy(speakFullScreenApps = false))
        speech.output("\u001b[?1049hhtop output")
        advanceUntilIdle()
        assertTrue(spoken.isEmpty())
    }
}
