package com.bat.v2

import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock
import java.util.Locale

/**
 * Bytes per second the tunnel is really moving.
 *
 * The engine's own counters are not usable on the core this build carries (Xray 1.8.23): its stats
 * query answers 0 for every outbound, so the card sat on 0.0 B/s while the tunnel was carrying traffic.
 * The core's server socket belongs to this app's uid, so the uid counters ARE the tunnel: rx is what came
 * back from the server, tx is what went out to it. Sampling them once a second gives an honest number
 * without asking the core anything.
 */
object TrafficMeter {
    private var lastRx = -1L
    private var lastTx = -1L
    private var lastAt = 0L
    private var downBps = 0.0
    private var upBps = 0.0

    fun reset() {
        lastRx = -1L
        lastTx = -1L
        lastAt = 0L
        downBps = 0.0
        upBps = 0.0
    }

    fun down(): String = format(downBps)
    fun up(): String = format(upBps)

    /** one sample; call it from the once-a-second tunnel tick */
    fun sample() {
        var rx = TrafficStats.getUidRxBytes(Process.myUid())
        var tx = TrafficStats.getUidTxBytes(Process.myUid())
        if (rx < 0 || tx < 0) {
            // a device that does not report per-uid counters still reports the totals
            rx = TrafficStats.getTotalRxBytes()
            tx = TrafficStats.getTotalTxBytes()
        }
        val now = SystemClock.elapsedRealtime()
        if (lastAt != 0L && now > lastAt && lastRx >= 0 && rx >= lastRx && tx >= lastTx) {
            val secs = (now - lastAt) / 1000.0
            downBps = (rx - lastRx) / secs
            upBps = (tx - lastTx) / secs
        }
        lastRx = rx
        lastTx = tx
        lastAt = now
    }

    fun format(v: Double): String = when {
        v >= 1_000_000 -> String.format(Locale.US, "%.1f MB/s", v / 1_000_000)
        v >= 1_000 -> String.format(Locale.US, "%.1f KB/s", v / 1_000)
        else -> String.format(Locale.US, "%.0f B/s", v)
    }
}
