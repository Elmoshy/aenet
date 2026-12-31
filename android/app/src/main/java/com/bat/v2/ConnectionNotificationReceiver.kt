package com.bat.v2

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process

/** App-owned notification actions. Manual intent is recorded before the VPN service is stopped. */
class ConnectionNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DISCONNECT -> disconnect(context, stopProcess = false)
            ACTION_STOP -> disconnect(context, stopProcess = true)
            ACTION_RESTART -> Guard.restartFromNotification()
        }
    }

    private fun disconnect(context: Context, stopProcess: Boolean) {
        Guard.manualStop()
        try {
            Engine.stop(context)
        } catch (e: Exception) {
            AppLog.add("notification stop failed: " + (e.message ?: e.toString()))
        }
        if (stopProcess) {
            Handler(Looper.getMainLooper()).postDelayed({
                KeepService.stop(context)
                Process.killProcess(Process.myPid())
            }, 600)
        } else {
            KeepService.showDisconnected(context)
        }
    }

    companion object {
        const val ACTION_DISCONNECT = "com.bat.v2.action.NOTIFICATION_DISCONNECT"
        const val ACTION_RESTART = "com.bat.v2.action.NOTIFICATION_RESTART"
        const val ACTION_STOP = "com.bat.v2.action.NOTIFICATION_STOP"
    }
}
