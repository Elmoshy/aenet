package com.bat.v2.core

/** Builds the full Xray JSON: keep the library's own template (inbounds/dns/routing), swap in our outbound. */
object ConfigFactory {

    private const val FALLBACK_TEMPLATE = """{
 "log":{"loglevel":"warning"},
 "dns":{"hosts":{"domain:googleapis.cn":"googleapis.com"},"servers":["1.1.1.1"]},
 "inbounds":[
  {"listen":"127.0.0.1","port":10808,"protocol":"socks","settings":{"auth":"noauth","udp":true,"userLevel":8},"sniffing":{"destOverride":[],"enabled":false},"tag":"socks"},
  {"listen":"127.0.0.1","port":10809,"protocol":"http","settings":{"userLevel":8},"tag":"http"}
 ],
 "outbounds":[
  {"protocol":"freedom","settings":{},"tag":"direct"},
  {"protocol":"blackhole","settings":{"response":{"type":"http"}},"tag":"block"}
 ],
 "routing":{"domainStrategy":"IPIfNonMatch","rules":[{"ip":["1.1.1.1"],"outboundTag":"proxy","port":"53","type":"field"}]}
}"""

    /** @param template full JSON the library would use; null/invalid -> built-in fallback */
    @Suppress("UNCHECKED_CAST")
    fun full(
        s: Server, template: String?, ip: String? = null,
        logPath: String? = null, logLevel: String = "warning", dnsServers: List<String> = emptyList(),
        blockQuic: Boolean = false, legacy: Boolean = false, blockUdpExceptDns: Boolean = false
    ): String {
        val root = (try { Json.parse(template ?: "") as? Map<String, Any?> } catch (e: Exception) { null }
            ?: Json.parse(FALLBACK_TEMPLATE) as Map<String, Any?>).toMutableMap()
        val old = (root["outbounds"] as? List<Any?>) ?: emptyList()
        val rest = old.filter {
            val tag = (it as? Map<*, *>)?.get("tag")
            tag != "proxy" && tag != "fragment"
        }
        val head = ArrayList<Any?>()
        head.add(OutboundBuilder.build(s, ip, legacy))
        if (s.fragment) head.add(OutboundBuilder.fragmentOutbound())
        root["outbounds"] = head + rest
        if (logPath != null) {
            // the core writes its own log here so the app can show it
            root["log"] = linkedMapOf("loglevel" to logLevel, "error" to logPath, "access" to "none")
        }
        if (dnsServers.isNotEmpty()) {
            val dns = ((root["dns"] as? Map<String, Any?>) ?: emptyMap()).toMutableMap()
            dns["servers"] = dnsServers
            root["dns"] = dns
            // DNS has to travel through the tunnel too: send these addresses to the proxy outbound
            val routing = (root["routing"] as? Map<String, Any?>)?.toMutableMap()
            val rules = routing?.get("rules") as? List<Any?>
            if (routing != null && rules != null) {
                routing["rules"] = rules.map { r ->
                    val m = r as? Map<String, Any?>
                    if (m != null && m["port"] == "53" && m["outboundTag"] == "proxy" && m["ip"] is List<*>) {
                        val nm = m.toMutableMap()
                        nm["ip"] = dnsServers
                        nm
                    } else r
                }
                root["routing"] = routing
            }
        }
        if (blockUdpExceptDns) {
            // the relay keeps the tunnel's own DNS and nothing else: every other UDP flow (QUIC and
            // whatever else an app opens) goes to the block outbound, so TCP carries the real traffic
            val routing = ((root["routing"] as? Map<String, Any?>) ?: emptyMap()).toMutableMap()
            val rules = (routing["rules"] as? List<Any?>)?.toMutableList() ?: mutableListOf()
            rules.add(0, linkedMapOf<String, Any?>(
                "type" to "field", "network" to "udp", "port" to "53", "outboundTag" to "proxy"))
            rules.add(1, linkedMapOf<String, Any?>(
                "type" to "field", "network" to "udp", "outboundTag" to "block"))
            routing["rules"] = rules
            if (!routing.containsKey("domainStrategy")) routing["domainStrategy"] = "IPIfNonMatch"
            root["routing"] = routing
        }
        if (blockQuic) {
            // QUIC (UDP 443) is the one flow the tunnel's UDP relay handles badly: one association per
            // flow, small buffers, no window tuning. Sending it to the block outbound makes a browser or
            // a video app open a TCP connection instead, which goes through the fast path.
            val routing = ((root["routing"] as? Map<String, Any?>) ?: emptyMap()).toMutableMap()
            val rules = (routing["rules"] as? List<Any?>)?.toMutableList() ?: mutableListOf()
            rules.add(0, linkedMapOf<String, Any?>(
                "type" to "field", "network" to "udp", "port" to "443", "outboundTag" to "block"))
            routing["rules"] = rules
            if (!routing.containsKey("domainStrategy")) routing["domainStrategy"] = "IPIfNonMatch"
            root["routing"] = routing
        }
        return Json.write(root)
    }
}
