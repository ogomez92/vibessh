package com.ogomez92.vibessh.data.model

import kotlinx.serialization.Serializable
import java.util.UUID

const val DEFAULT_SSH_PORT = 22

fun newId(): String = UUID.randomUUID().toString()

/** Anything kept in a [com.ogomez92.vibessh.data.store.SecureListStore]. */
interface Identifiable {
    val id: String
}

@Serializable
enum class AuthMethod { Password, PublicKey }

@Serializable
data class ServerProfile(
    override val id: String = newId(),
    val name: String = "",
    val host: String,
    val port: Int = DEFAULT_SSH_PORT,
    val username: String,
    val authMethod: AuthMethod = AuthMethod.Password,
    /** Only present when the user chose to save the password. */
    val password: String? = null,
    val keyId: String? = null,
    /** Typed into the shell right after connecting, e.g. `tmux attach || tmux`. */
    val startupCommand: String = "",
    val lastConnectedAt: Long? = null,
) : Identifiable {
    val displayName: String get() = name.ifBlank { address }
    val address: String
        get() = if (port == DEFAULT_SSH_PORT) "$username@$host" else "$username@$host:$port"
}

@Serializable
data class SshKey(
    override val id: String = newId(),
    val name: String,
    /** Algorithm name as used by OpenSSH, e.g. `ssh-ed25519`. */
    val type: String,
    val privateKey: String,
    /** OpenSSH single-line public key, ready for `authorized_keys`. */
    val publicKey: String,
    val fingerprint: String,
    val encrypted: Boolean,
    /** Only present when the user chose to remember the passphrase. */
    val passphrase: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) : Identifiable

@Serializable
data class KnownHost(
    val host: String,
    val port: Int,
    val keyType: String,
    val fingerprint: String,
    val encodedKey: String,
) : Identifiable {
    override val id: String get() = idFor(host, port)

    companion object {
        fun idFor(host: String, port: Int) = "$host:$port"
    }
}

@Serializable
data class Macro(
    override val id: String = newId(),
    val name: String,
    val serverId: String,
    val command: String,
    val timeoutSeconds: Int = DEFAULT_MACRO_TIMEOUT_SECONDS,
    /** Run with a pseudo-terminal: needed by `sudo` with requiretty and programs that check for one. */
    val useTty: Boolean = false,
) : Identifiable {
    companion object {
        const val DEFAULT_MACRO_TIMEOUT_SECONDS = 120
    }
}

@Serializable
enum class MacroRunStatus { Running, Succeeded, Failed }

@Serializable
data class MacroRun(
    override val id: String = newId(),
    val macroId: String,
    val macroName: String,
    val serverName: String,
    val command: String,
    val usedTty: Boolean = false,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val status: MacroRunStatus = MacroRunStatus.Running,
    val exitCode: Int? = null,
    val stdout: String = "",
    val stderr: String = "",
    val error: String? = null,
) : Identifiable {
    val durationMillis: Long? get() = finishedAt?.minus(startedAt)

    /** One sentence describing the outcome, used for notifications and speech. */
    val summary: String
        get() = when (status) {
            MacroRunStatus.Running -> "$macroName is running on $serverName"
            MacroRunStatus.Succeeded -> "$macroName succeeded on $serverName"
            MacroRunStatus.Failed -> buildString {
                append("$macroName failed on $serverName")
                when {
                    error != null -> append(": $error")
                    exitCode != null -> append(" with exit code $exitCode")
                }
            }
        }
}
