package com.ogomez92.vibessh.data.backup

import com.ogomez92.vibessh.data.model.AuthMethod
import com.ogomez92.vibessh.data.model.Macro
import com.ogomez92.vibessh.data.model.ServerProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodecTest {
    private val contents = BackupContents(
        servers = listOf(ServerProfile(host = "example.org", username = "me", authMethod = AuthMethod.Password, password = "hunter2")),
        macros = listOf(Macro(name = "uptime", serverId = "x", command = "uptime")),
    )

    // A low iteration count keeps the test fast; production uses the default.
    private fun encode(password: String) = BackupCodec.encode(contents, password.toCharArray(), iterations = 1_000)

    @Test
    fun `round trip with the right password`() {
        val decoded = BackupCodec.decode(encode("correct horse"), "correct horse".toCharArray())
        assertEquals(contents.servers, decoded.servers)
        assertEquals(contents.macros, decoded.macros)
    }

    @Test
    fun `secrets are not stored in plain text`() {
        assertFalse(encode("correct horse").decodeToString().contains("hunter2"))
    }

    @Test
    fun `wrong password is rejected`() {
        val bytes = encode("correct horse")
        assertThrows(BackupException::class.java) { BackupCodec.decode(bytes, "wrong".toCharArray()) }
    }

    @Test
    fun `other files are rejected`() {
        assertThrows(BackupException::class.java) { BackupCodec.decode("{\"hello\":1}".toByteArray(), "x".toCharArray()) }
        assertThrows(BackupException::class.java) { BackupCodec.decode("not json".toByteArray(), "x".toCharArray()) }
    }
}
