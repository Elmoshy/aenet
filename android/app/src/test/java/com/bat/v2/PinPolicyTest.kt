package com.bat.v2

import com.bat.v2.core.PinPolicy
import com.bat.v2.core.Server
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which servers the background pinner takes on after a subscription update.
 *
 * A pin is only useful on a server that presents a certificate, and only needed once: reading it again
 * on every refresh would be one handshake per server for nothing.
 */
class PinPolicyTest {

    private val hex = "b0a45b107208f91f9a2f1c950e64b8a7f762276f65b46c54c73c8867cb75ab3b"

    private fun tls(pin: String = "", address: String = "1.2.3.4", security: String = "tls") = Server(
        name = "n", protocol = "vless", address = address, port = 443, secret = "u",
        security = security, sni = "a.example", pin = pin
    )

    @Test
    fun aFreshTlsServerIsTakenOn() {
        assertTrue(PinPolicy.needsPin(tls()))
    }

    @Test
    fun aPinnedServerIsLeftAlone() {
        assertFalse(PinPolicy.needsPin(tls(pin = hex)))
    }

    @Test
    fun anOldChainPinCountsAsNoPin() {
        // a base64 chain hash from an older build: the core cannot use it, so it is read again
        assertTrue(PinPolicy.needsPin(tls(pin = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=")))
    }

    @Test
    fun realityAndPlainServersAreNotRead() {
        assertFalse(PinPolicy.needsPin(tls(security = "reality")))
        assertFalse(PinPolicy.needsPin(tls(security = "none")))
    }

    @Test
    fun aServerWithoutAnAddressIsSkipped() {
        assertFalse(PinPolicy.needsPin(tls(address = "")))
    }

    @Test
    fun pendingKeepsTheListOrder() {
        val list = listOf(tls(address = "1.1.1.1"), tls(pin = hex), tls(address = "2.2.2.2"),
            tls(security = "reality"))
        assertEquals(listOf("1.1.1.1", "2.2.2.2"), PinPolicy.pending(list).map { it.address })
    }
}
