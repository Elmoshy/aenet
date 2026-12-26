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
            .setSmallIcon(R.drawable.ic_stat).setContentTitle("Monitoring the connection").setOngoing(true).build()
        startForeground(77, n)
        return START_STICKY
    }

    companion object {
        private const val CHANNEL = "keep"
        fun start(c: Context) {
            try { ContextCompat.startForegroundService(c, Intent(c, KeepService::class.java)) }
            catch (e: Exception) { AppLog.add("monitor service refused: " + e.message) }
        }
        fun stop(c: Context) { c.stopService(Intent(c, KeepService::class.java)) }
    }
}
