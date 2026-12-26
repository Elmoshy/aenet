package com.bat.v2

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat

/**
 * Reconnects to the last server after a reboot (setting "Start after reboot"). Needs the VPN permission
 * from an earlier connect.
 *
 * The work does not fit in a broadcast: a boot broadcast is expected to finish in about ten seconds, and
 * a connect needs the network to come up first. So the receiver only hands the job to a foreground
 * service and returns; BootService does the waiting and the testing.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED || !Prefs.startOnBoot) return
        if (VpnService.prepare(c) != null) { AppLog.add("start after reboot: the VPN permission is not granted yet"); return }
        try {
            ContextCompat.startForegroundService(c, Intent(c, BootService::class.java))
        } catch (e: Exception) {
            AppLog.add("start after reboot: the service was refused: " + (e.message ?: e.toString()))
        }
    }
}
