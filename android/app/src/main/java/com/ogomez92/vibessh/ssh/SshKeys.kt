package com.ogomez92.vibessh.ssh

import com.ogomez92.vibessh.data.model.SshKey
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.userauth.password.PasswordUtils
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.util.OpenSSHPrivateKeyUtil
import org.bouncycastle.crypto.util.OpenSSHPublicKeyUtil
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.util.Base64

class KeyImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Public key details shown to users (fingerprints) and stored for host verification. */
data class PublicKeyInfo(val type: String, val encoded: String, val fingerprint: String) {
    fun authorizedKeysLine(comment: String): String = listOf(type, encoded, comment).filter { it.isNotBlank() }.joinToString(" ")

    companion object {
        fun of(key: PublicKey): PublicKeyInfo {
            val blob = Buffer.PlainBuffer().putPublicKey(key).compactData
            return PublicKeyInfo(KeyType.fromKey(key).toString(), base64(blob), fingerprint(blob))
        }
    }
}

/** OpenSSH-style `SHA256:...` fingerprint of a public key blob. */
fun fingerprint(blob: ByteArray): String =
    "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(blob))

private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

object SshKeyFactory {

    /** Creates a new unencrypted Ed25519 key in OpenSSH format. */
    fun generateEd25519(name: String): SshKey {
        val generator = Ed25519KeyPairGenerator().apply { init(Ed25519KeyGenerationParameters(SecureRandom())) }
        val pair = generator.generateKeyPair()
        val publicBlob = OpenSSHPublicKeyUtil.encodePublicKey(pair.public)
        val privatePem = pem("OPENSSH PRIVATE KEY", OpenSSHPrivateKeyUtil.encodePrivateKey(pair.private))
        val comment = comment(name)
        return SshKey(
            name = name,
            type = "ssh-ed25519",
            privateKey = privatePem,
            publicKey = "ssh-ed25519 ${base64(publicBlob)} $comment",
            fingerprint = fingerprint(publicBlob),
            encrypted = false,
        )
    }

    /**
     * Parses a private key in any format SSHJ understands (OpenSSH, PEM/PKCS#1, PKCS#8, PuTTY).
     * [passphrase] is required for encrypted keys.
     */
    fun import(name: String, privateKey: String, passphrase: String?, rememberPassphrase: Boolean): SshKey {
        val text = privateKey.trim().replace("\r\n", "\n") + "\n"
        val encrypted = isEncrypted(text)
        if (encrypted && passphrase.isNullOrEmpty()) {
            throw KeyImportException("This key is protected by a passphrase. Enter it to import the key.")
        }
        val publicKey = try {
            val finder = passphrase?.takeIf { encrypted }?.let { PasswordUtils.createOneOff(it.toCharArray()) }
            val noPublicKey: String? = null
            SSHClient(sharedConfig).loadKeys(text, noPublicKey, finder).public
        } catch (e: Exception) {
            val reason = if (encrypted) "The passphrase is wrong or the key is damaged." else "This is not a supported private key."
            throw KeyImportException(reason, e)
        }
        val info = PublicKeyInfo.of(publicKey)
        return SshKey(
            name = name,
            type = info.type,
            privateKey = text,
            publicKey = info.authorizedKeysLine(comment(name)),
            fingerprint = info.fingerprint,
            encrypted = encrypted,
            passphrase = passphrase?.takeIf { encrypted && rememberPassphrase },
        )
    }

    /**
     * Imports a passphrase-protected key without decrypting it, taking its identity from the matching
     * `.pub` line. The passphrase is asked for when connecting.
     */
    fun encryptedWithPublicKey(name: String, privateKey: String, publicKeyLine: String): SshKey {
        val parts = publicKeyLine.trim().split(Regex("\\s+"))
        if (parts.size < 2) throw KeyImportException("The .pub file is not a valid public key.")
        val blob = runCatching { Base64.getDecoder().decode(parts[1]) }
            .getOrElse { throw KeyImportException("The .pub file is not a valid public key.", it) }
        return SshKey(
            name = name,
            type = parts[0],
            privateKey = privateKey.trim().replace("\r\n", "\n") + "\n",
            publicKey = "${parts[0]} ${parts[1]} ${comment(name)}",
            fingerprint = fingerprint(blob),
            encrypted = true,
        )
    }

    fun isEncrypted(privateKey: String): Boolean = when {
        "ENCRYPTED" in privateKey -> true
        "BEGIN OPENSSH PRIVATE KEY" in privateKey -> openSshCipherName(privateKey) != "none"
        privateKey.startsWith("PuTTY-User-Key-File") -> "Encryption: none" !in privateKey
        else -> false
    }

    /** Reads the cipher name from an `openssh-key-v1` container. */
    private fun openSshCipherName(pem: String): String? = runCatching {
        val body = pem.lineSequence().filterNot { it.startsWith("-----") }.joinToString("").trim()
        val bytes = Base64.getMimeDecoder().decode(body)
        val magic = "openssh-key-v1\u0000".toByteArray()
        if (!bytes.copyOfRange(0, magic.size).contentEquals(magic)) return null
        val buffer = Buffer.PlainBuffer(bytes.copyOfRange(magic.size, bytes.size))
        buffer.readString()
    }.getOrNull()

    private fun pem(label: String, der: ByteArray): String {
        val body = base64(der).chunked(70).joinToString("\n")
        return "-----BEGIN $label-----\n$body\n-----END $label-----\n"
    }

    private fun comment(name: String) = name.trim().replace(Regex("\\s+"), "-").ifEmpty { "vibessh" }

    private val sharedConfig by lazy { DefaultConfig() }
}
