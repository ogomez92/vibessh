package com.ogomez92.vibessh.data.backup

import com.ogomez92.vibessh.data.model.KnownHost
import com.ogomez92.vibessh.data.model.Macro
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.model.SshKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Everything a user would lose when moving to a new device. */
@Serializable
data class BackupContents(
    val servers: List<ServerProfile> = emptyList(),
    val keys: List<SshKey> = emptyList(),
    val macros: List<Macro> = emptyList(),
    val knownHosts: List<KnownHost> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
private data class BackupEnvelope(
    val format: String,
    val version: Int,
    val kdf: String,
    val iterations: Int,
    val salt: String,
    val iv: String,
    val data: String,
)

class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Password-protected backup files: PBKDF2-HMAC-SHA256 derives an AES-256-GCM key, so a backup is
 * portable across devices (unlike data encrypted with the device Keystore).
 */
object BackupCodec {
    private const val FORMAT = "vibessh-backup"
    private const val VERSION = 1
    private const val KDF = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 310_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    const val MIN_PASSWORD_LENGTH = 8

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val random = SecureRandom()

    fun encode(contents: BackupContents, password: CharArray, iterations: Int = ITERATIONS): ByteArray {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt, iterations), GCMParameterSpec(TAG_BITS, iv))
        val plain = json.encodeToString(BackupContents.serializer(), contents).encodeToByteArray()
        val envelope = BackupEnvelope(
            format = FORMAT,
            version = VERSION,
            kdf = KDF,
            iterations = iterations,
            salt = b64(salt),
            iv = b64(iv),
            data = b64(cipher.doFinal(plain)),
        )
        return json.encodeToString(BackupEnvelope.serializer(), envelope).encodeToByteArray()
    }

    fun decode(bytes: ByteArray, password: CharArray): BackupContents {
        val envelope = try {
            json.decodeFromString(BackupEnvelope.serializer(), bytes.decodeToString())
        } catch (e: SerializationException) {
            throw BackupException("This file is not a VibeSSH backup.", e)
        } catch (e: IllegalArgumentException) {
            throw BackupException("This file is not a VibeSSH backup.", e)
        }
        if (envelope.format != FORMAT) throw BackupException("This file is not a VibeSSH backup.")
        if (envelope.version > VERSION) throw BackupException("This backup was made by a newer version of VibeSSH.")
        val plain = try {
            val key = deriveKey(password, unb64(envelope.salt), envelope.iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, unb64(envelope.iv)))
            cipher.doFinal(unb64(envelope.data))
        } catch (e: GeneralSecurityException) {
            throw BackupException("Wrong password, or the backup file is damaged.", e)
        }
        return try {
            json.decodeFromString(BackupContents.serializer(), plain.decodeToString())
        } catch (e: SerializationException) {
            throw BackupException("The backup content is damaged.", e)
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val keyBytes = SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
            return SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun unb64(text: String) = Base64.getDecoder().decode(text)
}
