package com.bat.v2

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Keeps the app process (where Guard lives) alive while the tunnel is up. */
class KeepService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Connection monitor", NotificationManager.IMPORTANCE_MIN))
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat).setContentTitle("ÆNET is monitoring the connection").setOngoing(true).build()
        startForeground(77, n)
        return START_STICKY
    }

    companion object {
        private const val CHANNEL = "keep"
        fun start(c: Context) {
            try { ContextCompat.startForegroundService(c, Intent(c, KeepService::class.java)) }
            catch (e: Exception) {
                // Android 12+ refuses a foreground service started from the background. Say so by name
                // instead of leaving "the monitor stopped silently" to be guessed from a vague message.
                val kind = e.javaClass.simpleName
                if (kind == "ForegroundServiceStartNotAllowedException")
                    AppLog.add("monitor service refused: Android does not allow a background start; the engine's own notification keeps the app alive")
                else AppLog.add("monitor service refused: " + (e.message ?: kind))
            }
        }
        fun stop(c: Context) { c.stopService(Intent(c, KeepService::class.java)) }
    }
}
