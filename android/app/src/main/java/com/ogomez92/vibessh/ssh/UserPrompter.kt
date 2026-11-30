package com.ogomez92.vibessh.ssh

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.minutes

/** Questions the SSH layer needs a human to answer while connecting. */
sealed interface Prompt {
    data class HostKey(
        val host: String,
        val port: Int,
        val keyType: String,
        val fingerprint: String,
        /** Non-null when the server's key differs from the one we saw before. */
        val previousFingerprint: String?,
    ) : Prompt {
        val isChanged: Boolean get() = previousFingerprint != null
    }

    data class Secret(
        val title: String,
        val message: String,
        val label: String,
        val allowRemember: Boolean,
    ) : Prompt
}

data class SecretAnswer(val value: String, val remember: Boolean)

/** A prompt waiting for an answer. Identity-based on purpose: two identical questions are distinct. */
class PendingPrompt internal constructor(val prompt: Prompt) {
    internal val answer = CompletableDeferred<Any?>()
}

/**
 * Lets background connection code suspend until the UI answers a question. The UI observes
 * [pending] and shows the first prompt as a dialog.
 */
class UserPrompter {
    private val queue = MutableStateFlow<List<PendingPrompt>>(emptyList())
    val pending: StateFlow<List<PendingPrompt>> = queue.asStateFlow()

    suspend fun confirmHostKey(prompt: Prompt.HostKey): Boolean = ask(prompt) as? Boolean ?: false

    suspend fun askSecret(prompt: Prompt.Secret): SecretAnswer? = ask(prompt) as? SecretAnswer

    fun answerHostKey(pending: PendingPrompt, accepted: Boolean) {
        pending.answer.complete(accepted)
    }

    fun answerSecret(pending: PendingPrompt, answer: SecretAnswer?) {
        pending.answer.complete(answer)
    }

    private suspend fun ask(prompt: Prompt): Any? {
        val pending = PendingPrompt(prompt)
        queue.update { it + pending }
        try {
            return withTimeoutOrNull(PROMPT_TIMEOUT) { pending.answer.await() }
        } finally {
            queue.update { it - pending }
        }
    }

    private companion object {
        val PROMPT_TIMEOUT = 5.minutes
    }
}
