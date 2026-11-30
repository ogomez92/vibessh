package com.ogomez92.vibessh.data.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroCompatibilityTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `macros saved before the TTY option load with it off`() {
        val old = """{"id":"1","name":"uptime","serverId":"s","command":"uptime","timeoutSeconds":60}"""
        assertFalse(json.decodeFromString(Macro.serializer(), old).useTty)
    }

    @Test
    fun `TTY option survives a round trip`() {
        val macro = Macro(name = "sudo", serverId = "s", command = "sudo -n true", useTty = true)
        assertTrue(json.decodeFromString(Macro.serializer(), json.encodeToString(Macro.serializer(), macro)).useTty)
    }
}
