package com.bat.v2

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Start after reboot, done outside the broadcast window: a foreground service waits for a validated
 * network (right after BOOT_COMPLETED the radio often reports a network before it can carry traffic),
 * tests the last server and connects. It stops itself when it is done, successfully or not.
 */
class BootService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        foreground()
        Thread {
            try {
                connect()
            } catch (e: Exception) {
                AppLog.add("start after reboot failed: " + (e.message ?: e.toString()))
            } finally {
                stopSelf()
            }
        }.start()
        return START_NOT_STICKY
    }

    private fun foreground() {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notification_boot_channel), NotificationManager.IMPORTANCE_MIN))
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(getString(R.string.notification_boot_title))
            .setOngoing(true).build()
        startForeground(78, n)
    }

    /** a network that has not validated yet cannot carry the test, so wait for one instead of failing */
    private fun waitForNetwork(ms: Long) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val ready = CountDownLatch(1)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (cm.getNetworkCapabilities(network)
                        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) ready.countDown()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) ready.countDown()
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            if (!ready.await(ms, TimeUnit.MILLISECONDS))
                AppLog.add("start after reboot: the network is not ready yet, trying anyway")
        } catch (e: Exception) {
            AppLog.add("start after reboot: waiting for the network failed: " + (e.message ?: e.toString()))
        } finally {
            try { cm.unregisterNetworkCallback(cb) } catch (e: Exception) { }
        }
    }

    private fun connect() {
        waitForNetwork(60_000)
        val store = Store(this)
        val s = store.selectedId?.let { store.get(it) } ?: store.load().firstOrNull()
        if (s == null) { AppLog.add("start after reboot: no server saved"); return }
        AppLog.add("start after reboot: ${s.name}")
        var prepared: Engine.Prepared? = null
        var tries = 0
        while (tries < 3) {
            val attempt = try { Engine.prepare(s) } catch (e: Exception) {
                AppLog.add("start after reboot: " + (e.message ?: e.toString()))
                return
            }
            prepared = attempt
            if (attempt.error == null) break
            tries++
            if (tries < 3) Thread.sleep(8_000)
        }
        val r = prepared
        if (r == null || r.error != null) {
            AppLog.add("start after reboot: the server did not pass the test")
            return
        }
        if (r.pinned) store.upsert(r.server)
        Engine.startBackground(r.server, r.config)
        KeepService.start(this)
    }

    private companion object { const val CHANNEL = "boot" }
}
