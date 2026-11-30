package com.ogomez92.vibessh.data.sshimport

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.ogomez92.vibessh.data.model.AuthMethod
import com.ogomez92.vibessh.data.model.KnownHost
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.data.model.SshKey
import com.ogomez92.vibessh.data.store.SecureListStore
import com.ogomez92.vibessh.ssh.KeyImportException
import com.ogomez92.vibessh.ssh.SshKeyFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

data class SshImportResult(val servers: Int, val keys: Int, val reusedKeys: Int, val knownHosts: Int, val problems: List<String>) {
    val summary: String
        get() = buildString {
            append("Imported ${plural(servers, "server")}, ${plural(keys, "key")} and ${plural(knownHosts, "known host")}.")
            if (reusedKeys > 0) append(" ${plural(reusedKeys, "key")} already existed and ${if (reusedKeys == 1) "was" else "were"} reused.")
            if (problems.isNotEmpty()) append(" ${plural(problems.size, "problem")}, listed below.")
        }

    private fun plural(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"
}

/** Reads .ssh folders and saves what the user chose to import. */
class SshImporter(
    private val context: Context,
    private val servers: SecureListStore<ServerProfile>,
    private val keys: SecureListStore<SshKey>,
    private val knownHosts: SecureListStore<KnownHost>,
) {
    suspend fun readZip(uri: Uri): SshBundle = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot read that file.")
        input.use { SshBundle.fromZip(it) }
    }

    suspend fun readFolder(treeUri: Uri): SshBundle = withContext(Dispatchers.IO) {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: throw IOException("Cannot open that folder.")
        val raw = mutableMapOf<String, ByteArray>()
        fun walk(folder: DocumentFile, prefix: String, depth: Int) {
            if (depth > 4) return
            for (child in folder.listFiles()) {
                val name = child.name ?: continue
                if (raw.size >= SshBundle.MAX_FILES) return
                if (child.isDirectory) {
                    walk(child, "$prefix$name/", depth + 1)
                } else if (child.length() <= SshBundle.MAX_FILE_BYTES) {
                    context.contentResolver.openInputStream(child.uri)?.use { raw["$prefix$name"] = it.readBytes() }
                }
            }
        }
        walk(root, "", 0)
        SshBundle.normalize(raw)
    }

    suspend fun plan(bundle: SshBundle): SshImportPlan =
        SshImportPlanner.plan(bundle, servers.snapshot(), knownHosts.snapshot())

    /**
     * Saves every key in the plan, the [selectedAliases] servers (with [userNames] filling in missing
     * users) and all new known hosts. Passphrases are only used to read keys, never stored.
     */
    suspend fun import(
        plan: SshImportPlan,
        selectedAliases: Set<String>,
        userNames: Map<String, String>,
        passphrases: Map<String, String>,
    ): SshImportResult = withContext(Dispatchers.Default) {
        val problems = mutableListOf<String>()
        val existingKeys = keys.snapshot()
        val keyIds = mutableMapOf<String, String>()
        var newKeys = 0
        var reusedKeys = 0

        for (planned in plan.keys) {
            val key = try {
                buildKey(planned, passphrases[planned.path])
            } catch (e: KeyImportException) {
                problems += "Key ${planned.path}: ${e.message}"
                continue
            }
            val existing = existingKeys.firstOrNull { it.fingerprint == key.fingerprint }
            if (existing != null) {
                keyIds[planned.path] = existing.id
                reusedKeys++
            } else {
                keys.upsert(key)
                keyIds[planned.path] = key.id
                newKeys++
            }
        }

        var newServers = 0
        for (planned in plan.servers.filter { it.alias in selectedAliases }) {
            val user = userNames[planned.alias]?.trim()?.takeIf { it.isNotEmpty() } ?: planned.user
            if (user == null) {
                problems += "Server ${planned.alias}: no user name, not imported."
                continue
            }
            val keyId = planned.keyPath?.let(keyIds::get)
            if (planned.keyPath != null && keyId == null) {
                problems += "Server ${planned.alias}: its key could not be imported, so it will use password login."
            }
            servers.upsert(
                ServerProfile(
                    name = planned.alias,
                    host = planned.host,
                    port = planned.port,
                    username = user,
                    authMethod = if (keyId != null) AuthMethod.PublicKey else AuthMethod.Password,
                    keyId = keyId,
                ),
            )
            newServers++
        }

        plan.knownHosts.forEach { knownHosts.upsert(it) }
        SshImportResult(newServers, newKeys, reusedKeys, plan.knownHosts.size, problems)
    }

    private fun buildKey(planned: PlannedKey, passphrase: String?): SshKey = when {
        !planned.encrypted -> SshKeyFactory.import(planned.path, planned.privateKey, null, rememberPassphrase = false)
        !passphrase.isNullOrEmpty() -> SshKeyFactory.import(planned.path, planned.privateKey, passphrase, rememberPassphrase = false)
        planned.publicKey != null -> SshKeyFactory.encryptedWithPublicKey(planned.path, planned.privateKey, planned.publicKey)
        else -> throw KeyImportException("protected by a passphrase and has no .pub file; enter its passphrase to import it.")
    }
}
