package com.bat.v2

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Keeps Guard alive and owns the single app notification when the VPN is disconnected. */
class KeepService : Service() {
    override fun onCreate() {
        super.onCreate()
        active = this
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        publish(disconnected = i?.action == ACTION_DISCONNECTED)
        return START_STICKY
    }

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        active = null
        super.onDestroy()
    }

    private fun publish(disconnected: Boolean) {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notification_monitor_channel), NotificationManager.IMPORTANCE_MIN))
        val content = if (disconnected) {
            getString(R.string.notification_disconnected_text, Guard.down, Guard.up)
        } else {
            getString(R.string.notification_monitor_active)
        }
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            PendingIntent.getActivity(this, OPEN_REQUEST, launch, pendingFlags())
        }
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(if (disconnected) R.string.notification_disconnected_title else R.string.notification_monitor_title))
            .setContentText(content)
            .setContentIntent(open)
            .addAction(R.drawable.ic_refresh, getString(R.string.notification_action_restart), actionPendingIntent(ConnectionNotificationReceiver.ACTION_RESTART, RESTART_REQUEST))
            .addAction(R.drawable.ic_close, getString(R.string.notification_action_stop), actionPendingIntent(ConnectionNotificationReceiver.ACTION_STOP, STOP_REQUEST))
            .addAction(android.R.drawable.btn_minus, getString(R.string.disconnect), actionPendingIntent(ConnectionNotificationReceiver.ACTION_DISCONNECT, DISCONNECT_REQUEST))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
        // The engine notification uses the same ID and channel, so only one notification is ever shown.
        startForeground(NOTIFICATION_ID, n)
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, ConnectionNotificationReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(this, requestCode, intent, pendingFlags())
    }

    private fun pendingFlags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    companion object {
        private const val CHANNEL = "DEV7DEV_AXL_CH_ID"
        private const val NOTIFICATION_ID = 1
        private const val OPEN_REQUEST = 77
        private const val RESTART_REQUEST = 78
        private const val STOP_REQUEST = 79
        private const val DISCONNECT_REQUEST = 80
        private const val ACTION_DISCONNECTED = "com.bat.v2.action.NOTIFICATION_DISCONNECTED"
        @Volatile private var active: KeepService? = null

        fun start(c: Context) {
            try { ContextCompat.startForegroundService(c, Intent(c, KeepService::class.java)) }
            catch (e: Exception) {
                val kind = e.javaClass.simpleName
                if (kind == "ForegroundServiceStartNotAllowedException")
                    AppLog.add("monitor service refused: Android does not allow a background start; the engine's notification keeps the app alive")
                else AppLog.add("monitor service refused: " + (e.message ?: kind))
            }
        }

        fun isRunning(): Boolean = active != null

        fun showDisconnected(c: Context) {
            val service = active
            if (service != null) {
                service.publish(disconnected = true)
                return
            }
            try { ContextCompat.startForegroundService(c, Intent(c, KeepService::class.java).setAction(ACTION_DISCONNECTED)) }
            catch (e: Exception) {
                AppLog.add("disconnected notification update failed: " + (e.message ?: e.javaClass.simpleName))
            }
        }

        fun stop(c: Context) { c.stopService(Intent(c, KeepService::class.java)) }
    }
}
