package com.bat.v2.core

/** Server -> Xray outbound (as plain maps, serialised by Json). */
object OutboundBuilder {

    fun build(s: Server, ip: String? = null, legacy: Boolean = false): Map<String, Any?> {
        val addr = ip ?: s.address
        val settings: Map<String, Any?> = if (legacy) legacySettings(s, addr) else flatSettings(s, addr)
        return linkedMapOf(
            "tag" to "proxy",
            "protocol" to if (s.protocol == "ss") "shadowsocks" else s.protocol,
            "settings" to settings,
            "streamSettings" to stream(s, ip != null, legacy)
        )
    }

    /** the 1.x shape: the server sits inside "vnext" (VLESS, VMess) or "servers" (Trojan, Shadowsocks) */
    private fun legacySettings(s: Server, addr: String): Map<String, Any?> = when (s.protocol) {
        "vless" -> linkedMapOf<String, Any?>("vnext" to listOf(linkedMapOf<String, Any?>(
            "address" to addr, "port" to s.port,
            "users" to listOf(linkedMapOf<String, Any?>(
                "id" to s.secret, "encryption" to s.encryption.ifBlank { "none" }, "level" to 8
            ).also { if (s.flow.isNotBlank()) it["flow"] = s.flow })
        )))
        "vmess" -> linkedMapOf<String, Any?>("vnext" to listOf(linkedMapOf<String, Any?>(
            "address" to addr, "port" to s.port,
            "users" to listOf(linkedMapOf<String, Any?>(
                "id" to s.secret, "alterId" to 0,
                "security" to s.method.ifBlank { "auto" }, "level" to 8))
        )))
        "trojan" -> linkedMapOf<String, Any?>("servers" to listOf(linkedMapOf<String, Any?>(
            "address" to addr, "port" to s.port, "password" to s.secret, "level" to 8)))
        "ss" -> linkedMapOf<String, Any?>("servers" to listOf(linkedMapOf<String, Any?>(
            "address" to addr, "port" to s.port, "method" to s.method,
            "password" to s.secret, "level" to 8)))
        else -> throw IllegalArgumentException("unsupported protocol '${s.protocol}'")
    }

    /** the 26.x shape: the server sits flat in "settings" */
    private fun flatSettings(s: Server, addr: String): Map<String, Any?> = when (s.protocol) {
            "vless" -> linkedMapOf<String, Any?>(
                "address" to addr, "port" to s.port, "id" to s.secret,
                "encryption" to s.encryption.ifBlank { "none" }, "level" to 8
            ).also { if (s.flow.isNotBlank()) it["flow"] = s.flow }
            "vmess" -> mapOf("address" to addr, "port" to s.port, "id" to s.secret,
                "security" to s.method.ifBlank { "auto" }, "level" to 8)
            "trojan" -> mapOf("address" to addr, "port" to s.port, "password" to s.secret, "level" to 8)
            "ss" -> mapOf("address" to addr, "port" to s.port, "method" to s.method,
                "password" to s.secret, "level" to 8)
            else -> throw IllegalArgumentException("unsupported protocol '${s.protocol}'")
    }

    /** freedom outbound that chops the TLS hello; the proxy outbound dials through it (sockopt.dialerProxy) */
    fun fragmentOutbound(): Map<String, Any?> = linkedMapOf(
        "tag" to "fragment",
        "protocol" to "freedom",
        "settings" to mapOf("fragment" to mapOf("packets" to "tlshello", "length" to "100-200", "interval" to "10-20")),
        "streamSettings" to mapOf("sockopt" to mapOf("tcpNoDelay" to true))
    )

    /**
     * Xray wants sha256 of the certificate chain as base64 (one 32-byte hash, 44 characters with the
     * trailing '='). Anything else is dropped: an older build stored a hex hash of the leaf certificate,
     * which this core would reject, so those pins are simply ignored and taken again on the next test.
     */
    fun normalizePin(p: String): String =
        p.split(',', ' ', '\n', '\t')
            .map { it.trim() }
            .map { it.replace(":", "").lowercase() }
            .filter { CERT_HASH.matches(it) }
            .joinToString(",")

    private val CERT_HASH = Regex("^[0-9a-f]{64}$")

    /**
     * The name this server presents in TLS, from the server itself only: the link's sni, else the
     * ws/host the link carries, else its own hostname when we dialed an IP. Never a value from
     * another server and never a shared default: a wrong SNI is a rejected certificate.
     */
    fun effectiveSni(s: Server, dialedByIp: Boolean): String =
        s.sni.ifBlank { s.host.ifBlank { if (dialedByIp) s.address else "" } }.trim()

    private fun stream(s: Server, dialedByIp: Boolean, legacy: Boolean = false): Map<String, Any?> {
        // when we dial an IP the name must still be sent as SNI / Host
        val fallbackName = if (dialedByIp) s.address else ""
        val sni = effectiveSni(s, dialedByIp)
        val net = s.network.lowercase().let { if (it == "raw") "tcp" else it }
        val m = linkedMapOf<String, Any?>("network" to net)
        when (net) {
            "ws" -> m["wsSettings"] = linkedMapOf<String, Any?>("path" to s.path.ifBlank { "/" }).also {
                (s.host.ifBlank { fallbackName }).let { h -> if (h.isNotBlank()) it["headers"] = mapOf("Host" to h) }
            }
            "grpc" -> m["grpcSettings"] = mapOf("serviceName" to s.path, "multiMode" to (s.mode == "multi")).let { settings ->
                (s.host.ifBlank { fallbackName }).takeIf { it.isNotBlank() }?.let { settings + ("authority" to it) } ?: settings
            }
            "httpupgrade" -> m["httpupgradeSettings"] = linkedMapOf<String, Any?>("path" to s.path.ifBlank { "/" }).also {
                (s.host.ifBlank { fallbackName }).let { h -> if (h.isNotBlank()) it["host"] = h }
            }
            "xhttp" -> m["xhttpSettings"] = linkedMapOf<String, Any?>("path" to s.path.ifBlank { "/" }).also {
                (s.host.ifBlank { fallbackName }).let { h -> if (h.isNotBlank()) it["host"] = h }
                if (s.mode.isNotBlank()) it["mode"] = s.mode
            }
            else -> if (s.headerType == "http") m["tcpSettings"] = mapOf("header" to mapOf(
                "type" to "http",
                "request" to mapOf(
                    "path" to listOf(s.path.ifBlank { "/" }),
                    "headers" to mapOf("Host" to s.host.split(',').map { it.trim() }.filter { it.isNotEmpty() })
                )
            ))
        }
        if (s.fragment) m["sockopt"] = mapOf("dialerProxy" to "fragment")
        when (s.security.lowercase()) {
            "tls" -> {
                m["security"] = "tls"
                val t = linkedMapOf<String, Any?>()
                if (sni.isNotBlank()) t["serverName"] = sni
                if (s.fp.isNotBlank()) t["fingerprint"] = s.fp
                if (s.alpn.isNotBlank()) t["alpn"] = s.alpn.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                // 26.x removed allowInsecure: a certificate that fails the normal check is accepted
                // only when its sha256 is pinned. 1.x has no such field and still wants allowInsecure.
                if (legacy) {
                    if (s.insecure || s.pin.isNotBlank()) t["allowInsecure"] = true
                } else {
                    val pin = normalizePin(s.pin)
                    if (pin.isNotEmpty()) t["pinnedPeerCertSha256"] = pin
                }
                if (s.vcn.isNotBlank()) t["verifyPeerCertByName"] = s.vcn
                m["tlsSettings"] = t
            }
            "reality" -> {
                m["security"] = "reality"
                m["realitySettings"] = linkedMapOf(
                    "serverName" to (sni.ifBlank { s.sni }), "fingerprint" to s.fp.ifBlank { "chrome" },
                    "publicKey" to s.pbk, "shortId" to s.sid, "spiderX" to s.spx.ifBlank { "/" }
                )
            }
            else -> m["security"] = "none"
        }
        return m
    }
}

/**
 * The two Xray generations this app can carry.
 *
 * 1.x (the libv2ray.aar the engine module ships) reads the outbound server from the nested form
 * ("settings.vnext" for VLESS and VMess, "settings.servers" for Trojan and Shadowsocks) and knows
 * "allowInsecure". 26.x moved the server flat into "settings" and replaced allowInsecure with a
 * certificate pin, and it rejects the nested form outright.
 *
 * The core is chosen by android/xray.version at build time, so the app asks the core itself which
 * one it is instead of keeping a second copy of that decision.
 */
object CoreCompat {

    /**
     * A transport this core cannot carry, as a sentence the user can act on, or null when the server
     * is fine. Xray 1.x has no xhttp; 26.x dropped nothing we send. The list is short on purpose: a
     * wrong "unsupported" hides a server that would have worked.
     */
    fun unsupported(s: Server, legacy: Boolean): String? {
        if (!legacy) return null
        return when (s.network.lowercase()) {
            "xhttp" -> "xhttp needs the newer core: this build carries Xray 1.8.23, which has no xhttp transport"
            else -> null
        }
    }

    /** true for the 1.x series: nested outbound settings, allowInsecure instead of a pin */
    fun isLegacy(version: String): Boolean {
        val major = Regex("""(\d+)\.(\d+)""").find(version.trim()) ?: return false
        return (major.groupValues[1].toIntOrNull() ?: 26) < 20
    }
}
