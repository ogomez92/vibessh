package com.ogomez92.vibessh.sftp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.RemoteResourceInfo
import net.schmizz.sshj.sftp.SFTPClient

data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val isSymlink: Boolean,
    val size: Long,
    /** Milliseconds since the epoch. */
    val modifiedAt: Long,
    val permissions: String,
) {
    val isHidden: Boolean get() = name.startsWith(".")
}

/** POSIX path helpers for remote paths (always '/' separated, regardless of the phone). */
object RemotePath {
    fun join(directory: String, name: String): String = when {
        directory.isEmpty() -> name
        directory.endsWith("/") -> directory + name
        else -> "$directory/$name"
    }

    fun parent(path: String): String? {
        val trimmed = path.trimEnd('/')
        if (trimmed.isEmpty()) return null
        val index = trimmed.lastIndexOf('/')
        return when {
            index < 0 -> null
            index == 0 -> "/"
            else -> trimmed.substring(0, index)
        }
    }

    fun name(path: String): String = path.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }

    /** Strips characters that are not allowed in a single path component. */
    fun sanitizeName(name: String): String = name.replace('/', '_').replace('\u0000', '_').trim().ifEmpty { "file" }
}

object RemoteFiles {
    suspend fun list(sftp: SFTPClient, directory: String): List<RemoteEntry> = withContext(Dispatchers.IO) {
        sftp.ls(directory)
            .filterNot { it.name == "." || it.name == ".." }
            .map { it.toEntry(sftp) }
    }

    suspend fun home(sftp: SFTPClient): String = withContext(Dispatchers.IO) { sftp.canonicalize(".") }

    suspend fun deleteRecursively(sftp: SFTPClient, entry: RemoteEntry): Unit = withContext(Dispatchers.IO) {
        if (entry.isDirectory && !entry.isSymlink) {
            list(sftp, entry.path).forEach { deleteRecursively(sftp, it) }
            sftp.rmdir(entry.path)
        } else {
            sftp.rm(entry.path)
        }
    }

    private fun RemoteResourceInfo.toEntry(sftp: SFTPClient): RemoteEntry {
        val type = attributes.type
        val isLink = type == FileMode.Type.SYMLINK
        // A symlink is shown as a folder when it points at one, so it can be browsed into.
        val target = if (isLink) runCatching { sftp.stat(path) }.getOrNull() else null
        val isDir = type == FileMode.Type.DIRECTORY || target?.type == FileMode.Type.DIRECTORY
        return RemoteEntry(
            name = name,
            path = path,
            isDirectory = isDir,
            isSymlink = isLink,
            size = (target ?: attributes).size,
            modifiedAt = attributes.mtime * 1000,
            permissions = permissionString(attributes.mode.permissionsMask, isDir, isLink),
        )
    }

    private fun permissionString(mask: Int, isDir: Boolean, isLink: Boolean): String {
        val chars = "rwxrwxrwx"
        val bits = chars.indices.joinToString("") { i -> if (mask and (1 shl (8 - i)) != 0) chars[i].toString() else "-" }
        val prefix = when {
            isLink -> "l"
            isDir -> "d"
            else -> "-"
        }
        return prefix + bits
    }
}
