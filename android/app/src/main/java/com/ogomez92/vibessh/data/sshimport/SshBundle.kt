package com.ogomez92.vibessh.data.sshimport

import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/** The files of an imported .ssh folder, keyed by path relative to that folder ('/' separated). */
class SshBundle(val files: Map<String, ByteArray>) {

    fun text(path: String): String? = files[path]?.decodeToString()

    /** Finds a file by relative path, falling back to a unique file with the same name anywhere. */
    fun find(relativePath: String): String? {
        if (relativePath in files) return relativePath
        val name = relativePath.substringAfterLast('/')
        return files.keys.filter { it.substringAfterLast('/') == name }.singleOrNull()
    }

    /** Files matching an Include pattern such as `config.d/` followed by `*`, or `~/.ssh/work.conf`. */
    fun matching(includePattern: String): List<String> {
        val relative = identityFileToRelativePath(includePattern)
        val regex = Regex(relative.split('*').joinToString(".*") { Regex.escape(it) })
        return files.keys.filter { regex.matches(it) }.sorted()
    }

    companion object {
        const val MAX_FILE_BYTES = 1024 * 1024
        const val MAX_FILES = 1000

        /** Reads a zip in memory (nothing is written to disk), skipping macOS metadata. */
        fun fromZip(input: InputStream): SshBundle {
            val raw = mutableMapOf<String, ByteArray>()
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    if (entry.isDirectory || name.startsWith("__MACOSX/") || name.substringAfterLast('/').startsWith("._")) continue
                    if (raw.size >= MAX_FILES) throw IOException("The zip has too many files to be a .ssh folder.")
                    val bytes = zip.readLimited() ?: continue // Too large to be a key or config file.
                    raw[name] = bytes
                }
            }
            return normalize(raw)
        }

        /**
         * Makes paths relative to the .ssh folder, whether the zip holds the folder itself, its
         * contents, or a whole home directory.
         */
        fun normalize(raw: Map<String, ByteArray>): SshBundle {
            val config = raw.keys.filter { it.substringAfterLast('/') == "config" }.minByOrNull { it.count { c -> c == '/' } }
            val root = when {
                config != null -> config.substringBeforeLast('/', "")
                else -> raw.keys.firstNotNullOfOrNull { path ->
                    path.indexOf(".ssh/").takeIf { it >= 0 }?.let { path.substring(0, it + ".ssh".length) }
                } ?: ""
            }
            val files = if (root.isEmpty()) raw else raw.filterKeys { it.startsWith("$root/") }.mapKeys { it.key.removePrefix("$root/") }
            return SshBundle(files)
        }

        private fun InputStream.readLimited(): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            while (true) {
                val read = read(chunk)
                if (read < 0) break
                out.write(chunk, 0, read)
                if (out.size() > MAX_FILE_BYTES) {
                    // Drain the rest of this entry so the next one can be read.
                    while (read(chunk) >= 0) Unit
                    return null
                }
            }
            return out.toByteArray()
        }
    }
}
