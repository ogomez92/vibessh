package com.ogomez92.vibessh.ssh

import net.schmizz.sshj.common.SecurityUtils
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

object SecurityProviders {
    /**
     * Android ships a stripped-down "BC" provider that lacks the algorithms SSH needs
     * (Ed25519, X25519, ChaCha20-Poly1305...). Replace it with the full BouncyCastle and tell SSHJ to
     * use it by name. It is appended rather than inserted first, so platform crypto (Keystore, TLS)
     * keeps using its own providers.
     */
    fun install() {
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        Security.addProvider(BouncyCastleProvider())
        SecurityUtils.setRegisterBouncyCastle(true)
        SecurityUtils.setSecurityProvider(BouncyCastleProvider.PROVIDER_NAME)
    }
}
