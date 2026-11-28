package com.bat.v2.core

/** Server -> share link. The reverse of LinkParser, so a shared link imports back into the same server. Plain Kotlin, no Android classes. */
object LinkBuilder {

    fun build(s: Server): String = when (s.protocol) {
        "vless", "trojan" -> uriStyle(s)
        "vmess" -> vmess(s)
        "ss" -> ss(s)
        else -> throw IllegalArgumentException("unsupported protocol '${s.protocol}'")
    }

    private fun uriStyle(s: Server): String {
        val q = ArrayList<String>()
        fun add(k: String, v: String) { if (v.isNotBlank()) q.add(k + "=" + enc(v)) }
        add("type", s.network)
        add("security", s.security)
        if (s.protocol == "vless") add("encryption", s.encryption.ifBlank { "none" })
        add("flow", s.flow)
        if (s.headerType != "none") add("headerType", s.headerType)
        add("host", s.host)
        add(if (s.network == "grpc") "serviceName" else "path", s.path)
        add("mode", s.mode)
        if (s.security == "tls" || s.security == "reality") { add("sni", s.sni); add("fp", s.fp) }
        if (s.security == "tls") { add("alpn", s.alpn); add("pcs", s.pin); add("vcn", s.vcn) }
        if (s.security == "reality") { add("pbk", s.pbk); add("sid", s.sid); add("spx", s.spx) }
        if (s.fragment) add("fragment", "1")
        return "${s.protocol}://${enc(s.secret)}@${hostPort(s)}?${q.joinToString("&")}#${enc(s.name)}"
    }

    private fun vmess(s: Server): String {
        val m = linkedMapOf<String, Any?>(
            "v" to "2", "ps" to s.name, "add" to s.address, "port" to s.port.toString(), "id" to s.secret,
            "aid" to s.alterId.toString(), "scy" to s.method.ifBlank { "auto" }, "net" to s.network,
            "type" to s.headerType.ifBlank { "none" }, "host" to s.host, "path" to s.path,
            "tls" to (if (s.security == "tls") "tls" else ""), "sni" to s.sni, "alpn" to s.alpn, "fp" to s.fp
        )
        return "vmess://" + b64(Json.write(m).toByteArray(Charsets.UTF_8), urlSafe = false, pad = true)
    }

    private fun ss(s: Server): String {
        val cred = b64("${s.method}:${s.secret}".toByteArray(Charsets.UTF_8), urlSafe = true, pad = false)
        return "ss://$cred@${hostPort(s)}#${enc(s.name)}"
    }

    private fun hostPort(s: Server): String =
        (if (s.address.contains(':')) "[${s.address}]" else s.address) + ":" + s.port

    private fun enc(v: String): String = java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    private fun b64(b: ByteArray, urlSafe: Boolean, pad: Boolean): String {
        val tbl = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789" + (if (urlSafe) "-_" else "+/")
        val sb = StringBuilder()
        var i = 0
        while (i < b.size) {
            val b0 = b[i].toInt() and 0xFF
            val b1 = if (i + 1 < b.size) b[i + 1].toInt() and 0xFF else -1
            val b2 = if (i + 2 < b.size) b[i + 2].toInt() and 0xFF else -1
            sb.append(tbl[b0 shr 2])
            sb.append(tbl[((b0 and 3) shl 4) or (if (b1 >= 0) b1 shr 4 else 0)])
            if (b1 >= 0) sb.append(tbl[((b1 and 15) shl 2) or (if (b2 >= 0) b2 shr 6 else 0)]) else if (pad) sb.append('=')
            if (b2 >= 0) sb.append(tbl[b2 and 63]) else if (pad) sb.append('=')
            i += 3
        }
        return sb.toString()
    }
}
