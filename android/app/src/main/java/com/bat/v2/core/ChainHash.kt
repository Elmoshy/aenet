package com.bat.v2.core

import java.security.MessageDigest

/**
 * The chain hash Xray compares a pinned certificate against (GenerateCertChainHash in
 * transport/internet/tls/pin.go). It is not a hash of the certificates concatenated: the first hash is
 * sha256 of the leaf, and every further certificate is folded in with sha256(previous || sha256(cert)).
 * A pin computed any other way never matches, and the core then refuses every pinned server.
 */
object ChainHash {

    fun of(chain: List<ByteArray>): ByteArray {
        require(chain.isNotEmpty()) { "empty certificate chain" }
        var hash = sha256(chain[0])
        for (i in 1 until chain.size) {
            hash = sha256(hash + sha256(chain[i]))
        }
        return hash
    }

    private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
}
