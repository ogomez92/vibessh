package com.ogomez92.vibessh.data.sshimport

import com.ogomez92.vibessh.data.model.KnownHost
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.ssh.SecurityProviders
import com.ogomez92.vibessh.ssh.SshKeyFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SshImportPlannerTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun installProviders() = SecurityProviders.install()
    }

    private val workKey = SshKeyFactory.generateEd25519("work")
    private val defaultKey = SshKeyFactory.generateEd25519("default")

    private fun zip(files: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            files.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val config = """
        Host work
          HostName work.example.com
          User alice
          IdentityFile ~/.ssh/keys/work
        Host home
          HostName 192.168.1.2
          Port 2222
          User pi
        Host nouser
          HostName nouser.example
          IdentityFile ~/.ssh/missing_key
    """.trimIndent()

    private val knownHosts = """
        work.example.com,10.0.0.5 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl
        [192.168.1.2]:2222 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl
        |1|hashedsalt=|hashedhost= ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl
        *.wild ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl
    """.trimIndent()

    private fun bundle(prefix: String = ".ssh/") = SshBundle.fromZip(
        ByteArrayInputStream(
            zip(
                mapOf(
                    "${prefix}config" to config,
                    "${prefix}keys/work" to workKey.privateKey,
                    "${prefix}keys/work.pub" to workKey.publicKey,
                    "${prefix}id_ed25519" to defaultKey.privateKey,
                    "${prefix}known_hosts" to knownHosts,
                    "${prefix}notes.txt" to "not a key",
                    "__MACOSX/.ssh/._config" to "junk",
                ),
            ),
        ),
    )

    @Test
    fun `zip layout is normalized to the ssh folder`() {
        for (prefix in listOf(".ssh/", "", "home/alice/.ssh/")) {
            val files = bundle(prefix).files.keys
            assertTrue("prefix '$prefix': $files", "config" in files && "keys/work" in files)
            assertFalse(files.any { it.contains("__MACOSX") })
        }
    }

    @Test
    fun `servers keys and known hosts are planned`() {
        val plan = SshImportPlanner.plan(bundle(), emptyList(), emptyList())

        assertEquals(listOf("id_ed25519", "keys/work"), plan.keys.map { it.path })
        assertTrue(plan.keys.none { it.encrypted })

        val work = plan.servers.first { it.alias == "work" }
        assertEquals("keys/work", work.keyPath)
        assertEquals("alice", work.user)

        val home = plan.servers.first { it.alias == "home" }
        assertEquals(2222, home.port)
        assertEquals("id_ed25519", home.keyPath) // ssh's default key
        assertTrue(home.notes.any { "default key" in it })

        val noUser = plan.servers.first { it.alias == "nouser" }
        assertNull(noUser.keyPath)
        assertNull(noUser.user)
        assertTrue(noUser.notes.any { "missing_key" in it })

        assertEquals(setOf("work.example.com:22", "10.0.0.5:22", "192.168.1.2:2222"), plan.knownHosts.map { it.id }.toSet())
        assertTrue(plan.warnings.any { "hashed" in it })
    }

    @Test
    fun `existing servers and known hosts are recognised`() {
        val existing = listOf(ServerProfile(name = "My work", host = "WORK.example.com", username = "alice"))
        val trusted = listOf(KnownHost("10.0.0.5", 22, "ssh-ed25519", "x", "y"))
        val plan = SshImportPlanner.plan(bundle(), existing, trusted)
        assertEquals("My work", plan.servers.first { it.alias == "work" }.duplicateOf)
        assertFalse(plan.knownHosts.any { it.id == "10.0.0.5:22" })
    }

    @Test
    fun `encrypted key with a pub file can be imported without its passphrase`() {
        val fakeEncrypted = "-----BEGIN ENCRYPTED PRIVATE KEY-----\nAAAA\n-----END ENCRYPTED PRIVATE KEY-----\n"
        val files = mapOf("id_ecdsa" to fakeEncrypted, "id_ecdsa.pub" to workKey.publicKey, "lonely" to fakeEncrypted)
        val plan = SshImportPlanner.plan(SshBundle(files.mapValues { it.value.toByteArray() }), emptyList(), emptyList())

        val withPub = plan.keys.first { it.path == "id_ecdsa" }
        assertTrue(withPub.encrypted && !withPub.needsPassphrase)
        assertTrue(plan.keys.first { it.path == "lonely" }.needsPassphrase)

        val key = SshKeyFactory.encryptedWithPublicKey("id_ecdsa", fakeEncrypted, withPub.publicKey!!)
        assertEquals(workKey.fingerprint, key.fingerprint)
        assertTrue(key.encrypted)
        assertNull(key.passphrase)
    }

    @Test
    fun `a zip without config still yields keys`() {
        val files = mapOf("id_ed25519" to defaultKey.privateKey.toByteArray())
        val plan = SshImportPlanner.plan(SshBundle(files), emptyList(), emptyList())
        assertTrue(plan.servers.isEmpty())
        assertEquals(1, plan.keys.size)
        assertTrue(plan.warnings.any { "No config" in it })
    }
}
