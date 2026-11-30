package com.ogomez92.vibessh.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class SshKeyFactoryTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun installProviders() = SecurityProviders.install()
    }

    @Test
    fun `generated ed25519 key can be read back by SSHJ`() {
        val generated = SshKeyFactory.generateEd25519("my laptop")
        assertTrue(generated.privateKey.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"))
        assertTrue(generated.publicKey.startsWith("ssh-ed25519 "))
        assertTrue(generated.publicKey.endsWith(" my-laptop"))
        assertFalse(generated.encrypted)

        val imported = SshKeyFactory.import("again", generated.privateKey, passphrase = null, rememberPassphrase = false)
        assertEquals(generated.fingerprint, imported.fingerprint)
        assertEquals("ssh-ed25519", imported.type)
    }

    @Test
    fun `garbage is rejected with a readable message`() {
        val error = assertThrows(KeyImportException::class.java) {
            SshKeyFactory.import("bad", "not a key", passphrase = null, rememberPassphrase = false)
        }
        assertTrue(error.message!!.isNotBlank())
    }

    @Test
    fun `encrypted keys are detected`() {
        assertTrue(SshKeyFactory.isEncrypted("-----BEGIN ENCRYPTED PRIVATE KEY-----\n..."))
        assertTrue(SshKeyFactory.isEncrypted("PuTTY-User-Key-File-3: ssh-ed25519\nEncryption: aes256-cbc\n"))
        assertFalse(SshKeyFactory.isEncrypted(SshKeyFactory.generateEd25519("k").privateKey))
    }

    @Test
    fun `encrypted key without passphrase asks for one`() {
        assertThrows(KeyImportException::class.java) {
            SshKeyFactory.import("enc", "-----BEGIN ENCRYPTED PRIVATE KEY-----\nAAAA\n-----END ENCRYPTED PRIVATE KEY-----", null, false)
        }
    }
}
