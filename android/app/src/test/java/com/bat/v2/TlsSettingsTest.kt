package com.bat.v2

import com.bat.v2.core.LinkParser
import com.bat.v2.core.OutboundBuilder
import com.bat.v2.core.Server
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The TLS block the app hands to Xray 1.8.23. The core only knows these keys: allowInsecure,
 * serverName, fingerprint, alpn, pinnedPeerCertificateChainSha256 (base64 of the chain hash),
 * pinnedPeerCertificatePublicKeySha256. Anything else is dropped by the core without a word, so
 * every case here checks the exact key names and their values.
 */
class TlsSettingsTest {

    private val chain = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="  // sha256 of a chain, 32 bytes as base64

    private fun tls(s: Server): Map<*, *> {
        val stream = OutboundBuilder.build(s)["streamSettings"] as Map<*, *>
        return stream["tlsSettings"] as Map<*, *>
    }

    private fun tlsServer(
        insecure: Boolean = false, pin: String = "", vcn: String = ""
    ) = Server(
        name = "n", protocol = "trojan", address = "1.2.3.4", port = 443, secret = "p",
        security = "tls", sni = "www.speedtest.com", insecure = insecure, pin = pin, vcn = vcn
    )

    // ---------------------------------------------------------------- the link

    @Test
    fun allowInsecureInTheLinkReachesTheServer() {
        assertTrue(LinkParser.parseOne("trojan://p@h.com:443?security=tls&allowInsecure=1#x").insecure)
        assertTrue(LinkParser.parseOne("vless://u@h.com:443?security=tls&allowInsecure=true#x").insecure)
        assertTrue(LinkParser.parseOne("vless://u@h.com:443?security=tls&insecure=1#x").insecure)
        assertFalse(LinkParser.parseOne("vless://u@h.com:443?security=tls&allowInsecure=0#x").insecure)
        assertFalse(LinkParser.parseOne("vless://u@h.com:443?security=tls&sni=a.com#x").insecure)
        assertFalse(LinkParser.parseOne("trojan://p@h.com:443#x").insecure)
    }

    @Test
    fun aVmessJsonCanAskForInsecureToo() {
        // {"v":"2","ps":"n","add":"h.com","port":"443","id":"u","tls":"tls","allowInsecure":true}
        val body = "eyJ2IjoiMiIsInBzIjoibiIsImFkZCI6ImguY29tIiwicG9ydCI6IjQ0MyIsImlkIjoidSIsInRscyI6InRscyIsImFsbG93SW5zZWN1cmUiOnRydWV9"
        val s = LinkParser.parseOne("vmess://" + body + "#x")
        assertEquals("tls", s.security)
        assertTrue(s.insecure)
    }

    // ---------------------------------------------------------------- the config

    @Test
    fun anInsecureServerSkipsTheCertificateCheck() {
        val t = tls(tlsServer(insecure = true))
        assertEquals(true, t["allowInsecure"])
        assertNull(t["pinnedPeerCertSha256"])
        assertNull(t["pinnedPeerCertificateChainSha256"])
        assertEquals("www.speedtest.com", t["serverName"])
    }

    @Test
    fun aPlainTlsServerKeepsTheCheckOn() {
        val t = tls(tlsServer())
        assertNull(t["allowInsecure"])
        assertNull(t["pinnedPeerCertificateChainSha256"])
    }

    @Test
    fun aPinnedServerSendsTheChainHashAndSkipsTheCheck() {
        val t = tls(tlsServer(pin = chain))
        assertEquals(listOf(chain), t["pinnedPeerCertificateChainSha256"])
        assertEquals(true, t["allowInsecure"])
    }

    @Test
    fun anOldHexPinIsDroppedInsteadOfBreakingTheConnection() {
        val hex = "b0a45b107208f91f9a2f1c950e64b8a7f762276f65b46c54c73c8867cb75ab3b"
        val t = tls(tlsServer(pin = hex))
        assertNull(t["pinnedPeerCertificateChainSha256"])
        assertNull(t["allowInsecure"])
    }

    @Test
    fun theCoreHasNoVerifyPeerCertByNameSoNothingIsWritten() {
        val t = tls(tlsServer(vcn = "example.com"))
        assertNull(t["verifyPeerCertByName"])
        assertNull(t["pinnedPeerCertSha256"])
    }

    @Test
    fun aRealityServerIsUntouched() {
        val s = Server(protocol = "vless", address = "1.2.3.4", port = 443, secret = "u",
            security = "reality", sni = "a.com", pbk = "k", sid = "s")
        val stream = OutboundBuilder.build(s)["streamSettings"] as Map<*, *>
        assertNull(stream["tlsSettings"])
        assertEquals("reality", stream["security"])
    }

    @Test
    fun aServerSavedBeforeTheFieldExistedStillLoads() {
        val old = mapOf("name" to "n", "address" to "h", "port" to 443, "security" to "tls")
        assertFalse(Server.fromMap(old).insecure)
    }
}
