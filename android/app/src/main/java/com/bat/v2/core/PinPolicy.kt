package com.bat.v2.core

/**
 * Which servers the background pinner should look at.
 *
 * A server list that refreshed itself brings in servers nobody has opened yet: without a pin they show
 * up as "unverified" and the first connect has to take the certificate. Reading the certificate once,
 * in the background, right after the list lands makes every one of them ready, and keeps the exact
 * certificate the server presented instead of trusting whatever it presents later.
 *
 * Kept free of Android types so it can be tested on the JVM.
 */
object PinPolicy {

    /** TLS only: REALITY has no certificate check of its own, and a server without TLS has no certificate */
    fun isTls(s: Server): Boolean = s.security.equals("tls", true)

    /** true when this server still has to be read: TLS, an address to dial, and no pin the core can use */
    fun needsPin(s: Server): Boolean =
        isTls(s) && s.address.isNotBlank() && !CertPolicy.hasUsablePin(s)

    /** the servers of [list] that still need a pin, in list order */
    fun pending(list: List<Server>): List<Server> = list.filter { needsPin(it) }
}
