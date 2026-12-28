package com.bat.v2

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import com.bat.v2.core.SubAutoUpdate
import com.bat.v2.core.Subs
import com.bat.v2.core.Subscription
import dev.dev7.lib.v2ray.utils.V2rayConstants
import java.util.Collections
import java.util.concurrent.Executors

/**
 * Fetches subscriptions and refreshes them on the schedule the user picked
 * ([Prefs.subAutoUpdateHours], default every 6 hours, Off = manual only).
 *
 * There is no WorkManager in this app and none is added for this: a Handler on
 * the main looper re-checks while the app process is alive (the UI is open, or
 * the VPN keeps the process around), and [start] checks again whenever the
 * process starts, i.e. when the app is opened. That needs no new permission.
 * It does NOT run while Android has killed the app process — nothing here
 * claims otherwise; a subscription that came due in the meantime is simply
 * updated on the next open. Deep sleep also pauses the Handler clock, so a
 * due update can land shortly after the phone wakes instead of on the minute.
 *
 * Automatic updates are silent: no toasts, failures only go to the log, and a
 * failed fetch keeps the old servers (and the old last-success time, so the
 * subscription stays due and is retried after a wait instead of in a loop).
 * Merging keeps ids, pins, favorites and list position of unchanged servers,
 * so the selected/connected server and a ping ranking survive an update.
 */
object SubUpdater {
    private val pool = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var store: Store
    private lateinit var appContext: Context
    private var started = false

    /** ids with an update in flight (manual or automatic) */
    val updatingIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    /** called on the main thread when an update starts/finishes, so a visible screen can redraw */
    @Volatile var onChanged: (() -> Unit)? = null

    /** a failed attempt waits this long before the automatic retry; manual Update is never held back */
    private const val AUTO_RETRY_MS = 30 * 60_000L

    /** re-check at least this often while alive, so clock changes and edits are picked up */
    private const val MAX_CHECK_DELAY_MS = 60 * 60_000L

    /** last attempt (manual or automatic) per subscription id; main thread only */
    private val lastAttemptById = mutableMapOf<String, Long>()

    private val tick = Runnable { checkDue() }

    /** call once from the Application, after Engine.install (Prefs needs it) */
    fun start(ctx: Context) {
        if (started) return
        started = true
        store = Store(ctx)
        appContext = ctx.applicationContext
        checkDue()   // app open / process start: update whatever is due, then keep the schedule
    }

    /** re-evaluate now: the interval changed, or a subscription was added/removed */
    fun reschedule() {
        if (!started) return
        main.removeCallbacks(tick)
        checkDue()
    }

    private fun checkDue() {
        if (!started) return
        val now = System.currentTimeMillis()
        val hours = Prefs.subAutoUpdateHours
        val subs = store.loadSubs()
        val eligible = SubAutoUpdate.due(subs, now, hours).filter {
            it.id !in updatingIds && now - (lastAttemptById[it.id] ?: 0L) >= AUTO_RETRY_MS
        }
        if (eligible.isNotEmpty()) update(eligible) { _, _ -> }   // silent: failures only reach the log
        scheduleNext(subs, now, hours)
    }

    private fun scheduleNext(subs: List<Subscription>, now: Long, hours: Int) {
        main.removeCallbacks(tick)
        if (hours == 0) return   // Off: nothing wakes up until the user changes the setting
        val nextAt = subs.mapNotNull { sb ->
            when {
                // due but waiting out the retry wait (or already updating: its
                // completion reschedules sooner than this)
                SubAutoUpdate.isDue(sb.updated, now, hours) -> (lastAttemptById[sb.id] ?: now) + AUTO_RETRY_MS
                else -> SubAutoUpdate.nextDue(sb.updated, now, hours)
            }
        }.minOrNull()
        val delay = if (nextAt == null) MAX_CHECK_DELAY_MS
            else (nextAt - now).coerceIn(60_000L, MAX_CHECK_DELAY_MS)
        main.postDelayed(tick, delay)
    }

    /**
     * Fetch and merge the given subscriptions on a background thread, one at a
     * time so manual and automatic updates cannot race each other. Returns
     * false when every one of them was already updating. A failure (network,
     * empty answer) keeps the old servers and the old last-success time.
     * [onDone] runs on the main thread with (servers received, failures).
     */
    fun update(subs: List<Subscription>, onDone: (Int, Int) -> Unit): Boolean {
        val todo = subs.filter { updatingIds.add(it.id) }
        if (todo.isEmpty()) return false
        val attemptAt = System.currentTimeMillis()
        todo.forEach { lastAttemptById[it.id] = attemptAt }
        main.post { onChanged?.invoke() }
        pool.execute {
            var count = 0
            var errors = 0
            for (sb in todo) {
                try {
                    val body = Net.fetch(sb.url, Guard.state == V2rayConstants.CONNECTION_STATES.CONNECTED)
                    val incoming = Subs.parse(body, sb.id)
                    if (incoming.isEmpty()) throw IllegalStateException("no servers in the answer")
                    store.update { Subs.merge(it, sb.id, incoming) }
                    val now = System.currentTimeMillis()
                    store.saveSubs(store.loadSubs().map { if (it.id == sb.id) it.copy(updated = now) else it })
                    count += incoming.size
                    AppLog.add("subscription ${sb.name}: ${incoming.size} servers")
                } catch (e: Exception) {
                    errors++
                    AppLog.add("subscription ${sb.name}: ${e.message ?: e.toString()}")
                } finally {
                    updatingIds.remove(sb.id)
                }
            }
            main.post {
                onChanged?.invoke()
                onDone(count, errors)
                reschedule()   // next due moved; a failure stays due, gated by the retry wait
                // the list that just landed has servers nobody has opened yet: read their certificates
                // now, a few at a time, so they are ready (and pinned) before the first connect
                if (count > 0 && ::appContext.isInitialized)
                    PinUpdater.pinMissing(appContext, store.load())
            }
        }
        return true
    }

    /** single-choice interval picker shared by Settings and the Subscriptions page */
    fun showIntervalPicker(activity: Activity, onPicked: () -> Unit) {
        val options = SubAutoUpdate.OPTIONS_HOURS
        AlertDialog.Builder(activity)
            .setTitle("Auto-update subscriptions")
            .setSingleChoiceItems(
                options.map { SubAutoUpdate.label(it) }.toTypedArray(),
                options.indexOf(Prefs.subAutoUpdateHours)
            ) { dialog, which ->
                Prefs.subAutoUpdateHours = options[which]
                dialog.dismiss()
                reschedule()   // a shorter interval can make subscriptions due right away
                onPicked()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
