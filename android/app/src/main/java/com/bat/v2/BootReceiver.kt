package com.bat.v2

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService

/** Reconnects to the last server after a reboot (setting "Start after reboot"). Needs the VPN permission from an earlier connect. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED || !Prefs.startOnBoot) return
        if (VpnService.prepare(c) != null) { AppLog.add("start after reboot: the VPN permission is not granted yet"); return }
        val pending = goAsync()
        Thread {
            try {
                val store = Store(c.applicationContext)
                val s = store.selectedId?.let { store.get(it) } ?: store.load().firstOrNull()
                if (s == null) return@Thread
                AppLog.add("start after reboot: ${s.name}")
                var r = Engine.prepare(store, s)
                var tries = 1
                while (r.error != null && tries < 3) {      // the network may still be coming up
                    Thread.sleep(8_000)
                    r = Engine.prepare(store, s)
                    tries++
                }
                Engine.startBackground(r.server, r.config)
            } catch (e: Exception) {
                AppLog.add("start after reboot failed: " + (e.message ?: e.toString()))
            } finally {
                pending.finish()
            }
        }.start()
    }
}
