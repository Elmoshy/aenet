package com.bat.v2

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.bat.v2.core.Server
import dev.dev7.lib.v2ray.utils.V2rayConfigs
import dev.dev7.lib.v2ray.utils.V2rayConstants
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Lives as long as the app process: tracks the tunnel state and speed, checks that traffic really flows and
 * restarts the selected server when it dies. There is no switching to another server: the server the user
 * picked is the server that connects.
 * Note: a restart from the background needs the VPN permission already granted (it is after the first connect).
 */
object Guard {
    private lateinit var app: Application
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    /** last measured delay per server id: ms, -1 failed, -2 measuring */
    val pings = ConcurrentHashMap<String, Long>()
    /** short reason per failed server, shown on the row instead of a bare fail */
    val pingErrors = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile var state: V2rayConstants.CONNECTION_STATES = V2rayConstants.CONNECTION_STATES.DISCONNECTED
    @Volatile var up = ""
    @Volatile var down = ""
    @Volatile var duration = ""
    /** 0 unknown, 1 traffic flows, -1 the running tunnel does not answer */
    @Volatile var health = 0
    @Volatile var currentId: String? = null
    @Volatile var userStopped = false

    /** called on the main thread whenever something above changed */
    @Volatile var onChange: (() -> Unit)? = null

    private var failures = 0
    private var checking = false
    private var checkGen = 0
    private var recovering = false
    private var seenNet: Network? = null
    private val recoveries = ArrayList<Long>()
    /** a recovery that had to wait because the phone had no network */
    private var waitingForNet = false
    /** when the speed readings last showed the tunnel moving bytes, and what they said last */
    private var trafficSeenAt = 0L
    private var lastDown = ""
    private var lastUp = ""

    // ---- single-flight control. A tunnel start or stop is one operation at a time, there is at most
    // one pending health check and at most one pending recovery, and a recovery never begins while a
    // start is still in flight. Without this, one drop could schedule several recoveries and each of
    // them tore the tunnel down again, which is the reconnect loop.
    private var startInFlight = false
    private var connectedAt = 0L
    private var lastRecoverAt = 0L
    private var backoffMs = 0L
    private var pendingCheck: Runnable? = null
    private var pendingRecover: Runnable? = null

    // timing rules live in ReconnectPolicy so they can be tested; see ReconnectPolicyTest
    private const val GRACE_MS = ReconnectPolicy.GRACE_MS
    private const val FAILURES_TO_RECOVER = ReconnectPolicy.FAILURES_TO_RECOVER
    private const val START_WATCHDOG_MS = ReconnectPolicy.START_WATCHDOG_MS

    fun install(a: Application) {
        app = a
        val filter = IntentFilter(V2rayConstants.V2RAY_SERVICE_STATICS_BROADCAST_INTENT)
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { onBroadcast(intent) }
        }
        if (Build.VERSION.SDK_INT >= 33) a.registerReceiver(r, filter, Context.RECEIVER_EXPORTED)
        else a.registerReceiver(r, filter)

        try {
            val cm = a.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            // this app is excluded from its own VPN, so its default network is the real one underneath
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    main.post {
                        val changed = seenNet != null && seenNet != network
                        seenNet = network
                        if (waitingForNet) {
                            waitingForNet = false
                            scheduleRecover("network is back", 2500)
                        } else if (changed) onNetworkChanged()
                    }
                }
            })
        } catch (e: Exception) { AppLog.add("network callback not available: " + e.message) }

        main.postDelayed(tick, ReconnectPolicy.PROBE_EVERY_MS)
    }

    // ------------------------------------------------------------------ state from the engine service
    private fun onBroadcast(intent: Intent) {
        val ex = intent.extras ?: return
        @Suppress("DEPRECATION")
        val st = ex.getSerializable(V2rayConstants.SERVICE_CONNECTION_STATE_BROADCAST_EXTRA) as? V2rayConstants.CONNECTION_STATES
        val prev = state
        if (st != null) {
            state = st
            // the engine library answers "not connected" to delay requests when its own copy of the state is stale
            V2rayConfigs.connectionState = st
        }
        // The engine's speed extras stay at "0.0 B/s" on Xray 1.8.23 (its stats query answers 0 for every
        // outbound), so the card read 0.0 B/s for the whole session. The uid's own socket counters are the
        // tunnel: the core's server socket belongs to this app. Prefer the engine's number if it ever
        // arrives, otherwise report what the tunnel actually moved in the last second.
        if (state == V2rayConstants.CONNECTION_STATES.CONNECTED) {
            TrafficMeter.sample()
            val engineDown = ex.getString(V2rayConstants.SERVICE_DOWNLOAD_SPEED_BROADCAST_EXTRA) ?: ""
            val engineUp = ex.getString(V2rayConstants.SERVICE_UPLOAD_SPEED_BROADCAST_EXTRA) ?: ""
            down = if (engineDown.isNotBlank() && !engineDown.startsWith("0")) engineDown else TrafficMeter.down()
            up = if (engineUp.isNotBlank() && !engineUp.startsWith("0")) engineUp else TrafficMeter.up()
        } else {
            down = ""
            up = ""
            TrafficMeter.reset()
        }
        // the service reports a formatted speed once a second; a value that changes and is not zero is
        // the only honest sign that the tunnel is carrying the user's traffic right now
        val moving = (down != lastDown && down.isNotBlank() && !down.startsWith("0")) ||
            (up != lastUp && up.isNotBlank() && !up.startsWith("0"))
        lastDown = down
        lastUp = up
        if (moving) trafficSeenAt = System.currentTimeMillis()
        duration = ex.getString(V2rayConstants.SERVICE_DURATION_BROADCAST_EXTRA) ?: ""
        if (state == V2rayConstants.CONNECTION_STATES.CONNECTED && prev != V2rayConstants.CONNECTION_STATES.CONNECTED) {
            failures = 0; health = 0; waitingForNet = false
            startInFlight = false
            connectedAt = System.currentTimeMillis()
            backoffMs = 0
            TrafficMeter.reset()
            cancelPendingRecover()
            KeepService.start(app)
            scheduleCheck(4000, "after connect")
        }
        if (state == V2rayConstants.CONNECTION_STATES.DISCONNECTED) {
            health = 0; failures = 0
            startInFlight = false
            if (userStopped || !Prefs.autoReconnect) KeepService.stop(app)
            // Recover only an unexpected drop from an established connection. A user stop
            // sets userStopped before calling Engine.stop and therefore is never restarted.
            if (prev == V2rayConstants.CONNECTION_STATES.CONNECTED && !userStopped && !recovering) {
                // give another VPN app a moment to show up before deciding this was a drop
                scheduleRecover("unexpected disconnect", 1500)
            }
        }
        onChange?.invoke()
    }

    private val tick = object : Runnable {
        override fun run() {
            try {
                if (state == V2rayConstants.CONNECTION_STATES.CONNECTED) { check("periodic"); Engine.trimLogIfBig() }
            } catch (e: Exception) { /* keep ticking */ }
            main.postDelayed(this, ReconnectPolicy.PROBE_EVERY_MS)
        }
    }

    private fun onNetworkChanged() {
        if (state != V2rayConstants.CONNECTION_STATES.CONNECTED) return
        if (recovering || startInFlight) return
        // right after a connect the change is the VPN interface itself coming up, not a real drop
        if (System.currentTimeMillis() - connectedAt < GRACE_MS) return
        // the Windows build has no network handler at all: it lets the next scheduled probe decide, so a
        // Wi-Fi to mobile switch never tears down a tunnel that is about to work again on its own
        AppLog.add("network changed, waiting for the next check")
    }

    /** one pending health check at a time: a newer request replaces the older one */
    private fun scheduleCheck(delayMs: Long, reason: String) {
        pendingCheck?.let { main.removeCallbacks(it) }
        val r = Runnable { pendingCheck = null; check(reason) }
        pendingCheck = r
        main.postDelayed(r, delayMs)
    }

    private fun cancelPendingCheck() {
        pendingCheck?.let { main.removeCallbacks(it) }
        pendingCheck = null
    }

    /** one pending recovery at a time: a drop that is already being handled is not handled twice */
    private fun scheduleRecover(reason: String, delayMs: Long) {
        pendingRecover?.let { main.removeCallbacks(it) }
        val r = Runnable { pendingRecover = null; recoverUnlessYielded(reason) }
        pendingRecover = r
        main.postDelayed(r, delayMs)
    }

    private fun cancelPendingRecover() {
        pendingRecover?.let { main.removeCallbacks(it) }
        pendingRecover = null
    }

    /** the screen starts a tunnel by hand: hold the guard off until that start settles */
    fun manualStart() {
        startInFlight = true
        connectedAt = 0
        failures = 0
        health = 0
        cancelPendingRecover()
        cancelPendingCheck()
        main.postDelayed({ if (startInFlight && state != V2rayConstants.CONNECTION_STATES.CONNECTED) startInFlight = false }, START_WATCHDOG_MS)
    }

    /** a hand-started tunnel never came up: let the guard look at it again */
    fun startFailed() {
        startInFlight = false
    }

    /** the user asked to stop: nothing may restart it */
    fun manualStop() {
        userStopped = true
        startInFlight = false
        cancelPendingRecover()
        cancelPendingCheck()
    }

    // ------------------------------------------------------------------ health check (main thread)
    private fun check(reason: String) {
        if (state != V2rayConstants.CONNECTION_STATES.CONNECTED || recovering || checking || startInFlight) return
        val now = System.currentTimeMillis()
        val sinceConnect = now - connectedAt
        if (!ReconnectPolicy.probeCounts(connectedAt, now)) {
            // the tunnel is still warming up; judge it after the grace period instead of failing it now
            scheduleCheck(GRACE_MS - sinceConnect + 500, reason)
            return
        }
        checking = true
        val gen = ++checkGen
        main.postDelayed({ if (checking && checkGen == gen) { checking = false; onResult(-1, reason) } }, 15_000)
        try {
            Engine.connectedDelay { d -> main.post { if (checking && checkGen == gen) { checking = false; onResult(d, reason) } } }
        } catch (e: Exception) { checking = false }
    }

    private fun onResult(d: Long, reason: String) {
        if (d > 0) {
            failures = 0; health = 1; backoffMs = 0
            currentId?.let { pings[it] = d }
        } else if (ReconnectPolicy.busyEnough(trafficSeenAt, System.currentTimeMillis())) {
            // bytes are still moving: the probe was starved, not the tunnel. Restarting here is exactly
            // what used to end a speed test, so the failure is not counted and the probe comes back later
            failures = 0
            health = 0
            AppLog.add("health check late ($reason) while traffic flows, not restarting")
            scheduleCheck(ReconnectPolicy.TRAFFIC_GRACE_MS, "busy")
        } else {
            failures++; health = -1
            AppLog.add("health check failed ($reason) #$failures")
            if (failures >= FAILURES_TO_RECOVER) recover(reason)
            else scheduleCheck(ReconnectPolicy.RECHECK_MS, "recheck after one failed probe")
        }
        onChange?.invoke()
    }

    // ------------------------------------------------------------------ recovery
    /** Android has one VPN slot. If our tunnel went down and another app now owns the slot (NetMod, a company VPN...) we step aside instead of taking it back. */
    @Suppress("DEPRECATION")
    private fun otherVpnActive(): Boolean = try {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.allNetworks.any { n -> cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    } catch (e: Exception) { false }

    @Suppress("DEPRECATION")
    private fun online(): Boolean = try {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.allNetworks.any { n -> cm.getNetworkCapabilities(n)?.let {
            it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } == true }
    } catch (e: Exception) { true }

    private fun recoverUnlessYielded(reason: String) {
        if (userStopped || recovering) return
        if (state == V2rayConstants.CONNECTION_STATES.DISCONNECTED && otherVpnActive()) {
            AppLog.add("another VPN app took over: staying off until you press power")
            userStopped = true       // the power button clears this
            KeepService.stop(app)
            onChange?.invoke()
            return
        }
        recover(reason)
    }

    private fun recover(reason: String) {
        if (recovering || userStopped) return
        // a start is still settling: try again once it has had its watchdog window, never alongside it
        if (startInFlight) { scheduleRecover(reason, START_WATCHDOG_MS); return }
        // nothing to fix: the tunnel is up and its last probe did not fail
        if (state == V2rayConstants.CONNECTION_STATES.CONNECTED && health >= 0) return
        if (!Prefs.autoReconnect) { AppLog.add("tunnel looks dead, auto reconnect is off"); return }
        if (!online()) { waitingForNet = true; AppLog.add("no network, waiting for it to return"); return }
        val now = System.currentTimeMillis()
        // Two recoveries in quick succession are the same drop seen twice: each one tears the tunnel
        // down and cuts the connection, so the second is folded into the first.
        val wait = ReconnectPolicy.waitBeforeRecovery(lastRecoverAt, now)
        if (wait >= 0) { scheduleRecover(reason, wait); return }
        recoveries.removeAll { now - it > 10 * 60_000 }
        if (recoveries.size >= 4 && !Prefs.keepAlive) {
            AppLog.add("too many recoveries in 10 minutes, waiting before the next try")
            scheduleRecover(reason, ReconnectPolicy.MAX_BACKOFF_MS)
            return
        }
        lastRecoverAt = now
        backoffMs = ReconnectPolicy.nextBackoff(backoffMs)
        // "Never give up" promises one try a minute, so keep that ceiling when it is on
        if (Prefs.keepAlive) backoffMs = minOf(backoffMs, 60_000L)
        recoveries.add(now)
        recovering = true
        cancelPendingCheck()
        val store = Store(app)
        worker.execute {
            try {
                val cur = currentId?.let { store.get(it) } ?: store.selectedId?.let { store.get(it) } ?: store.load().firstOrNull()
                if (cur == null) return@execute
                AppLog.add("recovering ($reason): restarting ${cur.name}")
                toast("Reconnecting...")
                stopAndWait()
                if (userStopped) return@execute
                Thread.sleep(1_500)      // let the old VPN service finish closing
                if (userStopped) return@execute
                // exactly one start per attempt. The old code started a second time when the first
                // one had not reported CONNECTED within the wait, which tore down a tunnel that was
                // still coming up.
                when (tryStart(store, cur, true)) {
                    StartResult.CONNECTED -> Unit
                    StartResult.NOT_STARTED -> if (!userStopped) {
                        AppLog.add("no server passed the test, starting ${cur.name} anyway")
                        if (tryStart(store, cur, false) != StartResult.CONNECTED)
                            AppLog.add("${cur.name} did not come up")
                    }
                    StartResult.STARTED_NOT_CONNECTED ->
                        AppLog.add("${cur.name} is still coming up, not starting it a second time")
                }
            } catch (e: Exception) {
                AppLog.add("recovery failed: " + (e.message ?: e.toString()))
            } finally {
                main.post {
                    recovering = false
                    failures = 0
                    // a failed attempt waits for the backoff instead of starting again straight away
                    if (state != V2rayConstants.CONNECTION_STATES.CONNECTED && !userStopped)
                        scheduleRecover("retry after a failed attempt", backoffMs)
                    onChange?.invoke()
                }
            }
        }
    }

    private enum class StartResult { CONNECTED, STARTED_NOT_CONNECTED, NOT_STARTED }

    /** @param requireOk only start when the test passes */
    /**
     * The Windows build's compatibility ladder for a TLS server that will not come up: first the same
     * server with alpn http/1.1 only, then without the uTLS fingerprint. Level 0 is the server as stored.
     */
    @Volatile private var compatLevel = 0
    fun resetCompat() { compatLevel = 0 }

    private fun compatServer(s: Server): Server = when {
        s.security != "tls" || compatLevel <= 0 -> s
        compatLevel >= 2 -> s.copy(alpn = "http/1.1", fp = "")
        else -> s.copy(alpn = "http/1.1")
    }

    private fun tryStart(store: Store, s: Server, requireOk: Boolean): StartResult {
        val target = compatServer(s)
        if (compatLevel > 0) AppLog.add("${s.name}: trying compatible TLS level $compatLevel of 2")
        val r = try { Engine.prepare(target) } catch (e: Exception) { AppLog.add("${s.name}: ${e.message}"); return StartResult.NOT_STARTED }
        if (r.pinned) store.upsert(r.server)
        pings[r.server.id] = if (r.error == null) r.delay else -1L
        if (requireOk && r.error != null) return StartResult.NOT_STARTED
        startInFlight = true
        try { Engine.startBackground(r.server, r.config) } catch (e: Exception) {
            AppLog.add("background start was refused: " + (e.message ?: e.toString()))
            startInFlight = false
            return StartResult.NOT_STARTED
        }
        return if (waitFor(V2rayConstants.CONNECTION_STATES.CONNECTED, 12_000)) {
            compatLevel = 0
            StartResult.CONNECTED
        } else {
            // one step up the ladder for the next attempt, so a server that only speaks http/1.1 (or
            // refuses a uTLS fingerprint) still connects instead of being reported as dead for ever
            if (s.security == "tls" && compatLevel < 2) {
                compatLevel++
                AppLog.add("${s.name}: escalating to compatible TLS level $compatLevel of 2")
            }
            StartResult.STARTED_NOT_CONNECTED
        }
    }

    private fun stopAndWait() {
        if (state == V2rayConstants.CONNECTION_STATES.DISCONNECTED) return
        startInFlight = false
        cancelPendingCheck()
        main.post { Engine.stop(app) }
        waitFor(V2rayConstants.CONNECTION_STATES.DISCONNECTED, 6_000)
    }

    private fun waitFor(target: V2rayConstants.CONNECTION_STATES, ms: Long): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (state == target) return true
            try { Thread.sleep(200) } catch (e: InterruptedException) { return false }
        }
        return state == target
    }

    private fun toast(m: String) = main.post { Toast.makeText(app, m, Toast.LENGTH_LONG).show() }
}
