package com.bat.v2.core

/**
 * One rule for every path that talks to the core (connect, test, ping): a certificate is pinned only
 * when the server has no usable pin yet.
 *
 * A pin from an older build is a hex hash of the leaf certificate. The core only understands the
 * base64 hash of the chain, so such a value is no pin at all: [OutboundBuilder.normalizePin] drops it
 * and this policy then asks for a fresh pin instead of treating the stale value as "already pinned"
 * and letting the connection fail on the certificate check.
 */
object CertPolicy {

    /** the stored pin is one the core can actually use */
    fun hasUsablePin(s: Server): Boolean = OutboundBuilder.normalizePin(s.pin).isNotEmpty()

    /** true when this server has to be pinned before it is used */
    fun shouldPin(s: Server, autoPinEnabled: Boolean): Boolean =
        (s.autoPin || autoPinEnabled) && s.security.equals("tls", true) && !hasUsablePin(s)
}
