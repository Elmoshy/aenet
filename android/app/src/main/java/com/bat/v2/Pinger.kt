package com.bat.v2

import android.os.Handler
import android.os.Looper
import com.bat.v2.core.Server
import java.util.Collections
import java.util.concurrent.Executors

/**
 * Ping measurements live outside the activity. Rotating the screen in the middle of a ping-all used to
 * shut the pool down and drop the runOnUiThread that cleared the id, so rows stayed on "···" with a ping
 * button that did nothing until the app was closed. Here the in-flight set and the results belong to the
 * app: a measurement survives the screen going away, the result lands in [Guard.pings], and a screen that
 * comes back later already shows it.
 */
object Pinger {
    /** NetMod's ceiling: three tests per core */
    private val PARALLEL = (Runtime.getRuntime().availableProcessors() * 3).coerceAtLeast(3)
    private val pool = Executors.newFixedThreadPool(PARALLEL)
    private val ids = Collections.synchronizedSet(mutableSetOf<String>())
    private val main = Handler(Looper.getMainLooper())

    /** set by the visible screen, cleared when it goes away; the measurement is kept either way */
    @Volatile var onUpdate: ((Server, Long, String?) -> Unit)? = null

    fun pinging(): Boolean = ids.isNotEmpty()

    fun isPinging(id: String): Boolean = ids.contains(id)

    /** false when this server is already being measured */
    /** NetMod's vocabulary: timeout, invalid, error — nothing else reaches the row */
    private fun wordFor(err: String?): String {
        val m = (err ?: "").lowercase()
        return when {
            m.contains("timeout") || m.contains("timed out") -> "timeout"
            m.contains("invalid") || m.contains("unsupported") || m.contains("unknown") ||
                m.contains("config") || m.contains("json") || m.contains("missing") ||
                m.contains("parse") -> "invalid"
            else -> "error"
        }
    }

    fun ping(s: Server): Boolean {
        if (!ids.add(s.id)) return false
        Guard.pings[s.id] = -2L
        pool.execute {
            var d = -1L
            var err: String? = null
            try {
                d = Engine.realDelay(s)
                AppLog.add("real delay " + s.name + ": " + d + " ms (HTTP 204)")
            } catch (t: Throwable) {
                err = t.message ?: t.toString()
            } finally {
                // the result and the id are cleared here, never in the UI callback: a screen that went
                // away must not be able to leave a row stuck on "···"
                Guard.pings[s.id] = d
                if (err == null) Guard.pingErrors.remove(s.id)
                else {
                    // NetMod's three words, so the row says what happened instead of a bare "fail"
                    val word = wordFor(err)
                    Guard.pingErrors[s.id] = word
                    AppLog.add("real delay " + s.name + ": " + word + " (" + err + ")")
                }
                ids.remove(s.id)
                val cb = onUpdate
                if (cb != null) main.post { cb(s, d, err) }
            }
        }
        return true
    }
}
