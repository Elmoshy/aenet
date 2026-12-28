package com.bat.v2

import com.bat.v2.core.CertPolicy
import com.bat.v2.core.OutboundBuilder
import com.bat.v2.core.Server
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule that decides whether a server is pinned before it is used. A pin written by an older build
 * (hex leaf hash) is unusable, so it must not stop the app from pinning the certificate again: that is
 * the difference between a ping that recovers and one that fails forever on x509.
 */
class CertPolicyTest {

    private val hexPin = "b0a45b107208f91f9a2f1c950e64b8a7f762276f65b46c54c73c8867cb75ab3b"
    private val chainPin = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="

    private fun server(pin: String = "", insecure: Boolean = false, security: String = "tls", autoPin: Boolean = false) =
        Server(protocol = "trojan", address = "1.2.3.4", port = 443, secret = "p",
            security = security, sni = "www.speedtest.com", pin = pin, insecure = insecure, autoPin = autoPin)

    @Test
    fun anOldChainPinIsNotAUsablePin() {
        assertFalse(CertPolicy.hasUsablePin(server(pin = chainPin)))
        assertTrue(OutboundBuilder.normalizePin(chainPin).isEmpty())
    }

    @Test
    fun aCertificateHashIsUsable() {
        assertTrue(CertPolicy.hasUsablePin(server(pin = hexPin)))
    }

    @Test
    fun aStaleHexPinDoesNotBlockThePrePin() {
        // the case that used to fail: stored hex pin, server imported before allowInsecure existed
        assertTrue(CertPolicy.shouldPin(server(pin = chainPin, insecure = false), autoPinEnabled = true))
    }

    @Test
    fun aServerWithoutAPinIsPinned() {
        assertTrue(CertPolicy.shouldPin(server(), autoPinEnabled = true))
        assertTrue(CertPolicy.shouldPin(server(autoPin = true), autoPinEnabled = false))
    }

    @Test
    fun aServerWithAUsablePinIsNotPinnedAgain() {
        assertFalse(CertPolicy.shouldPin(server(pin = hexPin), autoPinEnabled = true))
    }

    @Test
    fun autoPinOffMeansNoPinning() {
        assertFalse(CertPolicy.shouldPin(server(), autoPinEnabled = false))
    }

    @Test
    fun onlyTlsIsPinned() {
        assertFalse(CertPolicy.shouldPin(server(security = "none"), autoPinEnabled = true))
        assertFalse(CertPolicy.shouldPin(server(security = "reality"), autoPinEnabled = true))
    }
}
