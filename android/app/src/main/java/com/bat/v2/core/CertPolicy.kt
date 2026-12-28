package com.bat.v2.core

/**
 * One rule for every path that talks to the core (connect, test, ping): a certificate is pinned only
 * when the server has no usable pin yet.
 *
 * A pin from an older build is the base64 chain hash, which the current core does not know:
 * [OutboundBuilder.normalizePin] drops it and this policy asks for a fresh one.
 */
object CertPolicy {

    /** the stored pin is one the core can actually use */
    fun hasUsablePin(s: Server): Boolean = OutboundBuilder.normalizePin(s.pin).isNotEmpty()

    /** true when this server has to be pinned before it is used */
    fun shouldPin(s: Server, autoPinEnabled: Boolean): Boolean =
        (s.autoPin || autoPinEnabled) && s.security.equals("tls", true) && !hasUsablePin(s)
}
