package com.bat.v2

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.bat.v2.core.PinPolicy
import com.bat.v2.core.Server
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Reads the certificate of every server that still has no pin and saves it.
 *
 * A subscription update can bring in twenty servers at once. Before this, each of them stayed
 * "unverified" until the user opened it (a ping, a diagnose or a connect), so a fresh list looked
 * unfinished and the first connect of each server paid for the handshake. This runs after an update
 * instead: a few handshakes at a time, on a background pool, and the result is saved straight away.
 *
 * Nothing here touches the tunnel: reading a certificate opens its own connection, no traffic goes
 * through the proxy, and a failure only reaches the log — the server keeps working as it did before.
 */
object PinUpdater {
    /** a handful at a time: enough to finish a fresh list quickly without hammering the phone or the servers */
    private const val PARALLEL = 3

    private val pool = Executors.newFixedThreadPool(PARALLEL)
    private val main = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)

    /** called on the main thread when pins landed, so a visible list can redraw its badges */
    @Volatile var onChanged: (() -> Unit)? = null

    /** how many servers are still waiting for a pin */
    @Volatile var remaining: Int = 0
        private set

    /**
     * Pin every server in [list] that has no usable pin yet. Returns the number of servers it took on;
     * 0 when there was nothing to do or a run is already in flight (a second run would double the
     * handshakes for the same servers).
     */
    fun pinMissing(ctx: Context, list: List<Server>): Int {
        val todo = PinPolicy.pending(list)
        if (todo.isEmpty()) return 0
        if (!busy.compareAndSet(false, true)) return 0
        val store = Store(ctx.applicationContext)
        val left = AtomicInteger(todo.size)
        remaining = todo.size
        for (s in todo) pool.execute {
            try {
                val pinned = Engine.pinNow(s)
                if (pinned != null) {
                    store.upsert(pinned)
                    main.post { onChanged?.invoke() }
                }
            } catch (e: Exception) {
                // a server that cannot be reached keeps working as before; nothing is written for it
                AppLog.add("${s.name}: certificate not read: " + (e.message ?: e.toString()))
            } finally {
                remaining = left.decrementAndGet()
                if (remaining == 0) {
                    busy.set(false)
                    main.post { onChanged?.invoke() }
                }
            }
        }
        return todo.size
    }

    fun running(): Boolean = busy.get()
}
