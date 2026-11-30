package com.ogomez92.vibessh.ssh

import com.ogomez92.vibessh.data.model.AuthMethod
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.model.SshKey
import com.ogomez92.vibessh.data.store.SecureListStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.method.AuthKeyboardInteractive
import net.schmizz.sshj.userauth.method.AuthPassword
import net.schmizz.sshj.userauth.method.PasswordResponseProvider
import net.schmizz.sshj.userauth.password.PasswordFinder
import net.schmizz.sshj.userauth.password.Resource

/** Secrets typed during this app run, reused on automatic reconnects without asking again. */
class CredentialCache {
    @Volatile var password: String? = null
    @Volatile var passphrase: String? = null
}

/** Connection failures that retrying cannot fix. */
class SshSetupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Opens and authenticates SSH connections. */
class SshConnector(
    private val servers: SecureListStore<ServerProfile>,
    private val keys: SecureListStore<SshKey>,
    private val hostKeyVerifier: HostKeyVerifier,
    private val prompter: UserPrompter,
) {
    suspend fun connect(
        profile: ServerProfile,
        credentials: CredentialCache,
        keepAliveSeconds: Int,
    ): SSHClient = withContext(Dispatchers.IO) {
        val config = DefaultConfig().apply { keepAliveProvider = KeepAliveProvider.KEEP_ALIVE }
        val client = SSHClient(config)
        try {
            client.addHostKeyVerifier(hostKeyVerifier)
            client.connectTimeout = CONNECT_TIMEOUT_MS
            // Must be set before connect(): the keep-alive thread only starts if enabled at that point.
            client.connection.keepAlive.keepAliveInterval = keepAliveSeconds
            client.connect(profile.host, profile.port)
            authenticate(client, profile, credentials)
            servers.find(profile.id)?.let { servers.upsert(it.copy(lastConnectedAt = System.currentTimeMillis())) }
            client
        } catch (t: Throwable) {
            runCatching { client.disconnect() }
            throw t
        }
    }

    private suspend fun authenticate(client: SSHClient, profile: ServerProfile, credentials: CredentialCache) {
        when (profile.authMethod) {
            AuthMethod.Password -> {
                val finder = PromptingPasswordFinder(initial = profile.password ?: credentials.password) { retry ->
                    val answer = prompter.askSecret(
                        Prompt.Secret(
                            title = "Password for ${profile.address}",
                            message = if (retry) "That did not work. Enter the password again." else "Enter the password to log in.",
                            label = "Password",
                            allowRemember = true,
                        ),
                    ) ?: return@PromptingPasswordFinder null
                    credentials.password = answer.value
                    if (answer.remember) servers.find(profile.id)?.let { servers.upsert(it.copy(password = answer.value)) }
                    answer.value
                }
                client.auth(profile.username, AuthPassword(finder), AuthKeyboardInteractive(PasswordResponseProvider(finder)))
            }

            AuthMethod.PublicKey -> {
                val key = profile.keyId?.let { keys.find(it) }
                    ?: throw SshSetupException("The SSH key for this server no longer exists. Edit the server and choose a key.")
                val finder = PromptingPasswordFinder(initial = key.passphrase ?: credentials.passphrase) { retry ->
                    val answer = prompter.askSecret(
                        Prompt.Secret(
                            title = "Passphrase for key ${key.name}",
                            message = if (retry) "Wrong passphrase. Try again." else "This key is protected by a passphrase.",
                            label = "Passphrase",
                            allowRemember = true,
                        ),
                    ) ?: return@PromptingPasswordFinder null
                    credentials.passphrase = answer.value
                    if (answer.remember) keys.upsert(key.copy(passphrase = answer.value))
                    answer.value
                }
                val noPublicKey: String? = null
                val provider = client.loadKeys(key.privateKey, noPublicKey, finder)
                client.authPublickey(profile.username, provider)
            }
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
    }
}

/**
 * Supplies a saved secret first, then asks the user (blocking SSHJ's thread) on failure.
 * Returning null makes SSHJ give up, which is how "Cancel" in the dialog works.
 */
private class PromptingPasswordFinder(
    private val initial: String?,
    private val ask: suspend (retry: Boolean) -> String?,
) : PasswordFinder {
    private var attempts = 0

    override fun reqPassword(resource: Resource<*>?): CharArray? {
        val value = if (attempts == 0 && initial != null) initial else runBlocking { ask(attempts > 0) }
        attempts++
        return value?.toCharArray()
    }

    override fun shouldRetry(resource: Resource<*>?): Boolean = attempts < MAX_ATTEMPTS

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}
