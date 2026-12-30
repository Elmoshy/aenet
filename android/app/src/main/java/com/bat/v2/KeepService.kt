package com.bat.v2

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Keeps the app process (where Guard lives) alive while the tunnel is up. */
class KeepService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        when (i?.action) {
            ACTION_STOP -> {
                stopFromNotification()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> Guard.restartFromNotification()
        }
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notification_monitor_channel), NotificationManager.IMPORTANCE_MIN))
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.notification_monitor_title))
            .addAction(R.drawable.ic_refresh, getString(R.string.notification_action_restart), actionPendingIntent(ACTION_RESTART, RESTART_REQUEST))
            .addAction(R.drawable.ic_close, getString(R.string.notification_action_stop), actionPendingIntent(ACTION_STOP, STOP_REQUEST))
            .setOngoing(true).build()
        startForeground(77, n)
        return START_STICKY
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(this, requestCode,
            Intent(this, KeepService::class.java).setAction(action), flags)
    }

    private fun stopFromNotification() {
        Guard.manualStop()
        try { Engine.stop(this) } catch (e: Exception) { AppLog.add("notification stop failed: " + (e.message ?: e.toString())) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        getSystemService(NotificationManager::class.java).cancelAll()
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 400)
    }

    companion object {
        private const val CHANNEL = "keep"
        private const val ACTION_RESTART = "com.bat.v2.action.RESTART_FROM_NOTIFICATION"
        private const val ACTION_STOP = "com.bat.v2.action.STOP_FROM_NOTIFICATION"
        private const val RESTART_REQUEST = 78
        private const val STOP_REQUEST = 79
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
