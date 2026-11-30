package com.ogomez92.vibessh.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyMapperTest {
    @Test
    fun `ctrl letters map to control characters`() {
        assertEquals(3, KeyMapper.controlCode('c'.code))
        assertEquals(3, KeyMapper.controlCode('C'.code))
        assertEquals(26, KeyMapper.controlCode('z'.code))
    }

    @Test
    fun `ctrl symbols follow xterm`() {
        assertEquals(0, KeyMapper.controlCode(' '.code))
        assertEquals(27, KeyMapper.controlCode('['.code))
        assertEquals(28, KeyMapper.controlCode('\\'.code))
        assertEquals(31, KeyMapper.controlCode('/'.code))
        assertEquals(127, KeyMapper.controlCode('?'.code))
        assertNull(KeyMapper.controlCode('é'.code))
    }

    @Test
    fun `modifiers apply to the first character only`() {
        assertEquals("\u0003at", KeyMapper.applyModifiers("cat", ctrl = true, alt = false))
        assertEquals("\u001bb", KeyMapper.applyModifiers("b", ctrl = false, alt = true))
        assertEquals("\u001b\u0001", KeyMapper.applyModifiers("a", ctrl = true, alt = true))
        assertEquals("plain", KeyMapper.applyModifiers("plain", ctrl = false, alt = false))
    }
}
