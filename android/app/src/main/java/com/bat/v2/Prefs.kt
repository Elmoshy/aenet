package com.bat.v2

import android.content.Context
import com.bat.v2.core.SubAutoUpdate

/** App settings. */
object Prefs {
    private fun sp() = Engine.app.getSharedPreferences("bat_prefs", Context.MODE_PRIVATE)

    /** restart the tunnel when the health check fails */
    var autoReconnect: Boolean
        get() = sp().getBoolean("autoReconnect", true)
        set(v) { sp().edit().putBoolean("autoReconnect", v).apply() }

    /**
     * When the server certificate fails the normal check (fake SNI, expired, wrong name) the app pins the
     * certificate the server really presents and carries on. On by default, same behaviour as the other apps.
     */
    var autoPin: Boolean
        get() = sp().getBoolean("autoPin", true)
        set(v) { sp().edit().putBoolean("autoPin", v).apply() }

    /**
     * Skip the certificate check for every TLS server, the same way a link's allowInsecure does it.
     * Off by default; a server whose link asks for it skips the check on its own.
     */
    var allowUnverified: Boolean
        get() = sp().getBoolean("allowUnverified", false)
        set(v) { sp().edit().putBoolean("allowUnverified", v).apply() }

    /**
     * One-time reset: the switch used to look always-on in the old screen, so a stored "on" is not a
     * choice the user made. Turn it off once; from then on the switch is theirs.
     */
    fun resetAllowUnverifiedOnce() {
        val p = sp()
        if (p.getBoolean("allowUnverified.reset", false)) return
        p.edit().putBoolean("allowUnverified", false).putBoolean("allowUnverified.reset", true).apply()
    }

    /** core log level info instead of warning */
    var detailedLog: Boolean
        get() = sp().getBoolean("detailedLog", false)
        set(v) { sp().edit().putBoolean("detailedLog", v).apply() }

    /** ids of the last servers that were started, newest first */
    var recent: List<String>
        get() = (sp().getString("recent", "") ?: "").split(",").filter { it.isNotEmpty() }
        set(v) { sp().edit().putString("recent", v.joinToString(",")).apply() }

    fun addRecent(id: String) { recent = (listOf(id) + recent.filter { it != id }).take(8) }

    var fragment: Boolean
        get() = sp().getBoolean("fragment", false)
        set(v) { sp().edit().putBoolean("fragment", v).apply() }

    /**
     * Send QUIC (UDP 443) to the block outbound so apps fall back to TCP. The tunnel's UDP relay carries
     * one association per flow and is the slowest part of the path; a browser or a video app that opens
     * QUIC through it is what a good ping with a bad throughput usually turns out to be.
     */
    var blockQuic: Boolean
        get() = sp().getBoolean("blockQuic", false)
        set(v) { sp().edit().putBoolean("blockQuic", v).apply() }

    var mux: Boolean
        get() = sp().getBoolean("mux", false)
        set(v) { sp().edit().putBoolean("mux", v).apply() }

    /** packet size on the tunnel: the tun interface and tun2socks both use it */
    var mtu: Int
        get() = Mtu.normalize(sp().getInt("mtu", Mtu.DEFAULT))
        set(v) { sp().edit().putInt("mtu", Mtu.normalize(v)).apply() }

    /**
     * Carry IPv6 through the tunnel. Without it the tun holds an IPv4 address and route only, so an
     * IPv6 attempt from an app leaves the phone outside the tunnel and a CDN that prefers IPv6 stalls.
     */
    var ipv6: Boolean
        get() = sp().getBoolean("ipv6", true)
        set(v) { sp().edit().putBoolean("ipv6", v).apply() }

    /**
     * Carry UDP through the tunnel's SOCKS5 relay. Off means every UDP flow is dropped: no QUIC, and
     * no DNS either, because the DNS server the tun hands out is only reachable through that relay.
     * TCP keeps working, so a browser that resolves names itself (DoH) still loads pages.
     */
    var udpRelay: Boolean
        get() = sp().getBoolean("udpRelay", true)
        set(v) { sp().edit().putBoolean("udpRelay", v).apply() }

    /**
     * Send every UDP flow except DNS (port 53) to the block outbound. The relay then carries the
     * tunnel's own DNS and nothing else, so a browser or an app that opens QUIC cannot starve it.
     */
    var blockUdpExceptDns: Boolean
        get() = sp().getBoolean("blockUdpExceptDns", true)
        set(v) { sp().edit().putBoolean("blockUdpExceptDns", v).apply() }

    /** packages that skip the VPN */
    var bypass: Set<String>
        get() = sp().getStringSet("bypass", emptySet()) ?: emptySet()
        set(v) { sp().edit().putStringSet("bypass", HashSet(v)).apply() }

    /** never give up: keep restarting the selected server (one try a minute) instead of stopping after a few failures */
    var keepAlive: Boolean
        get() = sp().getBoolean("keepAlive", true)
        set(v) { sp().edit().putBoolean("keepAlive", v).apply() }

    /** reconnect to the last server after the phone restarts */
    var startOnBoot: Boolean
        get() = sp().getBoolean("startOnBoot", false)
        set(v) { sp().edit().putBoolean("startOnBoot", v).apply() }

    /** DNS the tunnel uses (travels through the proxy). Secondary may be empty */
    var dnsPrimary: String
        get() = sp().getString("dnsPrimary", "1.1.1.1") ?: "1.1.1.1"
        set(v) { sp().edit().putString("dnsPrimary", v.trim()).apply() }

    var dnsSecondary: String
        get() = sp().getString("dnsSecondary", "1.0.0.1") ?: "1.0.0.1"
        set(v) { sp().edit().putString("dnsSecondary", v.trim()).apply() }

    fun dnsServers(): List<String> = listOf(dnsPrimary, dnsSecondary).map { it.trim() }.filter { it.isNotEmpty() }

    /**
     * How often subscriptions refresh themselves, in hours: one of
     * [SubAutoUpdate.OPTIONS_HOURS] (0 = Off). Default 6 hours. Runs while the
     * app process is alive and on open when due; see SubUpdater.
     */
    var subAutoUpdateHours: Int
        get() = SubAutoUpdate.normalize(sp().getInt("subAutoUpdateHours", SubAutoUpdate.DEFAULT_HOURS))
        set(v) { sp().edit().putInt("subAutoUpdateHours", SubAutoUpdate.normalize(v)).apply() }
}
