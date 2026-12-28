package com.bat.v2

import android.app.Activity
import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.bat.v2.core.CertFetcher
import com.bat.v2.core.CertPolicy
import com.bat.v2.core.ConfigFactory
import com.bat.v2.core.Json
import com.bat.v2.core.Server
import dev.dev7.lib.v2ray.V2rayController
import dev.dev7.lib.v2ray.interfaces.LatencyDelayListener
import dev.dev7.lib.v2ray.utils.Utilities
import dev.dev7.lib.v2ray.utils.V2rayConfigs
import dev.dev7.lib.v2ray.utils.V2rayConstants
import libv2ray.Libv2ray
import java.io.File
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/** The only file that talks to the engine module. Everything else is plain app code. */
object Engine {
    private const val DUMMY = "trojan://x@example.com:443?security=tls#x"
    /** the socks inbound port the engine module's template opens */
    private const val SOCKS_PORT = 10808
    private val TEST_URLS = listOf(
        "https://www.google.com/generate_204",
        "https://cp.cloudflare.com/generate_204",
        "https://www.gstatic.com/generate_204"
    )
    lateinit var app: Context
        private set

    /** [pinned] = the certificate was pinned while testing, so the caller has to save the server */
    class Prepared(val server: Server, val config: String, val delay: Long, val error: String?, val pinned: Boolean = false)

    fun install(c: Context) { app = c.applicationContext }

    fun init(a: AppCompatActivity) = V2rayController.init(a, R.drawable.ic_stat, a.getString(R.string.app_name))
    fun coreVersion(): String = try { V2rayController.getCoreVersion() } catch (e: Throwable) { "?" }

    /** the 1.x core the engine module ships reads the nested outbound settings; 26.x reads the flat ones */
    private val legacyCore: Boolean by lazy {
        val v = coreVersion()
        val legacy = com.bat.v2.core.CoreCompat.isLegacy(v)
        AppLog.add("core $v, " + (if (legacy) "nested" else "flat") + " config")
        legacy
    }
    fun stop(c: Context) = V2rayController.stopV2ray(c)

    // ------------------------------------------------------------------ start
    /** this app always skips the VPN (its own tests and downloads must not loop through the tunnel) plus the apps the user chose */
    private fun blockedApps(): ArrayList<String> = ArrayList<String>().apply {
        add(app.packageName)
        addAll(Prefs.bypass)
    }

    fun start(a: Activity, s: Server, cfg: String) {
        truncateLog()
        V2rayConstants.tunMtu = Prefs.mtu
        V2rayConstants.tunIpv6 = Prefs.ipv6
        V2rayConstants.tunUdpRelay = Prefs.udpRelay
        V2rayController.startV2ray(a, s.name, cfg, blockedApps())
    }

    /** restart without an activity (used by the guard); only works once the VPN permission was granted */
    @Suppress("DEPRECATION")
    fun startBackground(s: Server, cfg: String) {
        truncateLog()
        // only init() (from an activity) sets these. Without them a start after reboot posts a
        // notification with icon 0, which Android rejects
        V2rayConfigs.currentConfig.applicationIcon = R.drawable.ic_stat
        V2rayConfigs.currentConfig.applicationName = app.getString(R.string.app_name)
        V2rayConstants.tunMtu = Prefs.mtu
        V2rayConstants.tunIpv6 = Prefs.ipv6
        V2rayConstants.tunUdpRelay = Prefs.udpRelay
        V2rayController.StartV2ray(app, s.name, cfg, blockedApps())
    }

    /** end to end delay through the RUNNING tunnel, -1 when it does not answer */
    fun connectedDelay(cb: (Long) -> Unit) {
        V2rayController.getConnectedV2rayServerDelay(app, LatencyDelayListener { d -> cb(d) })
    }

    /**
     * Download 10 MB through the running tunnel's SOCKS port. This app is outside its own VPN, so the
     * request goes to the core directly and then out through the server: it measures the proxy path
     * without tun2socks. Fast here and slow in a browser points at the tun2socks layer, not the server.
     */
    fun proxySpeedTest(cb: (Double?, String) -> Unit) {
        Thread {
            var mbps: Double? = null
            var note = ""
            try {
                // this goes through the running core's own outbound: same server, same SNI, same TLS
                AppLog.add("speed test: 10 MB through the proxy path, server " + (Guard.currentId ?: "?"))
                val url = java.net.URL("https://speed.cloudflare.com/__down?bytes=10000000")
                val proxy = java.net.Proxy(java.net.Proxy.Type.SOCKS,
                    java.net.InetSocketAddress("127.0.0.1", SOCKS_PORT))
                val c = url.openConnection(proxy) as java.net.HttpURLConnection
                c.connectTimeout = 10_000
                c.readTimeout = 20_000
                val started = System.currentTimeMillis()
                var bytes = 0L
                c.inputStream.use { ins ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        bytes += n
                        if (System.currentTimeMillis() - started > 20_000) break
                    }
                }
                val secs = (System.currentTimeMillis() - started) / 1000.0
                if (bytes > 0 && secs > 0) mbps = bytes * 8.0 / secs / 1_000_000.0
                note = String.format("%.1f MB in %.1f s", bytes / 1_000_000.0, secs)
            } catch (e: Exception) {
                note = e.message ?: e.toString()
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { cb(mbps, note) }
        }.start()
    }

    // ------------------------------------------------------------------ core log file
    fun logFile(): File = File(app.filesDir, "xray.log")

    fun truncateLog() { try { RandomAccessFile(logFile(), "rw").use { it.setLength(0) } } catch (e: Exception) {} }

    fun trimLogIfBig() {
        try { val f = logFile(); if (f.exists() && f.length() > 3_000_000) RandomAccessFile(f, "rw").use { it.setLength(0) } } catch (e: Exception) {}
    }

    fun readLogTail(maxChars: Int = 40_000): String = try {
        val f = logFile()
        if (!f.exists()) "" else f.readText().let { if (it.length > maxChars) it.substring(it.length - maxChars) else it }
    } catch (e: Exception) { "" }

    // ------------------------------------------------------------------ config
    /** the library's own full config (inbounds, dns, routing) so we always match its version */
    private fun template(): String? = try { Utilities.normalizeV2rayFullConfig(DUMMY) } catch (e: Throwable) { null }

    /** IPv4 of the server so the core never needs DNS to reach it (null when it is already an IP or lookup fails). */
    private fun resolveIp(host: String): String? {
        if (host.contains(':') || host.all { it.isDigit() || it == '.' }) return null
        return try { InetAddress.getAllByName(host).firstOrNull { it is Inet4Address }?.hostAddress } catch (e: Exception) { null }
    }

    /** the global "allow unverified certificates" switch, applied the same way a link's allowInsecure is */
    private fun withGlobalInsecure(s: Server): Server =
        if (Prefs.allowUnverified && s.security.equals("tls", true)) s.copy(insecure = true) else s

    /** Full JSON for this server, validated by the core. Throws with the core's own message. Call off the main thread. */
    fun buildConfig(s0: Server): String {
        val s = withGlobalInsecure(s0).let { if (Prefs.fragment) it.copy(fragment = true) else it }
        // say why a server cannot work here instead of letting the core fail with "closed pipe"
        com.bat.v2.core.CoreCompat.unsupported(s, legacyCore)?.let { throw IllegalStateException(it) }
        var cfg = ConfigFactory.full(s, template(), resolveIp(s.address),
            logFile().absolutePath, if (Prefs.detailedLog) "info" else "warning", Prefs.dnsServers(),
            Prefs.blockQuic, legacyCore, Prefs.blockUdpExceptDns)
        if (Prefs.mux && s.flow.isBlank()) cfg = withMux(cfg)
        val sni = com.bat.v2.core.OutboundBuilder.effectiveSni(s, resolveIp(s.address) != null)
        AppLog.add("${s.name}: sni " + (if (sni.isBlank()) "none (the link carries no sni or host)" else sni) +
            " | " + s.protocol + "/" + s.network + "/" + s.security + " | " + (if (legacyCore) "1.x" else "26.x"))
        return cfg
    }

    /**
     * Multiplexing for the proxy outbound.
     *
     * Without it every request the phone makes is its own TCP + TLS + WebSocket connection to the
     * server: one page that opens thirty connections and asks fifteen DNS questions pays a full
     * handshake for each of them. With it those streams share a few connections instead.
     *
     * The current core removed the old outbound-level "mux" object (it logs "the legacy mux setting is
     * ignored" and does nothing), and it only carries multiplex on VLESS and VMess: the setting lives
     * inside "settings.multiplex" as maxInnerConns / xudpMaxInnerConns. xudpProxyUDP443 stays "reject"
     * because QUIC is sent to the block outbound anyway.
     */
    @Suppress("UNCHECKED_CAST")
    private fun withMux(cfg: String): String {
        val root = (Json.parse(cfg) as Map<String, Any?>).toMutableMap()
        val outs = (root["outbounds"] as? List<Map<String, Any?>>) ?: return cfg
        if (legacyCore) {
            // 1.x carries mux at the outbound level. concurrency is how many streams share a connection;
            // xudp puts UDP (the tunnel's DNS) on the same connection instead of the relay's own flows
            root["outbounds"] = outs.map { o ->
                if (o["tag"] != "proxy") o
                else o + ("mux" to linkedMapOf<String, Any?>(
                    "enabled" to true, "concurrency" to 8,
                    "xudpConcurrency" to 8, "xudpProxyUDP443" to "reject"))
            }
            return Json.write(root)
        }
        root["outbounds"] = outs.map { o ->
            val proto = (o["protocol"] as? String) ?: ""
            if (o["tag"] != "proxy" || (proto != "vless" && proto != "vmess")) o
            else {
                val settings = ((o["settings"] as? Map<String, Any?>) ?: emptyMap()).toMutableMap()
                settings["multiplex"] = linkedMapOf<String, Any?>(
                    "maxInnerConns" to 8,
                    "xudpMaxInnerConns" to 8,
                    "xudpProxyUDP443" to "reject"
                )
                o + ("settings" to settings)
            }
        }
        return Json.write(root)
    }

    // ------------------------------------------------------------------ test
    private fun certProblem(msg: String): Boolean {
        val m = msg.lowercase()
        return m.contains("x509") || m.contains("certificate") || m.contains("pinned")
    }

    private const val TEST_TIMEOUT_MS = 5_000L

    /**
     * cancel() cannot interrupt the native call, so an overrun test keeps running inside the core. Its slot
     * is released only when the call really returns, which keeps the native work bounded at TEST_THREADS.
     */
    /** NetMod's rule: three tests per core, so a phone with eight cores runs twenty-four at once */
    private val TEST_THREADS = (Runtime.getRuntime().availableProcessors() * 3).coerceAtLeast(3)
    private val testPool = Executors.newFixedThreadPool(TEST_THREADS)
    private val inFlight = AtomicInteger(0)

    /** one delay test with a hard limit for the caller */
    private fun timedDelay(json: String, url: String, ms: Long): Long {
        if (inFlight.incrementAndGet() > TEST_THREADS) {
            inFlight.decrementAndGet()
            throw IllegalStateException("the core is busy with earlier tests")
        }
        val f = testPool.submit(Callable {
            try { Libv2ray.measureOutboundDelay(json, url) } finally { inFlight.decrementAndGet() }
        })
        return try { f.get(ms, TimeUnit.MILLISECONDS) }
        catch (e: TimeoutException) { throw IllegalStateException("timeout") }
        catch (e: ExecutionException) { throw (e.cause as? Exception) ?: e }
    }

    /**
     * Real delay for one server, the way v2rayNG measures it: a temporary core comes up with that
     * server's own outbound, one HTTP request goes through it, and the core goes away again. Nothing
     * here touches the tunnel that is running: the inbounds are moved to free ports first, so a test
     * never fights the live socks port.
     */
    /** NetMod's budget: one request, five seconds, no second attempt */
    private const val REAL_DELAY_BUDGET_MS = 5_000L
    private const val REAL_DELAY_URL = "https://cp.cloudflare.com/generate_204"

    fun realDelay(s: Server, budgetMs: Long = REAL_DELAY_BUDGET_MS): Long {
        val base = buildConfig(s)
        val root = (Json.parse(base) as? Map<String, Any?>)?.toMutableMap()
            ?: throw IllegalStateException("the config could not be read")
        val inbounds = (root["inbounds"] as? List<Any?>)?.mapIndexed { i, item ->
            val m = (item as? Map<String, Any?>)?.toMutableMap() ?: return@mapIndexed item
            m["listen"] = "127.0.0.1"
            m["port"] = 21000 + ((System.nanoTime() / 1000L + i * 7) % 20000).toInt()
            m
        }
        if (inbounds != null) root["inbounds"] = inbounds
        return measure(Json.write(root), budgetMs = budgetMs, urls = listOf(REAL_DELAY_URL))
    }

    /** Real delay through the proxy in ms. All test urls share one budget. */
    @Suppress("UNCHECKED_CAST")
    private fun measure(cfg: String, budgetMs: Long = TEST_TIMEOUT_MS, urls: List<String> = TEST_URLS): Long {
        val root = (Json.parse(cfg) as Map<String, Any?>).toMutableMap()
        root.remove("routing"); root.remove("dns")
        root["routing"] = mapOf("domainStrategy" to "IPIfNonMatch")
        root["dns"] = mapOf("servers" to listOf("1.1.1.1"))
        val json = Json.write(root)
        var last: Exception = IllegalStateException("no response")
        val end = System.currentTimeMillis() + budgetMs
        for (u in urls) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) break
            try {
                val d = timedDelay(json, u, left)
                if (d > 0) return d
                last = IllegalStateException("no response from $u")
            } catch (e: Exception) {
                last = e
                if (certProblem(e.message ?: "")) break      // other urls will fail the same way
            }
        }
        throw last
    }

    /**
     * Paste-and-go: when the normal certificate check would refuse the server (fake SNI, renewed
     * certificate) the certificate the server really presents is pinned. force = the tunnel just failed
     * on the certificate, so re-pin a renewed one. Nothing is saved here: a ping must never rewrite
     * servers.json, so the caller saves the returned server once, after the last measurement.
     */
    private fun pinIfBad(s: Server, force: Boolean): Pair<Server, Boolean> {
        return try {
            val info = CertFetcher.inspect(resolveIp(s.address) ?: s.address, s.port, s.sni.ifBlank { s.address })
            val chain = info.sha256
            if ((force || info.bad) && chain != s.pin) {
                val why = if (info.expired) "expired" else if (!info.nameMatches) "does not match the SNI" else if (!info.trusted) "not trusted" else "changed"
                AppLog.add("${s.name}: certificate $why, pinning ${chain.take(12)}")
                // the pin replaces the chain check, so the connection also has to skip it: Xray runs the
                // normal verification first and would refuse the server before the pin is looked at
                s.copy(pin = chain, insecure = true) to true
            } else s to false
        } catch (e: Exception) {
            AppLog.add("${s.name}: cannot read the server certificate: " + (e.message ?: e.toString()))
            s to false
        }
    }

    /**
     * Read the certificate this server presents and return it with that certificate pinned, or null when
     * there is nothing to change. The background pinner calls this after a subscription update; a ping
     * never does, because a ping must not rewrite servers.json.
     */
    fun pinNow(s: Server): Server? {
        val info = CertFetcher.inspect(resolveIp(s.address) ?: s.address, s.port, s.sni.ifBlank { s.address })
        val hash = info.sha256
        if (hash.isBlank() || hash == s.pin) return null
        val why = if (info.expired) "expired" else if (!info.nameMatches) "does not match the SNI" else if (!info.trusted) "not trusted" else "fine"
        AppLog.add("${s.name}: certificate $why, pinning ${hash.take(12)}")
        // autoPin: a certificate the server renews later is taken again instead of failing the connection
        return s.copy(pin = hash, autoPin = true)
    }

    /**
     * Test the server and, if only the certificate is the problem, pin the certificate it presents and
     * test again. No dialogs, and no store writes: [Prepared.pinned] tells the caller to save the server.
     * Throws only for config errors. Call off the main thread.
     */
    fun prepare(s0: Server): Prepared {
        var s = s0
        var pinned = false
        val autoPin = (s.autoPin || Prefs.autoPin || s.insecure || Prefs.allowUnverified) && s.security == "tls"
        // Look at the certificate before the first test: the core refuses a fake SNI or an expired
        // certificate with a vague "closed pipe" and wastes several slow attempts. A pin left by an
        // older build is unusable, so it counts as no pin and is taken again.
        if (CertPolicy.shouldPin(s, Prefs.autoPin)) {
            val r = pinIfBad(s, false)
            s = r.first; pinned = pinned || r.second
        }

        var cfg = buildConfig(s)
        var delay = -1L
        var err: String? = null
        try { delay = measure(cfg) } catch (e: Exception) { err = e.message ?: e.toString() }

        // the server may have renewed its certificate since we pinned it
        if (err != null && err != "timeout" && autoPin) {
            val r = pinIfBad(s, certProblem(err))
            if (r.second) {
                s = r.first; pinned = true
                cfg = buildConfig(s)
                err = null
                try { delay = measure(cfg) } catch (e: Exception) { err = e.message ?: e.toString() }
            }
        }
        if (err != null) AppLog.add("${s.name}: test failed: $err") else AppLog.add("${s.name}: $delay ms")
        return Prepared(s, cfg, delay, err, pinned)
    }

    private const val PING_TCP_MS = 1_500
    private const val PING_TIMEOUT_MS = 3_000L

    /** pins read during pings, kept in memory only: a ping never rewrites servers.json */
    private val pingPins = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** false when the server port does not even accept a connection; UDP transports are not checked this way */
    private fun reachable(s: Server): Boolean {
        if (s.network != "tcp" && s.network != "ws" && s.network != "grpc" && s.network != "httpupgrade") return true
        return try {
            java.net.Socket().use { it.connect(java.net.InetSocketAddress(resolveIp(s.address) ?: s.address, s.port), PING_TCP_MS) }
            true
        } catch (e: Exception) { false }
    }

    /**
     * A ping is a plain TCP connect to the server's own port, not a request through the tunnel.
     * Through the tunnel the number included the proxy, multiplexing and the core's own queue, so a
     * healthy server could read 5 seconds. A connect answers in milliseconds, and a dead port fails
     * with a reason the list can show.
     */
    fun probeDelay(s0: Server): Long {
        val host = resolveIp(s0.address) ?: s0.address
        val started = System.nanoTime()
        try {
            java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, s0.port), PING_TIMEOUT_MS.toInt()) }
        } catch (e: Exception) {
            val msg = e.message ?: e.toString()
            AppLog.add("${s0.name}: " + com.bat.v2.core.FailReason.short(msg))
            throw IllegalStateException(com.bat.v2.core.FailReason.long(msg))
        }
        val ms = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(1L)
        AppLog.add("${s0.name}: $ms ms (tcp)")
        return ms
    }
}
