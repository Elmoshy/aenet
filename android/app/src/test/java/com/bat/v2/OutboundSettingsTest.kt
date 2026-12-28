package com.bat.v2

import com.bat.v2.core.OutboundBuilder
import com.bat.v2.core.Server
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The outbound the app hands to the engine.
 *
 * Xray 26 removed the nested outbound settings: "settings.vnext" and "settings.servers" are gone and
 * the address, the port and the credentials sit flat inside "settings". The engine module copies the
 * server address out of that flat block, and a config it cannot read there used to stop the whole
 * start (V2rayController.startV2ray returned without starting a service, so the tunnel never came up).
 * These tests keep the flat shape from drifting back.
 */
class OutboundSettingsTest {

    private fun settings(s: Server) = OutboundBuilder.build(s)["settings"] as Map<*, *>

    private fun server(
        protocol: String, secret: String = "s", security: String = "tls", method: String = ""
    ) = Server(
        name = "n", protocol = protocol, address = "1.2.3.4", port = 8443, secret = secret,
        security = security, method = method
    )

    @Test
    fun vlessCarriesTheUserFlat() {
        val s = settings(server("vless", secret = "6f1c0b7e-0000-4000-8000-000000000001"))
        assertEquals("1.2.3.4", s["address"])
        assertEquals(8443, s["port"])
        assertEquals("6f1c0b7e-0000-4000-8000-000000000001", s["id"])
        assertEquals("none", s["encryption"])
        assertFalse("the nested form is a removed feature", s.containsKey("vnext"))
    }

    @Test
    fun vmessKeepsItsSecurity() {
        val s = settings(server("vmess", method = "auto"))
        assertEquals("1.2.3.4", s["address"])
        assertEquals(8443, s["port"])
        assertEquals("auto", s["security"])
        assertFalse(s.containsKey("vnext"))
    }

    @Test
    fun trojanCarriesThePasswordFlat() {
        val s = settings(server("trojan", secret = "pw"))
        assertEquals("1.2.3.4", s["address"])
        assertEquals("pw", s["password"])
        assertFalse("the nested form is a removed feature", s.containsKey("servers"))
    }

    @Test
    fun shadowsocksIsNamedForTheCore() {
        val out = OutboundBuilder.build(server("ss", secret = "pw", security = "none", method = "aes-256-gcm"))
        assertEquals("shadowsocks", out["protocol"])
        val s = out["settings"] as Map<*, *>
        assertEquals("1.2.3.4", s["address"])
        assertEquals("aes-256-gcm", s["method"])
        assertEquals("pw", s["password"])
        assertFalse(s.containsKey("servers"))
    }

    @Test
    fun everyProtocolNamesItsServerWhereTheEngineReadsIt() {
        for (p in listOf("vless", "vmess", "trojan", "ss")) {
            val s = settings(server(p))
            assertTrue("$p has no address", s["address"] == "1.2.3.4")
            assertTrue("$p has no port", s["port"] == 8443)
        }
    }
}
