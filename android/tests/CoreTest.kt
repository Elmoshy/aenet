import com.bat.v2.core.*

var failures = 0
fun check(name: String, ok: Boolean) { println((if (ok) "PASS " else "FAIL ") + name); if (!ok) failures++ }

@Suppress("UNCHECKED_CAST")
fun main() {
    val t = LinkParser.parseOne("trojan://pass123@server.example.com:2087/?security=tls&fp=chrome&sni=www.speedtest.net&type=tcp&headerType=none#Go")
    check("trojan host", t.address == "server.example.com" && t.port == 2087)
    check("trojan secret/name", t.secret == "pass123" && t.name == "Go")
    check("trojan sni/fp/security", t.sni == "www.speedtest.net" && t.fp == "chrome" && t.security == "tls")
    check("tls link does not auto-pin by default", !t.autoPin)
    check("explicit pin disables auto pin", !LinkParser.parseOne("trojan://p@h.com:443?security=tls&pcs=ab#x").autoPin)
    check("plain link has no auto pin", !LinkParser.parseOne("vless://u@h.com:443?security=none#x").autoPin)

    val pinned = t.copy(pin = "AA:BB:cc:" + "00".repeat(29))
    val newCfg = Json.parse(ConfigFactory.full(pinned, null, false)) as Map<String, Any?>
    val out0 = ((newCfg["outbounds"] as List<Any?>)[0]) as Map<String, Any?>
    val tls = ((out0["streamSettings"] as Map<String, Any?>)["tlsSettings"]) as Map<String, Any?>
    check("new core: serverName kept", tls["serverName"] == "www.speedtest.net")
    check("new core: pin normalised", tls["pinnedPeerCertSha256"] == "aabbcc" + "00".repeat(29))
    check("new core: no allowInsecure", !tls.containsKey("allowInsecure"))
    check("outbound is tagged proxy and first", out0["tag"] == "proxy")
    check("template inbounds kept", (newCfg["inbounds"] as List<*>).size == 2)

    val legacy = Json.parse(ConfigFactory.full(pinned, null, true)) as Map<String, Any?>
    val ltls = ((((legacy["outbounds"] as List<Any?>)[0] as Map<String, Any?>)["streamSettings"] as Map<String, Any?>)["tlsSettings"]) as Map<String, Any?>
    check("legacy core: allowInsecure", ltls["allowInsecure"] == true && !ltls.containsKey("pinnedPeerCertSha256"))

    val noPinLegacy = Json.parse(ConfigFactory.full(t, null, true)) as Map<String, Any?>
    val nptls = ((((noPinLegacy["outbounds"] as List<Any?>)[0] as Map<String, Any?>)["streamSettings"] as Map<String, Any?>)["tlsSettings"]) as Map<String, Any?>
    check("legacy core: no allowInsecure without a stored pin", !nptls.containsKey("allowInsecure"))

    val viaIp = Json.parse(ConfigFactory.full(t.copy(sni = ""), null, false, "57.129.113.16")) as Map<String, Any?>
    val ipOut = (viaIp["outbounds"] as List<Any?>)[0] as Map<String, Any?>
    val ipServer = (((ipOut["settings"] as Map<String, Any?>)["servers"]) as List<Map<String, Any?>>)[0]
    val ipTls = ((ipOut["streamSettings"] as Map<String, Any?>)["tlsSettings"]) as Map<String, Any?>
    check("ip override: dials the ip", ipServer["address"] == "57.129.113.16")
    check("ip override: SNI falls back to the domain", ipTls["serverName"] == "server.example.com")

    val tpl = """{"inbounds":[{"protocol":"socks","port":1}],"outbounds":[{"tag":"proxy","protocol":"vless"},{"tag":"direct","protocol":"freedom"}]}"""
    val merged = Json.parse(ConfigFactory.full(t, tpl, false)) as Map<String, Any?>
    val obs = merged["outbounds"] as List<Map<String, Any?>>
    check("template merge", obs.size == 2 && obs[0]["protocol"] == "trojan" && obs[1]["tag"] == "direct")

    val v = LinkParser.parseOne("vless://11111111-2222-3333-4444-555555555555@1.2.3.4:443?encryption=none&flow=xtls-rprx-vision&security=reality&sni=www.microsoft.com&fp=chrome&pbk=PUB&sid=ab12&type=tcp#My%20Reality")
    check("vless reality", v.protocol == "vless" && v.security == "reality" && v.pbk == "PUB" && v.sid == "ab12" && v.flow == "xtls-rprx-vision" && v.name == "My Reality")
    val vw = LinkParser.parseOne("vless://uuid@host.com:443?security=tls&type=ws&host=h.com&path=%2Fws%3Fed%3D2048&sni=h.com#ws")
    check("vless ws path decoded", vw.path == "/ws?ed=2048" && vw.network == "ws" && vw.host == "h.com")
    val v6 = LinkParser.parseOne("vless://uuid@[2001:db8::1]:8443?security=none#v6")
    check("ipv6 host", v6.address == "2001:db8::1" && v6.port == 8443)

    val vmJson = """{"v":"2","ps":"vm","add":"vm.example.com","port":"443","id":"uuid-1","aid":"0","scy":"auto","net":"ws","type":"none","host":"vm.example.com","path":"/p","tls":"tls","sni":"vm.example.com"}"""
    val b = java.util.Base64.getEncoder().encodeToString(vmJson.toByteArray())
    val vm = LinkParser.parseOne("vmess://$b")
    check("vmess TLS does not auto-pin by default", !vm.autoPin)
    check("vmess", vm.protocol == "vmess" && vm.address == "vm.example.com" && vm.port == 443 && vm.network == "ws" && vm.security == "tls" && vm.name == "vm")

    val cred = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("aes-256-gcm:pw".toByteArray())
    val s1 = LinkParser.parseOne("ss://$cred@5.6.7.8:8388#ss1")
    check("ss sip002", s1.method == "aes-256-gcm" && s1.secret == "pw" && s1.address == "5.6.7.8" && s1.port == 8388)
    val whole = java.util.Base64.getEncoder().encodeToString("aes-128-gcm:pw2@9.9.9.9:1234".toByteArray())
    val s2 = LinkParser.parseOne("ss://$whole#ss2")
    check("ss legacy", s2.method == "aes-128-gcm" && s2.secret == "pw2" && s2.address == "9.9.9.9" && s2.port == 1234)

    val ai = LinkParser.parseOne("trojan://p@h.com:443?security=tls&allowInsecure=1#x")
    check("allowInsecure link does not auto-pin", !ai.autoPin)

    val many = LinkParser.parseAll("trojan://p@a.com:1#a\nhttp://nope\nvless://u@b.com:2#b\nvless://broken")
    check("parseAll counts", many.servers.size == 2 && many.failed.size == 2)

    val srv = pinned.copy(autoPin = true, path = "/a\"b\\c\n")
    val back = Server.fromMap(Json.parse(Json.write(srv.toMap())) as Map<*, *>)
    check("server round trip", back == srv)
    check("json escape round trip", (Json.parse(Json.write(mapOf("k" to "é\u0001\""))) as Map<*, *>)["k"] == "é\u0001\"")

    for (sv in listOf(t, v, vw, vm, s1, s2)) {
        check("builds ${sv.protocol}/${sv.network}", Json.parse(ConfigFactory.full(sv, null, false)) is Map<*, *>)
    }

    // ---- fragment + log file
    val fr = Json.parse(ConfigFactory.full(t.copy(fragment = true), null, false, null, "/data/x.log", "info")) as Map<String, Any?>
    val frOuts = fr["outbounds"] as List<Map<String, Any?>>
    check("fragment: proxy first then fragment outbound", frOuts[0]["tag"] == "proxy" && frOuts[1]["tag"] == "fragment" && frOuts[1]["protocol"] == "freedom")
    check("fragment: proxy dials through it", (((frOuts[0]["streamSettings"] as Map<String, Any?>)["sockopt"]) as Map<String, Any?>)["dialerProxy"] == "fragment")
    check("log file configured", ((fr["log"] as Map<String, Any?>)["error"]) == "/data/x.log" && ((fr["log"] as Map<String, Any?>)["loglevel"]) == "info")
    val nofr = Json.parse(ConfigFactory.full(t, null, false)) as Map<String, Any?>
    check("no fragment by default", (nofr["outbounds"] as List<Map<String, Any?>>).none { it["tag"] == "fragment" })
    check("fragment survives round trip", Server.fromMap(Json.parse(Json.write(t.copy(fragment = true, sub = "s1").toMap())) as Map<*, *>).let { it.fragment && it.sub == "s1" })

    // ---- subscriptions
    val links = "trojan://p@a.com:1#a\nvless://u@b.com:2?security=none#b\n"
    val b64 = java.util.Base64.getEncoder().encodeToString(links.toByteArray())
    check("sub: plain body", Subs.parse(links, "S").size == 2)
    check("sub: base64 body", Subs.parse(b64, "S").size == 2 && Subs.parse(b64, "S").all { it.sub == "S" })
    val first = Subs.parse(links, "S")
    val manual = LinkParser.parseOne("trojan://m@m.com:9#manual")
    val state1 = listOf(manual) + first.mapIndexed { i, x -> if (i == 0) x.copy(pin = "abcd") else x }
    val newBody = "trojan://p@a.com:1#renamed\nvless://u@c.com:3?security=none#c\n"
    val state2 = Subs.merge(state1, "S", Subs.parse(newBody, "S"))
    check("merge: manual servers untouched", state2.first() == manual)
    check("merge: keeps id and pin of unchanged server", state2.any { it.address == "a.com" && it.id == first[0].id && it.pin == "abcd" && it.name == "renamed" })
    check("merge: removed server is gone, new one added", state2.none { it.address == "b.com" } && state2.any { it.address == "c.com" })
    val dup = Subs.merge(emptyList(), "S", Subs.parse("trojan://p@a.com:1#x\ntrojan://p@a.com:1#y\n", "S"))
    check("merge: duplicate servers get different ids", dup.size == 2 && dup[0].id != dup[1].id)
    val subRt = Subscription.fromMap(Json.parse(Json.write(Subscription(name = "n", url = "https://x/y", updated = 5L).toMap())) as Map<*, *>)
    check("subscription round trip", subRt.name == "n" && subRt.url == "https://x/y" && subRt.updated == 5L)

    // ---- subscription auto-update schedule
    val hour = 3600_000L
    val now = 100 * hour
    check("auto: options and default", SubAutoUpdate.OPTIONS_HOURS == listOf(0, 1, 3, 4, 5, 6, 12, 24) && SubAutoUpdate.DEFAULT_HOURS == 6)
    check("auto: unknown interval falls back to default", SubAutoUpdate.normalize(2) == 6 && SubAutoUpdate.normalize(-1) == 6 && SubAutoUpdate.normalize(0) == 0)
    check("auto: off is never due", !SubAutoUpdate.isDue(0L, now, 0) && !SubAutoUpdate.isDue(now - 100 * hour, now, 0))
    check("auto: never updated is due", SubAutoUpdate.isDue(0L, now, 6))
    check("auto: due exactly at the interval", SubAutoUpdate.isDue(now - 6 * hour, now, 6) && !SubAutoUpdate.isDue(now - 6 * hour + 1, now, 6))
    check("auto: each chosen interval is honoured", SubAutoUpdate.OPTIONS_HOURS.filter { it > 0 }.all { h ->
        SubAutoUpdate.isDue(now - h * hour, now, h) && !SubAutoUpdate.isDue(now - h * hour + 60_000L, now, h)
    })
    check("auto: future timestamp is not due", !SubAutoUpdate.isDue(now + hour, now, 1))
    check("auto: next due", SubAutoUpdate.nextDue(now - 2 * hour, now, 6) == now + 4 * hour &&
        SubAutoUpdate.nextDue(now - 7 * hour, now, 6) == null &&
        SubAutoUpdate.nextDue(now - 2 * hour, now, 0) == null &&
        SubAutoUpdate.nextDue(0L, now, 6) == null)
    val dueSubs = listOf(
        Subscription(name = "fresh", url = "https://x/1", updated = now - hour),
        Subscription(name = "stale", url = "https://x/2", updated = now - 7 * hour),
        Subscription(name = "never", url = "https://x/3", updated = 0L))
    check("auto: due picks only stale/never", SubAutoUpdate.due(dueSubs, now, 6).map { it.name } == listOf("stale", "never"))
    check("auto: labels", SubAutoUpdate.label(0) == "Off" && SubAutoUpdate.label(1) == "Every 1 hour" && SubAutoUpdate.label(24) == "Every 24 hours")
    check("auto: summary off / empty / due / waiting",
        SubAutoUpdate.summary(dueSubs, now, 0).startsWith("Off") &&
        SubAutoUpdate.summary(emptyList(), now, 6) == "Every 6 hours · no subscriptions yet" &&
        SubAutoUpdate.summary(dueSubs, now, 6) == "Every 6 hours · last updated 1 h ago · next update due now" &&
        SubAutoUpdate.summary(listOf(dueSubs[0]), now, 6) == "Every 6 hours · last updated 1 h ago · next update in 5 h")
    check("auto: summary never shows the link", !SubAutoUpdate.summary(dueSubs, now, 6).contains("https://"))

    // ---- certificate name matching
    check("host match exact", CertFetcher.matchHost("server.example.com", "SERVER.example.com"))
    check("host match wildcard one label", CertFetcher.matchHost("*.example.com", "a.example.com") && !CertFetcher.matchHost("*.example.com", "a.b.example.com") && !CertFetcher.matchHost("*.example.com", "example.com"))
    check("host mismatch", !CertFetcher.matchHost("server.example.com", "www.speedtest.net"))

    // ---- diagnose against local sockets
    val plain = java.net.ServerSocket(0)
    val th = Thread { try { while (true) { val c = plain.accept(); Thread.sleep(300); c.close() } } catch (e: Exception) {} }
    th.isDaemon = true; th.start()
    val local = t.copy(address = "127.0.0.1", port = plain.localPort, sni = "x.test")
    val d1 = Diagnose.run(local) { true to "186 ms" }
    check("diagnose: dns skipped for ip, tcp ok", d1[0].ok == null && d1[1].ok == true)
    check("diagnose: tls fails on a plain server", d1[2].ok == false && d1[3].ok == true)
    check("diagnose: verdict for tls failure with working tunnel", Diagnose.verdict(d1) == "Everything works.")
    val d2 = Diagnose.run(local) { false to "timeout" }
    check("diagnose: verdict tls", Diagnose.verdict(d2).contains("TLS handshake fails"))
    val closed = java.net.ServerSocket(0).let { val p = it.localPort; it.close(); p }
    val d3 = Diagnose.run(local.copy(port = closed)) { true to "x" }
    check("diagnose: closed port stops at tcp", d3[1].ok == false && d3[2].ok == null && Diagnose.verdict(d3).contains("not reachable"))
    val d4 = Diagnose.run(local.copy(address = "no-such-host.invalid")) { true to "x" }
    check("diagnose: dns failure", d4[0].ok == false && Diagnose.verdict(d4).contains("resolved"))
    check("diagnose: format has all steps", Diagnose.format(d1).let { it.contains("[OK]") && it.contains("[FAIL]") && it.contains("Tunnel") })
    plain.close()


    // ---- certificate verdicts
    val certStep = listOf(Diagnose.Step("DNS", true, "x"), Diagnose.Step("TCP", true, "x"), Diagnose.Step("TLS", true, "x", true), Diagnose.Step("Tunnel", false, "closed pipe"))
    check("verdict: expired or mismatching certificate is named", Diagnose.verdict(certStep).contains("expired or does not match") && Diagnose.verdict(certStep).contains("Settings"))
    val goodCert = listOf(Diagnose.Step("DNS", true, "x"), Diagnose.Step("TCP", true, "x"), Diagnose.Step("TLS", true, "x", false), Diagnose.Step("Tunnel", false, "closed pipe"))
    check("verdict: good certificate points to the proxy settings", Diagnose.verdict(goodCert).contains("proxy test fails"))
    val fresh = CertFetcher.Info("a", "s", "i", "d", "TLSv1.3", "c", trusted = true, nameMatches = true, expired = false)
    check("cert info: fine certificate is not bad", !fresh.bad)
    check("cert info: expired is bad", CertFetcher.Info("a", "s", "i", "d", "p", "c", true, true, true).bad)
    check("cert info: wrong name is bad", CertFetcher.Info("a", "s", "i", "d", "p", "c", true, false, false).bad)
    check("cert info: unknown issuer is bad", CertFetcher.Info("a", "s", "i", "d", "p", "c", false, true, false).bad)

    // ---- share links round trip (LinkBuilder -> LinkParser)
    fun same(a: Server, b: Server) = a.protocol == b.protocol && a.address == b.address && a.port == b.port && a.secret == b.secret &&
        a.network == b.network && a.security == b.security && a.sni == b.sni && a.host == b.host && a.path == b.path &&
        a.flow == b.flow && a.pbk == b.pbk && a.sid == b.sid && a.pin == b.pin && a.fragment == b.fragment && a.name == b.name
    for (sv in listOf(t, v, vw, v6, s1, s2, t.copy(fragment = true, pin = "ab".repeat(32), name = "Go Fast é"))) {
        check("share round trip ${sv.protocol}/${sv.security}/${sv.name}", same(sv, LinkParser.parseOne(LinkBuilder.build(sv))))
    }
    val vmBack = LinkParser.parseOne(LinkBuilder.build(vm))
    check("share round trip vmess", vmBack.address == vm.address && vmBack.port == 443 && vmBack.secret == vm.secret &&
        vmBack.network == "ws" && vmBack.security == "tls" && vmBack.path == vm.path && vmBack.name == vm.name)
    val grpc = LinkParser.parseOne("vless://u@h.com:443?security=tls&type=grpc&serviceName=svc&mode=multi#g")
    check("share round trip grpc service name", LinkParser.parseOne(LinkBuilder.build(grpc)).path == "svc")
    val grpcCfg = Json.parse(ConfigFactory.full(grpc.copy(host = "grpc-authority.example"), null, false)) as Map<String, Any?>
    val grpcOut = (grpcCfg["outbounds"] as List<Any?>)[0] as Map<String, Any?>
    val grpcSettings = (grpcOut["streamSettings"] as Map<String, Any?>)["grpcSettings"] as Map<String, Any?>
    check("grpc authority preserved in config", grpcSettings["authority"] == "grpc-authority.example")

    // ---- DNS override
    val dnsCfg = Json.parse(ConfigFactory.full(t, null, false, null, null, "warning", listOf("8.8.8.8", "9.9.9.9"))) as Map<String, Any?>
    check("dns servers replaced", ((dnsCfg["dns"] as Map<String, Any?>)["servers"] as List<*>) == listOf("8.8.8.8", "9.9.9.9"))
    val dnsRule = (((dnsCfg["routing"] as Map<String, Any?>)["rules"]) as List<Map<String, Any?>>).first { it["port"] == "53" }
    check("dns rule follows the chosen servers", dnsRule["ip"] == listOf("8.8.8.8", "9.9.9.9") && dnsRule["outboundTag"] == "proxy")
    val noDns = Json.parse(ConfigFactory.full(t, null, false)) as Map<String, Any?>
    check("no dns override keeps the template", ((noDns["dns"] as Map<String, Any?>)["servers"] as List<*>) == listOf("1.1.1.1"))

    // ---- failover: speed written in the server name, then candidate order
    check("speed: 41Mbps", Failover.speedMbps("DE 41Mbps") == 41.0)
    check("speed: 41 Mbps", Failover.speedMbps("DE 41 Mbps") == 41.0)
    check("speed: 41Mb/s", Failover.speedMbps("DE 41Mb/s") == 41.0)
    check("speed: arabic unit", Failover.speedMbps("DE 41 ميجا") == 41.0)
    check("speed: decimal", Failover.speedMbps("DE 41.5Mbps") == 41.5)
    check("speed: arabic digits", Failover.speedMbps("DE ٤١ ميجا") == 41.0)
    check("speed: other numbers ignored", Failover.speedMbps("Server 2 · 41Mbps · 100GB") == 41.0)
    check("speed: no unit, no speed", Failover.speedMbps("Server 100") == null && Failover.speedMbps("100GB") == null)
    check("speed: MB alone is not Mbps", Failover.speedMbps("DE 41MB") == null)
    val foCur = Server(id = "cur", name = "Cur 100Mbps")
    val foA = Server(id = "a", name = "DE 41Mbps")
    val foB = Server(id = "b", name = "NL 100 Mbps")
    val foC = Server(id = "c", name = "FR 30Mbps")
    val foD = Server(id = "d", name = "ES 20Mb/s")
    val foE = Server(id = "e", name = "IT 90 ميجا")
    val foF = Server(id = "f", name = "SE plain")
    val foG = Server(id = "g", name = "PL 80Mbps")
    val foH = Server(id = "h", name = "CZ plain")
    val foPings = mapOf("cur" to 10L, "a" to 80L, "b" to 50L, "c" to 20L, "d" to 30L, "g" to -1L, "h" to -2L)
    val foOrder = Failover.candidates(listOf(foCur, foG, foF, foC, foA, foH, foE, foD, foB), "cur", foPings).map { it.id }
    check("failover order: fast+ping, then ping, then unmeasured, then failed",
        foOrder == listOf("b", "a", "c", "d", "e", "f", "h", "g"))

    // ---- programmatic flag badge data (no flag emoji: some fonts render them as letters)
    check("flags: DE and FR drawn", FlagSpecs.isSupported("DE") && FlagSpecs.isSupported("FR"))
    check("flags: wide coverage", FlagSpecs.supportedCodes.size >= 150)
    check("flags: every spec parses", FlagSpecs.validateAll().isEmpty())
    check("flags: no duplicate codes", FlagSpecs.supportedCodes.distinct().size == FlagSpecs.supportedCodes.size)
    check("flags: UK alias and EU", FlagSpecs.isSupported("UK") && FlagSpecs.isSupported("EU"))
    check("flags: unknown code falls back", FlagSpecs.specFor("XX") == null && FlagSpecs.specFor("ZZ") == null &&
        FlagSpecs.specFor(null) == null && FlagSpecs.specFor("") == null)
    check("flags: code is case-insensitive", FlagSpecs.specFor("de") != null)
    check("flags: DE is black/red/gold stripes",
        FlagSpecs.specFor("DE")!!.base.colors == listOf(0xFF000000.toInt(), 0xFFDD0000.toInt(), 0xFFFFCC00.toInt()))
    check("flags: FR is blue/white/red vertical stripes",
        FlagSpecs.specFor("FR")!!.base.let { !it.horizontal && it.colors.size == 3 })
    check("flags: nordic cross present", FlagSpecs.specFor("SE")!!.layers.any { it.kind == FlagSpecs.Kind.NORDIC })
    check("flags: crescent present", FlagSpecs.specFor("TR")!!.layers.any { it.kind == FlagSpecs.Kind.CRESCENT })
    check("flags: code text colour follows the flag",
        FlagSpecs.useLightText(FlagSpecs.specFor("DE")!!) &&      // white on the red stripe
        !FlagSpecs.useLightText(FlagSpecs.specFor("FR")!!) &&     // dark on the white stripe
        FlagSpecs.useLightText(FlagSpecs.specFor("JP")!!) &&      // white on the red disc
        !FlagSpecs.useLightText(FlagSpecs.specFor("FI")!!))       // dark on white/blue
    check("flags: display names for accessibility",
        FlagSpecs.displayName("DE") == "Germany (DE)" && FlagSpecs.displayName("FR") == "France (FR)" &&
        FlagSpecs.displayName("EU") == "European Union (EU)" && FlagSpecs.displayName("XX") == "XX")

    println(if (failures == 0) "ALL OK" else "$failures FAILED")
    if (failures != 0) System.exit(1)
}
