package com.ogomez92.vibessh.data.sshimport

import com.ogomez92.vibessh.data.model.DEFAULT_SSH_PORT
import com.ogomez92.vibessh.data.model.KnownHost
import com.ogomez92.vibessh.data.model.ServerProfile
import com.ogomez92.vibessh.ssh.SshKeyFactory
import com.ogomez92.vibessh.ssh.fingerprint
import java.util.Base64

data class PlannedKey(
    /** Path inside the .ssh folder, also used as the key's name. */
    val path: String,
    val privateKey: String,
    val encrypted: Boolean,
    /** Contents of the matching `.pub` file, when present. */
    val publicKey: String?,
) {
    /** Encrypted keys without a .pub file need the passphrase now to work out their public key. */
    val needsPassphrase: Boolean get() = encrypted && publicKey == null
}

data class PlannedServer(
    val alias: String,
    val host: String,
    val port: Int,
    val user: String?,
    /** Path of the key to log in with, or null for password login. */
    val keyPath: String?,
    val notes: List<String>,
    /** Display name of an already saved server with the same address, if any. */
    val duplicateOf: String?,
)

data class SshImportPlan(
    val servers: List<PlannedServer>,
    val keys: List<PlannedKey>,
    val knownHosts: List<KnownHost>,
    val warnings: List<String>,
) {
    val isEmpty: Boolean get() = servers.isEmpty() && keys.isEmpty() && knownHosts.isEmpty()
}

/** Works out what can be imported from a .ssh folder, without changing anything. */
object SshImportPlanner {
    /** Keys ssh tries when a host has no IdentityFile, in its order of preference. */
    private val defaultIdentities = listOf("id_ed25519", "id_ecdsa", "id_ed25519_sk", "id_ecdsa_sk", "id_rsa")

    fun plan(bundle: SshBundle, existingServers: List<ServerProfile>, existingKnownHosts: List<KnownHost>): SshImportPlan {
        val warnings = mutableListOf<String>()
        val keys = findKeys(bundle)
        val keyPaths = keys.map { it.path }.toSet()

        val configText = bundle.text("config")
        val servers = if (configText == null) {
            warnings += "No config file was found, so no servers were created. Keys and known hosts can still be imported."
            emptyList()
        } else {
            val blocks = SshConfigParser.parse(configText) { pattern -> bundle.matching(pattern).mapNotNull(bundle::text) }
            SshConfigParser.aliases(blocks).map { alias ->
                planServer(SshConfigParser.resolve(blocks, alias), bundle, keyPaths, existingServers)
            }
        }

        val (knownHosts, skippedHashed) = parseKnownHosts(bundle, existingKnownHosts)
        if (skippedHashed > 0) {
            warnings += "$skippedHashed known_hosts entries are hashed and cannot be matched to a host name; " +
                "you will be asked to confirm those servers on first connection."
        }
        return SshImportPlan(servers, keys, knownHosts, warnings)
    }

    private fun planServer(
        resolved: ResolvedHost,
        bundle: SshBundle,
        keyPaths: Set<String>,
        existingServers: List<ServerProfile>,
    ): PlannedServer {
        val notes = resolved.unsupported.toMutableList()
        val port = resolved.port ?: DEFAULT_SSH_PORT
        var keyPath: String? = null
        if (resolved.identityFiles.isNotEmpty()) {
            for (identity in resolved.identityFiles) {
                val found = bundle.find(identityFileToRelativePath(identity))?.takeIf { it in keyPaths }
                if (found != null) {
                    keyPath = found
                    break
                }
            }
            if (keyPath == null) {
                notes += "Key ${resolved.identityFiles.joinToString { identityFileToRelativePath(it) }} is not in the import; using password login."
            }
        } else {
            keyPath = defaultIdentities.firstOrNull { it in keyPaths }
            if (keyPath != null) notes += "No IdentityFile set; using the default key $keyPath."
        }
        if (resolved.user == null) notes += "No User set; enter the user name."
        val duplicate = existingServers.firstOrNull {
            it.host.equals(resolved.hostName, ignoreCase = true) && it.port == port &&
                (resolved.user == null || it.username == resolved.user)
        }
        return PlannedServer(resolved.alias, resolved.hostName, port, resolved.user, keyPath, notes, duplicate?.displayName)
    }

    private fun findKeys(bundle: SshBundle): List<PlannedKey> =
        bundle.files.keys.sorted().mapNotNull { path ->
            if (path.endsWith(".pub")) return@mapNotNull null
            val text = bundle.text(path) ?: return@mapNotNull null
            val isKey = "PRIVATE KEY-----" in text || text.startsWith("PuTTY-User-Key-File")
            if (!isKey) return@mapNotNull null
            val publicKey = bundle.text("$path.pub")?.trim()?.takeIf { looksLikePublicKey(it) }
            PlannedKey(path, text, SshKeyFactory.isEncrypted(text), publicKey)
        }

    private fun looksLikePublicKey(line: String): Boolean {
        val parts = line.split(Regex("\\s+"))
        return parts.size >= 2 && runCatching { Base64.getDecoder().decode(parts[1]) }.isSuccess
    }

    /** Returns usable entries and the number of hashed entries that had to be skipped. */
    private fun parseKnownHosts(bundle: SshBundle, existing: List<KnownHost>): Pair<List<KnownHost>, Int> {
        val existingIds = existing.map { it.id }.toSet()
        val result = linkedMapOf<String, KnownHost>()
        var hashed = 0
        for (file in listOf("known_hosts", "known_hosts2")) {
            val text = bundle.text(file) ?: continue
            for (rawLine in text.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("@")) continue
                val parts = line.split(Regex("\\s+"))
                if (parts.size < 3) continue
                if (parts[0].startsWith("|")) {
                    hashed++
                    continue
                }
                val blob = runCatching { Base64.getDecoder().decode(parts[2]) }.getOrNull() ?: continue
                for (hostToken in parts[0].split(',')) {
                    if (hostToken.any { it == '*' || it == '?' || it == '!' }) continue
                    val (host, port) = parseHostToken(hostToken) ?: continue
                    val entry = KnownHost(host, port, parts[1], fingerprint(blob), parts[2])
                    if (entry.id !in existingIds) result.putIfAbsent(entry.id, entry)
                }
            }
        }
        return result.values.toList() to hashed
    }

    /** Parses `host` or `[host]:port`. */
    private fun parseHostToken(token: String): Pair<String, Int>? {
        if (token.startsWith("[")) {
            val close = token.indexOf("]:")
            if (close < 0) return null
            return token.substring(1, close) to (token.substring(close + 2).toIntOrNull() ?: return null)
        }
        return token to DEFAULT_SSH_PORT
    }
}
