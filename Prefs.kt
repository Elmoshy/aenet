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
     * Allow TLS links to continue when their certificate cannot be verified.
     * On by default for new installs; individual stored user choices are preserved.
     */
    var allowUnverified: Boolean
        get() = sp().getBoolean("allowUnverified", true)
        set(v) { sp().edit().putBoolean("allowUnverified", v).apply() }

    /**
     * One-time migration: use the new default only if the user has no stored choice.
     * Never overwrite a value they have already set.
     */
    fun resetAllowUnverifiedOnce() {
        val p = sp()
        if (p.getBoolean("allowUnverified.reset", false)) return
        val edit = p.edit()
        if (!p.contains("allowUnverified")) edit.putBoolean("allowUnverified", true)
        edit.putBoolean("allowUnverified.reset", true).apply()
    }

    /** core log level info instead of warning */
    var detailedLog: Boolean
        get() = sp().getBoolean("detailedLog", false)
        set(v) { sp().edit().putBoolean("detailedLog", v).apply() }

    /** packages that skip the VPN */
    var bypass: Set<String>
        get() = sp().getStringSet("bypass", emptySet()) ?: emptySet()
        set(v) { sp().edit().putStringSet("bypass", HashSet(v)).apply() }

    /** never give up: keep restarting the selected server (one try a minute) instead of stopping after a few failures */
    var keepAlive: Boolean
        get() = sp().getBoolean("keepAlive", true)
        set(v) { sp().edit().putBoolean("keepAlive", v).apply() }

    /** Keep the intent to reconnect after a process crash, but not after a reboot. */
    var reconnectAfterCrash: Boolean
        get() = sp().getBoolean("reconnectAfterCrash", false)
        set(v) { sp().edit().putBoolean("reconnectAfterCrash", v).apply() }

    var lastConnectedElapsed: Long
        get() = sp().getLong("lastConnectedElapsed", 0L)
        set(v) { sp().edit().putLong("lastConnectedElapsed", v).apply() }

    /** reconnect to the last server after the phone restarts */
    var startOnBoot: Boolean
        get() = sp().getBoolean("startOnBoot", false)
        set(v) { sp().edit().putBoolean("startOnBoot", v).apply() }

    /** DNS the tunnel uses (travels through the proxy). Secondary may be empty */
    var dnsPrimary: String
        get() = sp().getString("dnsPrimary", "1.1.1.1") ?: "1.1.1.1"
        set(v) { sp().edit().putString("dnsPrimary", v.trim()).apply() }

    var dnsSecondary: String
        get() = sp().getString("dnsSecondary", "") ?: ""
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
