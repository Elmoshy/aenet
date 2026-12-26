package com.bat.v2

import com.bat.v2.core.ChainHash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Xray's GenerateCertChainHash is a rolling hash: sha256(leaf), then sha256(previous || sha256(next))
 * for every further certificate. A pin built any other way (for example sha256 over the certificates
 * concatenated) never matches and the core refuses every pinned server, which is what a global
 * "unverified" setting used to trigger.
 */
class ChainHashTest {

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private val cert1 = ByteArray(8) { (it + 1).toByte() }
    private val cert2 = ByteArray(8) { (it + 9).toByte() }

    @Test
    fun aSingleCertificateHashesToItsOwnSha256() {
        assertEquals("66840dda154e8a113c31dd0ad32f7f3a366a80e8136979d8f5a101d3d29d6f72", hex(ChainHash.of(listOf(cert1))))
    }

    @Test
    fun aSecondCertificateIsFoldedIntoThePreviousHash() {
        assertEquals("8a962a68f43cd1d56318442c7a5e40f6d3cee3a4f4174e91226fd4d5c2d836da", hex(ChainHash.of(listOf(cert1, cert2))))
    }

    @Test
    fun theOrderOfTheChainMatters() {
        assertNotEquals(hex(ChainHash.of(listOf(cert1, cert2))), hex(ChainHash.of(listOf(cert2, cert1))))
    }

    @Test(expected = IllegalArgumentException::class)
    fun anEmptyChainIsRefused() {
        ChainHash.of(emptyList())
    }
}
