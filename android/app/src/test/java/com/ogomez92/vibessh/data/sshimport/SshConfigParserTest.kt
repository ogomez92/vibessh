package com.ogomez92.vibessh.data.sshimport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SshConfigParserTest {
    private val config = """
        # Global defaults
        ServerAliveInterval 30

        Host work-box work
            HostName 10.0.0.5
            User alice
            Port 2200
            IdentityFile ~/.ssh/work_ed25519

        Host pi
          Hostname=raspberrypi.local
          IdentityFile "/home/alice/.ssh/keys/pi key"

        Host jumpy
            HostName internal.example
            ProxyJump bastion

        Host *.example.org
            User deploy

        Host build.example.org

        Host * !pi
            IdentityFile %d/.ssh/id_rsa
            User fallback
    """.trimIndent()

    private val blocks = SshConfigParser.parse(config)

    @Test
    fun `aliases skip wildcard patterns`() {
        assertEquals(listOf("work-box", "work", "pi", "jumpy", "build.example.org"), SshConfigParser.aliases(blocks))
    }

    @Test
    fun `host options resolve with first value winning`() {
        val work = SshConfigParser.resolve(blocks, "work")
        assertEquals("10.0.0.5", work.hostName)
        assertEquals("alice", work.user)
        assertEquals(2200, work.port)
    }

    @Test
    fun `identity files accumulate in order`() {
        val work = SshConfigParser.resolve(blocks, "work")
        assertEquals(listOf("~/.ssh/work_ed25519", "%d/.ssh/id_rsa"), work.identityFiles)
    }

    @Test
    fun `negated patterns exclude a host`() {
        val pi = SshConfigParser.resolve(blocks, "pi")
        assertEquals(listOf("/home/alice/.ssh/keys/pi key"), pi.identityFiles)
        assertNull(pi.user)
        assertEquals("raspberrypi.local", pi.hostName)
    }

    @Test
    fun `wildcard blocks supply defaults`() {
        val build = SshConfigParser.resolve(blocks, "build.example.org")
        assertEquals("deploy", build.user)
        assertEquals("build.example.org", build.hostName)
    }

    @Test
    fun `unsupported options are reported`() {
        assertTrue(SshConfigParser.resolve(blocks, "jumpy").unsupported.single().startsWith("ProxyJump"))
    }

    @Test
    fun `match blocks never apply`() {
        val parsed = SshConfigParser.parse("Match host x\n  User nobody\nHost a\n  HostName a.example")
        assertNull(SshConfigParser.resolve(parsed, "a").user)
    }

    @Test
    fun `hostname token is replaced`() {
        val parsed = SshConfigParser.parse("Host web\n  HostName %h.example.com\n  User me")
        assertEquals("web.example.com", SshConfigParser.resolve(parsed, "web").hostName)
    }

    @Test
    fun `include files are expanded in place`() {
        val parsed = SshConfigParser.parse("Include config.d/*\nHost b\n  User bob") { pattern ->
            if (pattern == "config.d/*") listOf("Host a\n  HostName a.example\n  User ann") else emptyList()
        }
        assertEquals(listOf("a", "b"), SshConfigParser.aliases(parsed))
        assertEquals("ann", SshConfigParser.resolve(parsed, "a").user)
    }

    @Test
    fun `pattern matching`() {
        assertTrue(SshConfigParser.matches(listOf("*.example.org"), "a.example.org"))
        assertFalse(SshConfigParser.matches(listOf("*", "!pi"), "pi"))
        assertTrue(SshConfigParser.matches(listOf("web?"), "WEB1"))
    }

    @Test
    fun `identity paths are reduced to the imported folder`() {
        assertEquals("id_ed25519", identityFileToRelativePath("~/.ssh/id_ed25519"))
        assertEquals("keys/pi key", identityFileToRelativePath("\"/home/alice/.ssh/keys/pi key\""))
        assertEquals("id_rsa", identityFileToRelativePath("%d/.ssh/id_rsa"))
        assertEquals("work", identityFileToRelativePath("C:\\Users\\me\\.ssh\\work"))
        assertEquals("other.key", identityFileToRelativePath("/etc/keys/other.key"))
        assertEquals("plain", identityFileToRelativePath("plain"))
    }
}
