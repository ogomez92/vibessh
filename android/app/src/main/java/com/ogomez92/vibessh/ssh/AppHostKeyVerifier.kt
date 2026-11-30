package com.ogomez92.vibessh.ssh

import com.ogomez92.vibessh.data.model.KnownHost
import com.ogomez92.vibessh.data.store.SecureListStore
import kotlinx.coroutines.runBlocking
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import java.security.PublicKey

/**
 * Trust-on-first-use host verification: unknown keys and changed keys must be confirmed by the user.
 * SSHJ calls this from its connecting thread, so blocking while the user decides is fine.
 */
class AppHostKeyVerifier(
    private val knownHosts: SecureListStore<KnownHost>,
    private val prompter: UserPrompter,
) : HostKeyVerifier {

    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean = runBlocking {
        val presented = PublicKeyInfo.of(key)
        val known = knownHosts.find(KnownHost.idFor(hostname, port))
        if (known?.encodedKey == presented.encoded) return@runBlocking true

        val accepted = prompter.confirmHostKey(
            Prompt.HostKey(
                host = hostname,
                port = port,
                keyType = presented.type,
                fingerprint = presented.fingerprint,
                previousFingerprint = known?.fingerprint,
            ),
        )
        if (accepted) {
            knownHosts.upsert(KnownHost(hostname, port, presented.type, presented.fingerprint, presented.encoded))
        }
        accepted
    }

    /** Asks the server for the key type we already trust, so a known host is not re-prompted. */
    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = runBlocking {
        listOfNotNull(knownHosts.find(KnownHost.idFor(hostname, port))?.keyType)
    }
}
