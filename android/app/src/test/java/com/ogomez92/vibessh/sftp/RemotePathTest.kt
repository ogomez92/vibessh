package com.ogomez92.vibessh.sftp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemotePathTest {
    @Test
    fun join() {
        assertEquals("/home/user/file", RemotePath.join("/home/user", "file"))
        assertEquals("/file", RemotePath.join("/", "file"))
        assertEquals("/a/b", RemotePath.join("/a/", "b"))
    }

    @Test
    fun parent() {
        assertEquals("/home", RemotePath.parent("/home/user"))
        assertEquals("/home", RemotePath.parent("/home/user/"))
        assertEquals("/", RemotePath.parent("/home"))
        assertNull(RemotePath.parent("/"))
    }

    @Test
    fun name() {
        assertEquals("user", RemotePath.name("/home/user/"))
        assertEquals("/", RemotePath.name("/"))
    }

    @Test
    fun `sanitized names cannot escape the folder`() {
        assertEquals(".._etc_passwd", RemotePath.sanitizeName("../etc/passwd"))
        assertEquals("file", RemotePath.sanitizeName("   "))
    }
}
