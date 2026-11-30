package com.ogomez92.vibessh.data.backup

import android.content.ContentResolver
import android.net.Uri
import com.ogomez92.vibessh.data.model.Identifiable
import com.ogomez92.vibessh.data.model.KnownHost
import com.ogomez92.vibessh.data.model.Macro
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.model.SshKey
import com.ogomez92.vibessh.data.store.SecureListStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class RestoreSummary(val servers: Int, val keys: Int, val macros: Int, val knownHosts: Int) {
    override fun toString() =
        "Restored ${count(servers, "server")}, ${count(keys, "key")}, ${count(macros, "macro")} " +
            "and ${count(knownHosts, "known host")}."

    private fun count(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"
}

/** Writes and reads password-protected backup files through the Storage Access Framework. */
class BackupManager(
    private val resolver: ContentResolver,
    private val servers: SecureListStore<ServerProfile>,
    private val keys: SecureListStore<SshKey>,
    private val macros: SecureListStore<Macro>,
    private val knownHosts: SecureListStore<KnownHost>,
) {
    suspend fun export(target: Uri, password: CharArray) {
        val contents = BackupContents(
            servers = servers.snapshot(),
            keys = keys.snapshot(),
            macros = macros.snapshot(),
            knownHosts = knownHosts.snapshot(),
        )
        withContext(Dispatchers.IO) {
            val bytes = BackupCodec.encode(contents, password)
            val stream = resolver.openOutputStream(target, "wt") ?: throw BackupException("Cannot write to that file.")
            stream.use { it.write(bytes) }
        }
    }

    /** Merges a backup into the current data; records with the same id are replaced. */
    suspend fun restore(source: Uri, password: CharArray): RestoreSummary {
        val contents = withContext(Dispatchers.IO) {
            val stream = resolver.openInputStream(source) ?: throw BackupException("Cannot read that file.")
            BackupCodec.decode(stream.use { it.readBytes() }, password)
        }
        servers.mergeAll(contents.servers)
        keys.mergeAll(contents.keys)
        macros.mergeAll(contents.macros)
        knownHosts.mergeAll(contents.knownHosts)
        return RestoreSummary(contents.servers.size, contents.keys.size, contents.macros.size, contents.knownHosts.size)
    }

    private suspend fun <T : Identifiable> SecureListStore<T>.mergeAll(incoming: List<T>) {
        if (incoming.isEmpty()) return
        val incomingIds = incoming.map { it.id }.toSet()
        update { current -> current.filterNot { it.id in incomingIds } + incoming }
    }
}
