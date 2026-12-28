package com.bat.v2

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.provider.Settings
import android.app.ProgressDialog
import androidx.core.content.FileProvider
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.Animation
import android.view.animation.LinearInterpolator
import android.view.animation.RotateAnimation
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bat.v2.core.Diagnose
import com.bat.v2.core.LinkBuilder
import com.bat.v2.core.LinkParser
import com.bat.v2.core.Server
import com.bat.v2.core.SubAutoUpdate
import com.bat.v2.core.Subscription
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.dev7.lib.v2ray.utils.V2rayConstants
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var store: Store
    private val servers = mutableListOf<Server>()
    /** what the list shows right now (all servers, or favorites only) */
    private val visible = mutableListOf<Server>()
    private lateinit var adapter: ServerAdapter
    private lateinit var rv: RecyclerView
    private var scrollToTopAfterPing = false

    private lateinit var tvStatus: TextView
    private lateinit var tvSub: TextView
    private lateinit var tvError: TextView
    private lateinit var imgPower: ImageView
    private lateinit var imgPowerRing: ImageView
    private var ringRunning = false

    private var connecting = false
    private var connectAttempt = 0

    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    /** the blurred backdrop of the connect card: one capture in flight, and the height it was taken at */
    private var glassPending = false
    private var glassHeight = 0
    /** how long a start may stay below CONNECTED before the screen stops waiting for it */
    private val connectTimeoutMs = 25_000L
    private var listSig = Int.MIN_VALUE

    // bottom navigation: 0 servers, 1 subscriptions, 2 diagnose, 3 settings
    private var tab = 0
    private var favOnly = false
    private var diagRunning = false
    private var diagSteps: List<Diagnose.Step> = emptyList()
    private var diagVerdict: String? = null
    private var diagForId: String? = null

    private val editLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { reload() }

    private val filePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            try {
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText().take(1_000_000) }
                importText(text ?: "")
            } catch (e: Exception) { toast("cannot read file") }
        }
    }

    private val qrLauncher = registerForActivityResult(ScanContract()) { r ->
        if (r.contents != null) importText(r.contents)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = Store(this)
        Engine.init(this)

        tvStatus = findViewById(R.id.tvStatus)
        tvSub = findViewById(R.id.tvSub)
        tvError = findViewById(R.id.tvError)
        imgPower = findViewById(R.id.imgPower)
        imgPowerRing = findViewById(R.id.imgPowerRing)
        tab = savedInstanceState?.getInt("tab", 0) ?: 0
        favOnly = savedInstanceState?.getBoolean("favOnly", false) ?: false
        // a rotation keeps the connect in flight only while the engine still reports CONNECTING
        connecting = savedInstanceState?.getBoolean("connecting", false) == true &&
            Guard.state == V2rayConstants.CONNECTION_STATES.CONNECTING

        // the stored order is the display order: a ping sort saves its ranking there
        servers.addAll(store.load())
        adapter = ServerAdapter(visible, { store.selectedId },
            { if (Guard.state == V2rayConstants.CONNECTION_STATES.CONNECTED) Guard.currentId else null },
            Guard.pings, Guard.pingErrors,
            onSelect = { store.selectedId = it.id; adapter.notifyDataSetChanged(); render() },
            onPing = { pingOne(it) },
            onShare = { shareServer(it) },
            onEdit = { openEdit(it.id) },
            onDelete = { confirmDelete(it) },
            onFavorite = { s ->
                // favorite is a marker and a filter; starring does not reorder the
                // list, so it never undoes a ping ranking
                s.favorite = !s.favorite
                store.save(servers)
                refreshList()
            })
        rv = findViewById(R.id.rv)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter
        // the card sits on a blurred copy of the list, so that copy is retaken when the list settles
        rv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(view: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_IDLE) applyGlass()
            }
        })

        findViewById<View>(R.id.btnPower).setOnClickListener { onPower() }
        findViewById<android.widget.EditText>(R.id.etSearch).addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = refreshList()
        })
        findViewById<View>(R.id.chipProtocol).setOnClickListener { pickProtocol() }
        findViewById<View>(R.id.chipSort).setOnClickListener { pingAll() }
        findViewById<View>(R.id.btnMenu).setOnClickListener { showDrawer() }
        findViewById<View>(R.id.btnAdd).setOnClickListener { showAddMenu() }
        findViewById<View>(R.id.btnPing).setOnClickListener { pingAll() }
        findViewById<View>(R.id.btnDevil).setOnClickListener { quickBest() }
        findViewById<View>(R.id.btnMore).setOnClickListener { showMore(it) }
        findViewById<View>(R.id.filterAll).setOnClickListener { setFilter(false) }
        findViewById<View>(R.id.filterFav).setOnClickListener { setFilter(true) }
        findViewById<View>(R.id.navServers).setOnClickListener { showTab(0) }
        findViewById<View>(R.id.navSubs).setOnClickListener { showTab(1) }
        findViewById<View>(R.id.navDiag).setOnClickListener { showTab(2) }
        findViewById<View>(R.id.navSettings).setOnClickListener { showTab(3) }
        findViewById<View>(R.id.btnAddSub).setOnClickListener { addSubscription() }
        findViewById<View>(R.id.btnUpdateSubs).setOnClickListener { updateSubs(null, silent = false) }
        findViewById<View>(R.id.btnDiagRun).setOnClickListener { runDiagnose() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (tab != 0) showTab(0) else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)

        // due subscriptions refresh themselves: SubUpdater checked at process
        // start and re-checks on resume, on the interval from Settings
        refreshList()
        showTab(tab)
        render()
        // after the first layout pass: the backdrop copy needs the card's measured height
        findViewById<View>(R.id.connectCard).post { applyGlass() }
        checkForUpdates(manual = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
        outState.putBoolean("favOnly", favOnly)
        outState.putBoolean("connecting", connecting)
    }

    override fun onResume() {
        super.onResume()
        Guard.onChange = { runOnUiThread { render() } }
        // coming back to the screen is a fresh start: a one-tap run that died with the old screen
        // must not keep the button out
        devilBusy = false
        // a measurement that finished while another screen was in front lands here
        Pinger.onUpdate = { s, d, err -> onPingDone(s, d, err) }
        // certificates read in the background after a subscription update land in servers.json
        PinUpdater.onChanged = { if (!isDestroyed) { reload() } }
        if (!Pinger.pinging()) refreshList()
        // an automatic update may start/finish while this screen is visible
        SubUpdater.onChanged = {
            if (!isDestroyed) {
                reload()   // also redraws the subscriptions page when it is showing
                if (tab == 3) buildSettings()
            }
        }
        // coming back to the app counts as opening it: update what is due
        SubUpdater.reschedule()
        // settings may have changed on the full settings screen
        if (tab == 3) buildSettings()
        if (tab == 1) refreshSubsPage()
        render()
        continuePendingInstall()
    }

    override fun onPause() {
        Guard.onChange = null
        Pinger.onUpdate = null
        PinUpdater.onChanged = null
        SubUpdater.onChanged = null
        super.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
    }

    // ---------------------------------------------------------------- glass card
    /**
     * The connect card is translucent, so the rows behind it would otherwise show through it crisply and
     * it would read as a block lying on the list. On API 31+ a copy of the list, blurred with a
     * RenderEffect, is put behind the card content; below 31 there is no blur to be had, so the card
     * swaps to its solid fill instead. The copy is taken when the list settles and when the card changes
     * height: a still, blurred frame is what glass looks like, and capturing every scrolled frame would
     * cost more than the effect is worth.
     */
    private fun applyGlass() {
        val card = findViewById<android.widget.FrameLayout>(R.id.connectCard)
        val img = findViewById<ImageView>(R.id.imgGlassBackdrop)
        // The card is opaque now. At 90% plus a blur the server names scrolling underneath still read as
        // text, which is exactly what the user kept seeing, so nothing is drawn behind the card any more:
        // no backdrop copy, no blur, no extra layer to composite on every scroll frame.
        img.visibility = View.GONE
        card.setBackgroundResource(R.drawable.bg_card_gray)
        glassHeight = card.height
    }

    // ---------------------------------------------------------------- state
    private fun selected(): Server? =
        servers.firstOrNull { it.id == store.selectedId } ?: servers.firstOrNull()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /**
     * Certificate state chip. On the connection panel it is the compact badge
     * ("U·A" for Unverified Allowed), tucked under the ping while connected
     * and centred while there is no ping row; in Diagnostics it keeps the
     * long wording. Either way the contentDescription spells the state out
     * in full. Display only — an unverified certificate still always passes.
     */
    private fun bindCertChip(chipId: Int, iconId: Int, textId: Int, s: Server?,
                             compact: Boolean, underPing: Boolean = false) {
        val chip = findViewById<View>(chipId)
        if (s == null) { chip.visibility = View.GONE; return }
        val cert = CertUi.of(s)
        chip.visibility = View.VISIBLE
        chip.setBackgroundResource(cert.bgRes)
        chip.contentDescription = cert.description
        if (compact) (chip.layoutParams as? LinearLayout.LayoutParams)?.gravity =
            if (underPing) Gravity.END else Gravity.CENTER_HORIZONTAL
        findViewById<ImageView>(iconId).apply {
            setImageResource(cert.iconRes); setColorFilter(getColor(cert.colorRes))
        }
        findViewById<TextView>(textId).apply {
            text = if (compact) cert.badge else cert.long
            setTextColor(getColor(cert.colorRes))
        }
    }

    private fun render() {
        val s = selected()
        val st = Guard.state
        val white = getColor(R.color.white)
        val grey = getColor(R.color.grey)
        val connected = st == V2rayConstants.CONNECTION_STATES.CONNECTED
        val busy = st == V2rayConstants.CONNECTION_STATES.CONNECTING || connecting
        // the dot next to the state: green connected, white while it comes up, grey off
        findViewById<ImageView>(R.id.imgStatusDot).backgroundTintList = ColorStateList.valueOf(
            getColor(when {
                connected -> if (Guard.health == -1) R.color.warn else R.color.ok
                busy -> R.color.white
                else -> R.color.faint
            }))
        when {
            connected -> {
                connecting = false
                val bad = Guard.health == -1
                tvStatus.text = if (bad) "Connected (no response)" else "Connected"
                tvStatus.setTextColor(if (bad) getColor(R.color.warn) else getColor(R.color.ok))
                // solid green disc while connected, black glyph on it
                imgPower.setColorFilter(getColor(R.color.bg))
            }
            busy -> {
                tvStatus.text = "Connecting…"; tvStatus.setTextColor(white); imgPower.setColorFilter(white)
            }
            else -> {
                tvStatus.text = "Disconnected"; tvStatus.setTextColor(grey); imgPower.setColorFilter(grey)
            }
        }
        findViewById<TextView>(R.id.tvPowerLabel).apply {
            text = if (connected) "Disconnect" else if (busy) "Cancel" else "Connect"
            setTextColor(getColor(if (connected) R.color.bg else R.color.white))
        }
        findViewById<View>(R.id.btnPower).apply {
            setBackgroundResource(when {
                connected -> R.drawable.bg_power_on      // green
                busy -> R.drawable.bg_power_busy          // white ring + spinning arc
                else -> R.drawable.bg_power               // plain dark ring
            })
            contentDescription = if (connected || busy) "Disconnect" else "Connect"
        }
        // spinning arc around the power button while connecting
        if (busy && !connected) {
            imgPowerRing.visibility = View.VISIBLE
            if (!ringRunning) {
                ringRunning = true
                imgPowerRing.startAnimation(RotateAnimation(0f, 360f,
                    Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f).apply {
                    duration = 900; repeatCount = Animation.INFINITE; interpolator = LinearInterpolator()
                })
            }
        } else {
            ringRunning = false
            imgPowerRing.clearAnimation()
            imgPowerRing.visibility = View.GONE
        }
        val p = s?.let { Guard.pings[it.id] }
        // one short line: the card is narrow, the rows below carry the details
        tvSub.text = when {
            s == null -> "No server selected. Tap + to bring one in."
            busy -> ServerBadge.displayName(s.name)
            else -> ServerBadge.displayName(s.name) + " · " + s.protocol.uppercase() + " · " + s.network + "/" + s.security
        }
        val metrics = findViewById<View>(R.id.metricsRow)
        if (connected && System.currentTimeMillis() - tunnelPingAt > 60_000L) {
            tunnelPingAt = System.currentTimeMillis()
            TunnelPing.measure(reason = "the minute while connected") { if (!isDestroyed) render() }
        }
        if (connected) {
            metrics.visibility = View.VISIBLE
            findViewById<TextView>(R.id.tvDown).text = "↓ " + Guard.down.ifBlank { "—" }
            findViewById<TextView>(R.id.tvUp).text = "↑ " + Guard.up.ifBlank { "—" }
            findViewById<TextView>(R.id.tvDuration).text = Guard.duration.ifBlank { "—" }
            findViewById<TextView>(R.id.tvPingMetric).apply {
                // the card carries the honest number: a request through the tunnel, to the far end and back.
                // The TCP handshake the list shows is a different measurement and lives in the rows.
                val real = TunnelPing.medianMs
                text = when {
                    real > 0 -> "$real ms"
                    real == -2L -> "···"
                    else -> "— ms"
                }
                setTextColor(getColor(if (real > 0) R.color.ok else R.color.grey))
                contentDescription = if (real > 0) "round trip through the tunnel, median of ten requests. Tap to measure again"
                                      else "measuring through the tunnel"
                setOnClickListener {
                    if (Guard.state == V2rayConstants.CONNECTION_STATES.CONNECTED) {
                        toast("Measuring through the tunnel...")
                        tunnelPingAt = System.currentTimeMillis()
                        TunnelPing.measure(reason = "tapped on the card") { if (!isDestroyed) render() }
                    }
                }
            }
        } else metrics.visibility = View.GONE
        if (tab == 2) renderDiagHeader(s)
        // redraw the list only when something it shows changed (this function also runs every second for the metrics)
        val sig = Guard.pings.hashCode() * 31 + (store.selectedId?.hashCode() ?: 0) + servers.size * 7 +
            (Guard.currentId?.hashCode() ?: 0) + st.ordinal * 131 + if (Prefs.autoPin) 1 else 0
        if (sig != listSig) { listSig = sig; adapter.notifyDataSetChanged() }
        val cardH = findViewById<android.widget.FrameLayout>(R.id.connectCard).height
        if (cardH > 0 && cardH != glassHeight) applyGlass()
    }

    // ---------------------------------------------------------------- navigation
    private fun showTab(t: Int) {
        tab = t
        findViewById<View>(R.id.pageServers).visibility = if (t == 0) View.VISIBLE else View.GONE
        findViewById<View>(R.id.pageSubs).visibility = if (t == 1) View.VISIBLE else View.GONE
        findViewById<View>(R.id.pageDiag).visibility = if (t == 2) View.VISIBLE else View.GONE
        findViewById<View>(R.id.pageSettings).visibility = if (t == 3) View.VISIBLE else View.GONE
        val navs = listOf(
            Triple(R.id.navServersIcon, R.id.navServersText, 0),
            Triple(R.id.navSubsIcon, R.id.navSubsText, 1),
            Triple(R.id.navDiagIcon, R.id.navDiagText, 2),
            Triple(R.id.navSettingsIcon, R.id.navSettingsText, 3)
        )
        for ((iconId, textId, i) in navs) {
            val c = getColor(if (i == t) R.color.white else R.color.grey)
            findViewById<ImageView>(iconId).setColorFilter(c)
            findViewById<TextView>(textId).setTextColor(c)
        }
        when (t) {
            1 -> refreshSubsPage()
            2 -> renderDiag()
            3 -> buildSettings()
        }
        render()
    }

    private fun setFilter(fav: Boolean) {
        if (favOnly == fav) return
        favOnly = fav
        refreshList()
    }

    /** rebuild the visible list (filter), the count, the filter pill and the empty state */
    private var protocolFilter = ""

    private fun pickProtocol() {
        val values = listOf("", "vless", "vmess", "trojan", "ss")
        val names = arrayOf("All protocols", "VLESS", "VMess", "Trojan", "Shadowsocks")
        AlertDialog.Builder(this).setItems(names) { _, i ->
            protocolFilter = values[i]
            findViewById<TextView>(R.id.chipProtocol).text = names[i] + " ▾"
            refreshList()
        }.show()
    }

    private fun refreshList() {
        visible.clear()
        val q = findViewById<android.widget.EditText>(R.id.etSearch).text.toString().trim()
        visible.addAll(servers.filter { s ->
            (!favOnly || s.favorite) && (protocolFilter.isEmpty() || s.protocol == protocolFilter) && (q.isEmpty() ||
                listOf(s.name, s.address, s.protocol.toString()).any { it.contains(q, ignoreCase = true) })
        })
        listSig = Int.MIN_VALUE
        adapter.notifyDataSetChanged()
        findViewById<TextView>(R.id.tvCount).text = servers.size.toString()
        findViewById<TextView>(R.id.filterAll).apply {
            setBackgroundResource(if (favOnly) 0 else R.drawable.bg_filter_on)
            setTextColor(getColor(if (favOnly) R.color.grey else R.color.bg))
        }
        findViewById<TextView>(R.id.filterFav).apply {
            setBackgroundResource(if (favOnly) R.drawable.bg_filter_on else 0)
            setTextColor(getColor(if (favOnly) R.color.bg else R.color.grey))
        }
        findViewById<TextView>(R.id.tvEmpty).apply {
            visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
            text = when {
                servers.isEmpty() -> "No servers here yet.\nTap + to bring one in."
                q.isNotEmpty() || protocolFilter.isNotEmpty() -> "Nothing matches."
                favOnly -> "No favorites yet.\nTap the star on a server to keep it here."
                else -> ""
            }
        }
        autoPingIfNeeded()
    }

    /** the server set already measured on this screen, so a redraw does not restart the pings */
    private var autoPingedSet = ""

    /**
     * The list used to sit on "- ms" until the user found the ping button: nothing measured the servers
     * when the list loaded, so every row showed no number even while connected. Measure the servers that
     * have no result yet, once per server set, without moving the list or showing an error.
     */
    private fun autoPingIfNeeded() {
        if (servers.isEmpty()) return
        val sig = servers.joinToString(",") { it.id }
        if (sig == autoPingedSet) return
        autoPingedSet = sig
        // each measurement brings up a core of its own, so a load starts a few and leaves the rest for
        // the ping button instead of starting twenty cores on a phone
        servers.toList().filter { Guard.pings[it.id] == null }.take(6).forEach { Pinger.ping(it) }
    }

    private fun showError(msg: String?) {
        tvError.visibility = if (msg.isNullOrBlank()) View.GONE else View.VISIBLE
        tvError.text = msg ?: ""
    }

    private fun reload() {
        // keep the stored (possibly ping-sorted) order; favorites do not regroup here
        servers.clear(); servers.addAll(store.load())
        refreshList()     // names or fields may have changed even when the count did not
        if (tab == 1) refreshSubsPage()
        render()
    }

    // ---------------------------------------------------------------- power
    private fun onPower() {
        // Cancel an in-flight preparation instead of allowing a second start to race it.
        if (connecting && Guard.state == V2rayConstants.CONNECTION_STATES.DISCONNECTED) {
            connectAttempt++
            connecting = false
            Guard.manualStop()          // also drops any recovery the guard had queued
            Engine.stop(this)
            render()
            return
        }
        if (Guard.state != V2rayConstants.CONNECTION_STATES.DISCONNECTED) {
            Guard.manualStop()
            Engine.stop(this); connecting = false; render(); return
        }
        val s = selected() ?: run { toast("Add a server first"); return }
        showError(null)
        Guard.userStopped = false
        connecting = true
        TunnelPing.reset()
        tunnelPingAt = 0L
        val attempt = ++connectAttempt
        render()
        pool.execute {
            val r = try { Engine.prepare(s) } catch (e: Exception) {
                runOnUiThread { if (!isDestroyed && attempt == connectAttempt) { connecting = false; showError(e.message ?: e.toString()); render() } }
                return@execute
            }
            runOnUiThread {
                if (isDestroyed || attempt != connectAttempt || !connecting) return@runOnUiThread
                Guard.pings[r.server.id] = if (r.error == null) r.delay else -1L
                if (r.pinned) { store.upsert(r.server); reload() }
                showError(r.error)
                try {
                    Guard.currentId = r.server.id
                    // tell the guard a start is in flight so it cannot decide the tunnel is dead
                    // and tear it down while it is still coming up
                    Guard.manualStart()
                    Engine.start(this, r.server, r.config)
                    Prefs.addRecent(r.server.id)
                    // the monitor service keeps the process (and Guard) alive; starting it here, from the
                    // screen the user just used, is the one place Android always allows it
                    KeepService.start(this)
                    watchStart(attempt, r.server.name)
                } catch (e: Exception) {
                    connecting = false
                    Guard.startFailed()
                    showError(e.message ?: e.toString())
                }
                render()
            }
        }
    }

    // ---------------------------------------------------------------- best and recent
    private var connectBestAfterPing = false
    /** the one-tap button is mid-sequence (disconnect, measure, connect) */
    private var devilBusy = false
    /** when the tunnel round trip was last measured, so it runs once a minute and not once a second */
    private var tunnelPingAt = 0L

    /**
     * A start that never reports CONNECTED used to leave the screen on "Connecting..." for ever: the
     * engine can refuse the config before any service exists, and then no broadcast ever arrives. Once
     * the timeout passes the screen goes back to Disconnected and says what the core logged, so the
     * next tap is a fresh attempt instead of a stuck Cancel.
     */
    private fun watchStart(attempt: Int, name: String) {
        ui.postDelayed({
            if (isDestroyed || isFinishing || attempt != connectAttempt || !connecting) return@postDelayed
            if (Guard.state == V2rayConstants.CONNECTION_STATES.CONNECTED) return@postDelayed
            connecting = false
            Guard.startFailed()
            Guard.manualStop()
            Engine.stop(this)
            AppLog.add("$name: no CONNECTED state after ${connectTimeoutMs / 1000}s, stopped waiting")
            val tail = Engine.readLogTail(700).trim()
            showError("The tunnel did not start. Core log:\n" + tail.ifBlank { "(empty)" })
            toast("Could not connect: the tunnel did not start")
            render()
        }, connectTimeoutMs)
    }

    private fun idle() = !connecting && Guard.state == V2rayConstants.CONNECTION_STATES.DISCONNECTED

    /** ping everything, then connect to the fastest server that answered */
    private fun connectBest() {
        if (!idle()) { toast("Disconnect first"); return }
        if (servers.isEmpty()) { toast("Add a server first"); return }
        toast("Looking for the best server...")
        connectBestAfterPing = true
        pingAll()
    }

    private fun finishConnectBest() {
        connectBestAfterPing = false
        devilBusy = false      // the flag, not just the look: leaving it true killed every later tap
        if (!idle()) return
        val best = servers.filter { (Guard.pings[it.id] ?: -1L) > 0 }.minByOrNull { Guard.pings[it.id]!! }
        if (best == null) {
            toast("No server answered the ping, so there is nothing to connect to")
            return
        }
        toast("Fastest: " + ServerBadge.displayName(best.name) + " (" + Guard.pings[best.id] + " ms)")
        connectTo(best.id)
    }

    /**
     * The devil button: drop whatever is connected, measure every server, connect the fastest one.
     * The steps are visible while they happen (the icon turns), and each dead end says what it is:
     * nothing to measure, a tunnel that would not stop, or no server that answered.
     */
    private fun quickBest() {
        if (devilBusy) { toast("Still working: measuring the servers"); return }
        if (servers.isEmpty()) { toast("Add a server first"); return }
        if (connecting) { toast("Still connecting. Wait a moment, then tap again"); return }
        devilBusy = true
        // the flag is the only thing that keeps a second tap out. A run that dies without telling us
        // (a stop that never lands, a ping that never returns) must not leave the button dead for good.
        ui.postDelayed({
            if (devilBusy) {
                endDevil()
                toast("The one-tap run took too long and was reset")
            }
        }, 30_000)
        try {
            if (Guard.state != V2rayConstants.CONNECTION_STATES.DISCONNECTED) {
                toast("Disconnecting, then measuring every server...")
                connectBestAfterPing = true
                Guard.manualStop()
                Engine.stop(this)
                waitForStop(0)
            } else {
                toast("Measuring every server...")
                connectBestAfterPing = true
                pingAll()
            }
        } catch (t: Throwable) {
            connectBestAfterPing = false
            endDevil()
            AppLog.add("one-tap failed: " + (t.message ?: t.toString()))
            toast("Could not run the one-tap sequence")
        }
    }

    /** the sequence ends here, whatever it did: one tap is allowed again */
    private fun endDevil() {
        devilBusy = false
    }

    /** the tunnel has to be down before a ping means anything: it runs on its own sockets */
    private fun waitForStop(tries: Int) {
        ui.postDelayed({
            if (isDestroyed || isFinishing) { endDevil(); return@postDelayed }
            if (Guard.state == V2rayConstants.CONNECTION_STATES.DISCONNECTED) {
                connectBestAfterPing = true
                pingAll()
            } else if (tries >= 40) {
                connectBestAfterPing = false
                endDevil()
                toast("The tunnel did not stop. Turn it off with the power button, then try again")
            } else {
                waitForStop(tries + 1)
            }
        }, 200)
    }

    private fun connectTo(id: String) {
        if (!idle()) { toast("Disconnect first"); return }
        store.selectedId = id
        refreshList()
        onPower()
    }

    private fun showRecent() {
        val list = Prefs.recent.mapNotNull { id -> servers.firstOrNull { it.id == id } }
        if (list.isEmpty()) { toast("No recent connections yet"); return }
        AlertDialog.Builder(this).setTitle("Recent connections")
            .setItems(list.map { it.name }.toTypedArray()) { _, i -> connectTo(list[i].id) }
            .setNegativeButton("Cancel", null).show()
    }

    // ---------------------------------------------------------------- ping
    private fun pingAll() {
        showError(null)
        if (servers.isEmpty()) return
        // show the fastest server once the ranking lands; if everything was
        // already being pinged, pingOne starts nothing new and the sort still
        // happens when those measurements finish
        scrollToTopAfterPing = true
        servers.toList().forEach { pingOne(it) }
    }

    private fun pingOne(s: Server) {
        showError(null)
        if (!Pinger.ping(s)) return        // already measuring this one
        val i0 = visible.indexOfFirst { it.id == s.id }
        if (i0 >= 0) adapter.notifyItemChanged(i0)
        render()
    }

    /**
     * A measurement landed, possibly while another screen was in front. The list re-sorts once, after the
     * last one, so it does not jump around while a ping-all is still running; a single ping sorts here too.
     */
    private fun onPingDone(s: Server, d: Long, err: String?) {
        if (isDestroyed) return
        if (!Pinger.pinging()) {
            sortByPing()
            if (connectBestAfterPing) finishConnectBest()
            if (scrollToTopAfterPing) {
                scrollToTopAfterPing = false
                rv.scrollToPosition(0)
            }
        } else {
            val i = visible.indexOfFirst { it.id == s.id }
            if (i >= 0) adapter.notifyItemChanged(i)
        }
        render()
        if (err != null && s.id == selected()?.id) showError(err)
    }

    /**
     * Fastest first, by the pings known so far: successful pings ascending,
     * then servers with no measurement yet, failed ones last. Favorite only
     * breaks ties (equal ping, or both unmeasured/failed) — it never jumps
     * ahead of a faster server, and the favorites filter still applies on top
     * of this order. The sort is stable, so remaining ties keep their
     * previous order. Selection and the connected server are untouched: if
     * there was no explicit selection, the server the UI was already showing
     * as selected is pinned first, so sorting cannot silently pick another
     * one. The new order is saved, so it survives a restart.
     */
    private fun sortByPing() {
        if (servers.size < 2) { refreshList(); return }
        val effectiveSelectedId = selected()?.id
        if (effectiveSelectedId != null && store.selectedId != effectiveSelectedId)
            store.selectedId = effectiveSelectedId
        fun tier(s: Server): Int {
            val p = Guard.pings[s.id]
            return when {
                p != null && p > 0 -> 0          // measured ok
                p == null || p == -2L -> 1       // not measured yet / measuring
                else -> 2                        // failed
            }
        }
        val before = servers.map { it.id }
        servers.sortWith(
            compareBy<Server> { tier(it) }
                .thenBy { Guard.pings[it.id]?.takeIf { p -> p > 0 } ?: Long.MAX_VALUE }
                .thenByDescending { it.favorite }
        )
        if (servers.map { it.id } != before) store.save(servers)
        refreshList()
    }

    // ---------------------------------------------------------------- share
    private fun shareServer(s: Server) {
        val link = try { LinkBuilder.build(s) } catch (e: Exception) { toast(e.message ?: "cannot build the link"); return }
        val dp = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding((24 * dp).toInt(), (16 * dp).toInt(), (24 * dp).toInt(), 0)
        }
        val side = (260 * dp).toInt()
        val pad = (8 * dp).toInt()
        try {
            val bmp = BarcodeEncoder().encodeBitmap(link, BarcodeFormat.QR_CODE, side, side)
            box.addView(ImageView(this).apply {
                setImageBitmap(bmp); setBackgroundColor(Color.WHITE); setPadding(pad, pad, pad, pad)
            }, LinearLayout.LayoutParams(side + 2 * pad, side + 2 * pad))
        } catch (e: Exception) {
            box.addView(TextView(this).apply {
                text = "The link is too long for a QR code. Copy it instead."
                setTextColor(getColor(R.color.grey))
            })
        }
        box.addView(TextView(this).apply {
            text = link; typeface = Typeface.MONOSPACE; textSize = 11f
            setTextColor(getColor(R.color.white)); maxLines = 4; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, (12 * dp).toInt(), 0, 0)
        })
        box.addView(TextView(this).apply {
            text = "Anyone who has this link or QR can use the server."
            textSize = 12f; setTextColor(getColor(R.color.grey))
            setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
        })
        AlertDialog.Builder(this).setTitle(s.name).setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Copy link") { _, _ ->
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("server", link))
                toast("Link copied")
            }
            .setNeutralButton("Send") { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, link)
                }, "Send server"))
            }
            .setNegativeButton("Close", null).show()
    }

    // ---------------------------------------------------------------- more menu
    private fun showMore(anchor: View) {
        // quick actions on the list only: everything that is a setting lives on the Settings tab
        val items = listOf("Ping all", "Best connection", "Recent connections", "Delete all servers")
        val m = PopupMenu(this, anchor)
        items.forEachIndexed { i, t -> m.menu.add(0, i, i, t) }
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                0 -> pingAll()
                1 -> connectBest()
                2 -> showRecent()
                3 -> confirmDeleteAll()
            }
            true
        }
        m.show()
    }

    private fun showAbout() = showText("About",
        getString(R.string.app_name) + "\ncore: ${Engine.coreVersion()}\n\nTrojan, VLESS, VMess and Shadowsocks over the xray core.")

    private fun confirmDeleteAll() {
        if (servers.isEmpty()) { toast("No servers to delete"); return }
        AlertDialog.Builder(this).setTitle("Delete all servers")
            .setMessage("All ${servers.size} servers and their favorites will be removed. Subscriptions stay.")
            .setPositiveButton("Delete") { _, _ ->
                servers.clear(); store.save(servers); Guard.pings.clear(); refreshList(); render()
            }
            .setNegativeButton("Cancel", null).show()
    }

    // ---------------------------------------------------------------- updates
    private fun checkForUpdates(manual: Boolean) {
        val prefs = getSharedPreferences("aenet_updates", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!manual && now - prefs.getLong("last_check", 0L) < 24L * 60L * 60L * 1000L) return
        if (manual) toast("Checking for updates...")
        val useVpnProxy = Guard.state == V2rayConstants.CONNECTION_STATES.CONNECTED
        pool.execute {
            try {
                val release = UpdateManager.check(this@MainActivity, tryLocalProxy = useVpnProxy)
                val info = packageManager.getPackageInfo(packageName, 0)
                val currentCode = if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else info.versionCode
                val current = info.versionName ?: currentCode.toString()
                if (!manual) prefs.edit().putLong("last_check", now).apply()
                // the build number decides, not the text: v2.3.0 is 230 on both sides
                val newer = release.code > currentCode
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    when {
                        newer && release.apkUrl != null && release.apkName != null && release.checksumsUrl != null ->
                            showUpdateDialog(release, current)
                        newer -> toast("Version ${release.version} is out, but its download is not ready yet")
                        else -> if (manual) toast("You're on the latest version ($current)")
                    }
                }
            } catch (e: Exception) {
                AppLog.add("update check failed: ${e.message ?: e}")
                if (manual) runOnUiThread {
                    if (!isDestroyed) toast("Couldn't check for updates right now. Try again in a moment")
                }
            }
        }
    }

    private fun showUpdateDialog(release0: UpdateManager.Release, current: String) {
        val release = release0.copy(
            apkName = release0.apkName ?: return,
            apkUrl = release0.apkUrl ?: return,
            checksumsUrl = release0.checksumsUrl ?: return
        )
        val notes = release.notes.ifBlank { "No release notes available" }
        AlertDialog.Builder(this)
            .setTitle("ÆNET update available")
            .setMessage("Current version: $current\nNew version: ${release.version}\n\n$notes")
            .setPositiveButton("Download") { _, _ -> downloadUpdate(release) }
            .setNegativeButton("Not now", null)
            .show()
    }

    private fun downloadUpdate(release: UpdateManager.Release) {
        val useVpnProxy = Guard.state == V2rayConstants.CONNECTION_STATES.CONNECTED
        val progress = ProgressDialog(this).apply {
            setTitle("Downloading ÆNET")
            setMessage("Preparing download...")
            setProgressStyle(ProgressDialog.STYLE_HORIZONTAL)
            max = 100
            progress = 0
            setCancelable(false)
            show()
        }
        pool.execute {
            try {
                val file = UpdateManager.downloadAndVerify(
                    this, release, tryLocalProxy = useVpnProxy
                ) { percent, received, total ->
                    runOnUiThread {
                        if (!isDestroyed && progress.isShowing) {
                            progress.progress = percent
                            progress.setMessage(
                                if (total > 0) "Downloaded ${received / 1024} / ${total / 1024} KB"
                                else "Downloaded ${received / 1024} KB"
                            )
                        }
                    }
                }
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    progress.dismiss()
                    getSharedPreferences("aenet_updates", Context.MODE_PRIVATE)
                        .edit().putString("pending_apk", file.absolutePath).apply()
                    installDownloadedApk(file)
                }
            } catch (e: Exception) {
                AppLog.add("update download failed: ${e.message ?: e}")
                runOnUiThread {
                    if (!isDestroyed) {
                        progress.dismiss()
                        AlertDialog.Builder(this)
                            .setTitle("Update failed")
                            .setMessage(e.message ?: "Could not download or verify the update")
                            .setPositiveButton("Close", null)
                            .show()
                    }
                }
            }
        }
    }

    private fun installDownloadedApk(file: java.io.File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this)
                .setTitle("Allow app installs")
                .setMessage("Android needs permission to install ÆNET updates from this app")
                .setPositiveButton("Open settings") { _, _ ->
                    val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName"))
                    startActivity(intent)
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }

        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (e: Exception) {
            toast("Could not open Android installer: ${e.message}")
        }
    }

    private fun continuePendingInstall() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !packageManager.canRequestPackageInstalls()) return
        val prefs = getSharedPreferences("aenet_updates", Context.MODE_PRIVATE)
        val path = prefs.getString("pending_apk", null) ?: return
        val file = java.io.File(path)
        if (!file.exists()) {
            prefs.edit().remove("pending_apk").apply()
            return
        }
        prefs.edit().remove("pending_apk").apply()
        installDownloadedApk(file)
    }

    private fun renderDiagHeader(s: Server?) {
        findViewById<TextView>(R.id.tvDiagSub).text = if (s == null)
            "No server selected. Add one on the Servers tab first."
        else "Checking ${ServerBadge.displayName(s.name)} · ${s.address}:${s.port}"
        bindCertChip(R.id.diagCertChip, R.id.imgDiagCert, R.id.tvDiagCert, s, compact = false)
    }

    private fun renderDiag() {
        val s = selected()
        renderDiagHeader(s)
        val box = findViewById<LinearLayout>(R.id.diagSteps)
        box.removeAllViews()
        val names = listOf("DNS" to "DNS resolution", "TCP" to "TCP connection",
            "TLS" to "TLS certificate", "Tunnel" to "Through the proxy")
        val steps = if (diagForId == s?.id) diagSteps else emptyList()
        for ((key, title) in names) {
            val step = steps.firstOrNull { it.name == key }
            if (box.childCount > 0) box.addView(View(this).apply { setBackgroundColor(getColor(R.color.divider)) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                    marginStart = dp(16); marginEnd = dp(16)
                })
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(16), dp(14), dp(16), dp(14))
            }
            val (bg, icon, tint) = when {
                step == null && diagRunning -> Triple(R.drawable.bg_step_idle, R.drawable.ic_refresh, R.color.white)
                step == null -> Triple(R.drawable.bg_step_idle, R.drawable.ic_dot, R.color.faint)
                step.certBad -> Triple(R.drawable.bg_step_warn, R.drawable.ic_shield_alert, R.color.warn)
                step.ok == true -> Triple(R.drawable.bg_step_ok, R.drawable.ic_check, R.color.ok)
                step.ok == false -> Triple(R.drawable.bg_step_err, R.drawable.ic_close, R.color.err)
                else -> Triple(R.drawable.bg_step_idle, R.drawable.ic_dot, R.color.faint)
            }
            row.addView(ImageView(this).apply {
                setImageResource(icon); setColorFilter(getColor(tint)); setBackgroundResource(bg)
                scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(5), dp(5), dp(5), dp(5))
                if (step == null && diagRunning) startAnimation(RotateAnimation(0f, 360f,
                    Animation.RELATIVE_TO_SELF, 0.5f, Animation.RELATIVE_TO_SELF, 0.5f).apply {
                    duration = 900; repeatCount = Animation.INFINITE; interpolator = LinearInterpolator()
                })
            }, LinearLayout.LayoutParams(dp(26), dp(26)))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(13), 0, 0, 0)
            }
            texts.addView(TextView(this).apply {
                text = title; textSize = 14.5f; typeface = Typeface.DEFAULT_BOLD; setTextColor(getColor(R.color.white))
            })
            texts.addView(TextView(this).apply {
                text = when {
                    step != null -> step.detail
                    diagRunning -> "Checking…"
                    else -> "Waiting"
                }
                // the tunnel step's detail is the measured ping: green when it worked
                textSize = 12.5f
                setTextColor(getColor(if (key == "Tunnel" && step?.ok == true) R.color.ok else R.color.grey))
                setPadding(0, dp(2), 0, 0)
                if (key == "TLS" && step != null) typeface = Typeface.MONOSPACE
            })
            row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
        }
        // the honest number with its evidence: the median, how many of the ten answered, and the samples
        box.addView(View(this).apply { setBackgroundColor(getColor(R.color.divider)) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                marginStart = dp(16); marginEnd = dp(16)
            })
        val pingRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(14))
        }
        val pingTitle = TextView(this).apply {
            text = "Round trip through the tunnel"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.white))
        }
        val pingBody = TextView(this).apply {
            text = TunnelPing.summary() + "\nTen requests to www.gstatic.com through 127.0.0.1:10808. Tap to measure now"
            textSize = 12f
            setTextColor(getColor(if (TunnelPing.medianMs > 0) R.color.ok else R.color.grey))
            setPadding(0, dp(2), 0, 0)
            setOnClickListener {
                if (Guard.state == V2rayConstants.CONNECTION_STATES.CONNECTED) {
                    toast("Measuring through the tunnel...")
                    TunnelPing.measure(reason = "tapped in diagnostics") { if (!isDestroyed) renderDiag() }
                } else {
                    toast("Connect first: this number only exists inside the tunnel")
                }
            }
        }
        pingRow.addView(pingTitle)
        pingRow.addView(pingBody)
        box.addView(pingRow)
        val verdict = if (diagForId == s?.id) diagVerdict else null
        val vbox = findViewById<View>(R.id.verdictBox)
        if (verdict == null) vbox.visibility = View.GONE else {
            vbox.visibility = View.VISIBLE
            val tunnelOk = steps.firstOrNull { it.name == "Tunnel" }?.ok == true
            val certBad = steps.any { it.certBad }
            val (vbg, vcolor, vtitle) = when {
                tunnelOk && certBad -> Triple(R.drawable.bg_verdict_warn, R.color.warn, "Works — certificate unverified")
                tunnelOk -> Triple(R.drawable.bg_verdict_ok, R.color.ok, "All good")
                else -> Triple(R.drawable.bg_verdict_err, R.color.err, "Needs attention")
            }
            vbox.setBackgroundResource(vbg)
            findViewById<TextView>(R.id.tvVerdictTitle).apply { text = vtitle; setTextColor(getColor(vcolor)) }
            findViewById<TextView>(R.id.tvVerdictBody).text = verdict
        }
        findViewById<TextView>(R.id.btnDiagRun).apply {
            text = if (diagRunning) "Running…" else "Run diagnostics"
            isEnabled = !diagRunning
            alpha = if (diagRunning) 0.55f else 1f
        }
    }

    private fun runDiagnose() {
        val s = selected() ?: run { toast("Add a server first"); return }
        if (diagRunning) return
        diagRunning = true
        diagForId = s.id
        diagSteps = emptyList()
        diagVerdict = null
        renderDiag()
        pool.execute {
            val steps = Diagnose.run(s, onStep = { partial ->
                runOnUiThread { if (!isDestroyed) { diagSteps = partial; if (tab == 2) renderDiag() } }
            }) {
                try {
                    val r = Engine.prepare(s)
                    if (r.pinned) store.upsert(r.server)
                    if (r.error == null) true to "${r.delay} ms through the proxy" else false to r.error
                } catch (e: Exception) { false to (e.message ?: e.toString()) }
            }
            val verdict = Diagnose.verdict(steps)
            AppLog.add("diagnose ${s.name}: $verdict")
            runOnUiThread {
                diagRunning = false
                diagSteps = steps
                diagVerdict = verdict
                if (!isDestroyed) { reload(); if (tab == 2) renderDiag() }
            }
        }
    }

    private fun showDrawer() {
        val d = android.app.Dialog(this)
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg))
            setPadding(px(20), px(32), px(20), px(20))
        }
        fun line(label: String, size: Float, action: (() -> Unit)?) {
            box.addView(TextView(this).apply {
                text = label; textSize = size; setTextColor(getColor(R.color.white))
                minHeight = px(52); gravity = android.view.Gravity.CENTER_VERTICAL
                if (action != null) setOnClickListener { d.dismiss(); action() }
            })
        }
        line("ÆNET", 26f, null)
        line("What's my IP", 16f) { showMyIp() }
        line("Host to IP", 16f) { askHost() }
        line("Host checker", 16f) { askCheckHost() }
        line("Share app", 16f) {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "https://github.com/Elmoshy/aenet/releases"), "Share"))
        }
        d.setContentView(android.widget.ScrollView(this).apply { setBackgroundColor(getColor(R.color.bg)); addView(box) })
        d.show()
        d.window?.apply {
            setBackgroundDrawableResource(R.color.bg)
            setGravity(android.view.Gravity.START)
            setLayout((resources.displayMetrics.widthPixels * 0.8).toInt(), android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }

    private fun showMyIp() {
        val viaTunnel = Guard.state == V2rayConstants.CONNECTION_STATES.CONNECTED
        toast("Checking...")
        Thread {
            val text = try {
                val proxy = if (viaTunnel) java.net.Proxy(java.net.Proxy.Type.SOCKS, java.net.InetSocketAddress("127.0.0.1", 10808)) else null
                Net.get("https://api.ipify.org", proxy) + if (viaTunnel) "\n\nThrough the VPN" else "\n\nDirect (VPN is off)"
            } catch (e: Exception) { "Could not check: " + e.message }
            runOnUiThread { if (!isFinishing && !isDestroyed) showText("My IP", text) }
        }.start()
    }

    private fun askHost() {
        val input = android.widget.EditText(this).apply { hint = "example.com"; isSingleLine = true }
        AlertDialog.Builder(this).setTitle("Host to IP").setView(input)
            .setPositiveButton("Resolve") { _, _ ->
                val host = input.text.toString().trim()
                if (host.isNotEmpty()) Thread {
                    val text = try { java.net.InetAddress.getAllByName(host).joinToString("\n") { it.hostAddress ?: "" } }
                    catch (e: Exception) { "Could not resolve $host" }
                    runOnUiThread { if (!isFinishing && !isDestroyed) showText(host, text) }
                }.start()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showDnsChanger() {
        val names = arrayOf("Cloudflare", "Google", "Quad9", "AdGuard")
        val values = arrayOf("1.1.1.1" to "1.0.0.1", "8.8.8.8" to "8.8.4.4",
            "9.9.9.9" to "149.112.112.112", "94.140.14.14" to "94.140.15.15")
        AlertDialog.Builder(this).setTitle("DNS changer")
            .setItems(names) { _, i ->
                Prefs.dnsPrimary = values[i].first
                Prefs.dnsSecondary = values[i].second
                toast(names[i] + " - reconnect to apply")
            }
            .setNegativeButton("Cancel", null).show()
    }

    /** opens a TCP connection and reports how long it took */
    private fun askCheckHost() {
        val input = android.widget.EditText(this).apply { hint = "example.com:443"; isSingleLine = true }
        AlertDialog.Builder(this).setTitle("Host checker").setView(input)
            .setPositiveButton("Check") { _, _ ->
                val raw = input.text.toString().trim()
                if (raw.isNotEmpty()) Thread {
                    val host = raw.substringBeforeLast(':')
                    val port = if (':' in raw) raw.substringAfterLast(':').toIntOrNull() ?: 443 else 443
                    val text = try {
                        val t = System.currentTimeMillis()
                        java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, port), 5000) }
                        "Open, " + (System.currentTimeMillis() - t) + " ms"
                    } catch (e: Exception) { "Failed: " + e.message }
                    runOnUiThread { if (!isFinishing && !isDestroyed) showText("$host:$port", text) }
                }.start()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showLog() {
        val text = "== app ==\n" + AppLog.dump() + "\n\n== core ==\n" + Engine.readLogTail().ifBlank { "(empty)" }
        showText("Log", text) { AppLog.clear(); Engine.truncateLog() }
    }

    private fun showSettings() = startActivity(Intent(this, SettingsActivity::class.java))

    private fun pickBypassApps() {
        toast("Loading apps...")
        pool.execute {
            val pm = packageManager
            val apps = pm.getInstalledApplications(0)
                .filter { it.packageName != packageName && pm.getLaunchIntentForPackage(it.packageName) != null }
                .map { it.packageName to pm.getApplicationLabel(it).toString() }
                .sortedBy { it.second.lowercase() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val current = Prefs.bypass
                val checked = BooleanArray(apps.size) { apps[it].first in current }
                AlertDialog.Builder(this).setTitle("Apps that bypass the VPN")
                    .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, i, v -> checked[i] = v }
                    .setPositiveButton("Save") { _, _ ->
                        Prefs.bypass = apps.indices.filter { checked[it] }.map { apps[it].first }.toSet()
                        toast("Saved. Applies at the next connect")
                    }.setNegativeButton("Cancel", null).show()
            }
        }
    }

    private fun showText(title: String, text: String, onClear: (() -> Unit)? = null) {
        val tv = TextView(this).apply {
            this.text = text
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextColor(getColor(R.color.white))
            setTextIsSelectable(true)
            setPadding(40, 20, 40, 20)
        }
        val b = AlertDialog.Builder(this).setTitle(title).setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("Close", null)
            .setNeutralButton("Copy") { _, _ ->
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText(title, text))
                toast("Copied")
            }
        if (onClear != null) b.setNegativeButton("Clear") { _, _ -> onClear() }
        b.show()
    }

    // ---------------------------------------------------------------- subscriptions
    private fun addSubscription() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 16, 48, 0) }
        val name = EditText(this).apply { hint = "Name (optional)"; setSingleLine(true); setTextColor(getColor(R.color.white)) }
        val url = EditText(this).apply { hint = "https://..."; setSingleLine(true); setTextColor(getColor(R.color.white)) }
        box.addView(name); box.addView(url)
        AlertDialog.Builder(this).setTitle("Add subscription").setView(box)
            .setPositiveButton("Add") { _, _ -> createSubscription(name.text.toString().trim(), url.text.toString().trim()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun createSubscription(name: String, url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) { toast("The link must start with http or https"); return }
        val host = try { URI(url).host ?: "subscription" } catch (e: Exception) { "subscription" }
        val sub = Subscription(name = name.ifBlank { host }, url = url)
        store.saveSubs(store.loadSubs() + sub)
        updateSubs(listOf(sub), silent = false)
    }

    /**
     * Manual update (the automatic one lives in SubUpdater and never toasts).
     * A failure keeps the old servers; only this manual path reports back.
     */
    private fun updateSubs(only: List<Subscription>?, silent: Boolean) {
        val subs = only ?: store.loadSubs()
        if (subs.isEmpty()) { if (!silent) toast("No subscriptions yet"); return }
        val started = SubUpdater.update(subs) { count, errors ->
            if (isDestroyed) return@update
            reload()
            if (tab == 1) refreshSubsPage()
            if (!silent) toast("Updated $count servers" + if (errors > 0) ", $errors failed (see the log)" else "")
        }
        if (!started) { if (!silent) toast("Already updating…"); return }
        if (tab == 1) refreshSubsPage()
        if (!silent) toast("Updating...")
    }

    private fun relativeTime(ts: Long): String {
        if (ts <= 0) return "never"
        val mins = (System.currentTimeMillis() - ts) / 60_000
        return when {
            mins < 1 -> "just now"
            mins < 60 -> "$mins min ago"
            mins < 24 * 60 -> "${mins / 60} h ago"
            mins < 7 * 24 * 60 -> "${mins / (24 * 60)} d ago"
            else -> SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ts))
        }
    }

    /** one card per subscription: name, host, server count, last update, Update and Delete */
    private fun refreshSubsPage() {
        val box = findViewById<LinearLayout>(R.id.subsList)
        box.removeAllViews()
        val subs = store.loadSubs()
        findViewById<View>(R.id.btnUpdateSubs).visibility = if (subs.isEmpty()) View.GONE else View.VISIBLE
        // auto-update state on top; tapping it opens the same picker as Settings
        val autoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true; isFocusable = true
            setOnClickListener { SubUpdater.showIntervalPicker(this@MainActivity) { refreshSubsPage() } }
        }
        autoCard.addView(TextView(this).apply {
            text = "Auto-update"; textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.white))
        })
        autoCard.addView(TextView(this).apply {
            text = SubAutoUpdate.summary(subs, System.currentTimeMillis(), Prefs.subAutoUpdateHours) +
                "\nRuns while ÆNET is open or its process is alive; if Android stopped the app, due subscriptions update on the next open. Tap to change."
            textSize = 12.5f; setTextColor(getColor(R.color.grey)); setPadding(0, dp(3), 0, 0)
        })
        box.addView(autoCard, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(12) })
        if (subs.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "No subscriptions yet.\nAdd one and its servers will keep themselves updated."
                gravity = Gravity.CENTER; textSize = 14f; setTextColor(getColor(R.color.grey))
                setBackgroundResource(R.drawable.bg_empty)
                setPadding(dp(20), dp(30), dp(20), dp(30))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(12) })
            return
        }
        for (sb in subs) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_subs); setColorFilter(getColor(R.color.grey2))
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            top.addView(TextView(this).apply {
                text = sb.name; textSize = 15.5f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(getColor(R.color.white)); maxLines = 1
                ellipsize = TextUtils.TruncateAt.END; setPadding(dp(10), 0, dp(8), 0)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val busy = sb.id in SubUpdater.updatingIds
            top.addView(TextView(this).apply {
                text = if (busy) "Updating…" else "Update"
                textSize = 13f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(getColor(if (busy) R.color.grey else R.color.white))
                setBackgroundResource(R.drawable.bg_btn_ghost)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(8), dp(16), dp(8))
                isClickable = !busy; isFocusable = !busy
                if (!busy) setOnClickListener { updateSubs(listOf(sb), silent = false) }
            })
            top.addView(ImageButton(this).apply {
                setImageResource(R.drawable.ic_delete); setColorFilter(getColor(R.color.grey2))
                setBackgroundResource(0); contentDescription = "Delete subscription"
                scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(9), dp(9), dp(9), dp(9))
                setOnClickListener { confirmDeleteSub(sb) }
            }, LinearLayout.LayoutParams(dp(38), dp(38)))
            card.addView(top)
            // host only, never the full (secret) subscription link
            val host = try { URI(sb.url).host ?: "subscription" } catch (e: Exception) { "subscription" }
            val now = System.currentTimeMillis()
            val nextAt = SubAutoUpdate.nextDue(sb.updated, now, Prefs.subAutoUpdateHours)
            val nextPart = when {
                Prefs.subAutoUpdateHours == 0 -> ""
                busy -> "\nAuto-update: updating now"
                nextAt != null -> "\nNext auto-update: ${SubAutoUpdate.inFuture(nextAt, now)}"
                else -> "\nNext auto-update: due now"
            }
            card.addView(TextView(this).apply {
                text = "$host · ${servers.count { it.sub == sb.id }} servers\nLast updated: ${relativeTime(sb.updated)}$nextPart"
                textSize = 12.5f; setTextColor(getColor(R.color.grey)); setPadding(0, dp(8), 0, 0)
            })
            box.addView(card, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(12) })
        }
    }

    private fun confirmDeleteSub(sb: Subscription) {
        AlertDialog.Builder(this).setTitle("Delete \"${sb.name}\"").setMessage("Its servers are removed too.")
            .setPositiveButton("Delete") { _, _ ->
                store.saveSubs(store.loadSubs().filter { it.id != sb.id })
                store.update { l -> l.filter { it.sub != sb.id } }
                SubUpdater.reschedule()
                reload()
                if (tab == 1) refreshSubsPage()
            }.setNegativeButton("Cancel", null).show()
    }

    // ---------------------------------------------------------------- settings page
    private fun settingsSection(root: LinearLayout, title: String): LinearLayout {
        root.addView(TextView(this).apply {
            text = title.uppercase(); textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.14f; setTextColor(getColor(R.color.faint))
            setPadding(dp(4), dp(22), 0, dp(9))
        })
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundResource(R.drawable.bg_card)
        }
        root.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return card
    }

    private fun settingsRow(card: LinearLayout, title: String, sub: String,
                            trailing: View? = null, onClick: (() -> Unit)? = null) {
        if (card.childCount > 0) card.addView(View(this).apply { setBackgroundColor(getColor(R.color.divider)) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1))
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = title; textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(getColor(R.color.white))
        })
        if (sub.isNotEmpty()) texts.addView(TextView(this).apply {
            text = sub; textSize = 12.5f; setTextColor(getColor(R.color.grey)); setPadding(0, dp(3), 0, 0)
        })
        line.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (trailing != null) line.addView(trailing, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(14) })
        if (onClick != null) { line.isClickable = true; line.isFocusable = true; line.setOnClickListener { onClick() } }
        card.addView(line, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun settingsSwitch(card: LinearLayout, title: String, sub: String,
                               get: () -> Boolean, set: (Boolean) -> Unit) {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val sw = SwitchCompat(this).apply {
            isChecked = get()
            thumbTintList = ColorStateList(states, intArrayOf(getColor(R.color.bg), getColor(R.color.grey)))
            trackTintList = ColorStateList(states, intArrayOf(getColor(R.color.white), getColor(R.color.stroke)))
            setOnCheckedChangeListener { _, v -> set(v); render() }
        }
        settingsRow(card, title, sub, sw) { sw.toggle() }
    }

    /** the settings tab: the everyday switches here, DNS/battery/kill switch on the full screen */
    private fun buildSettings() {
        val root = findViewById<LinearLayout>(R.id.settingsList)
        root.removeAllViews()
        var c = settingsSection(root, "Connection")
        settingsRow(c, "Best connection", "Ping every server and connect to the fastest") { connectBest() }
        settingsRow(c, "Recent connections", "Reconnect to a server you used lately") { showRecent() }
        settingsRow(c, "Ping all", "Bring up each server for one request and time it. Slower, but the number is real") { pingAll() }
        settingsSwitch(c, "Restart automatically", "Restart the tunnel when it stops working",
            { Prefs.autoReconnect }) { Prefs.autoReconnect = it }
        settingsSwitch(c, "Block QUIC", "Send UDP 443 to the block outbound so browsers and video apps use TCP. The tunnel's UDP relay is the slowest part of the path; turn this off if an app that needs QUIC misbehaves. Applies at the next connect",
            { Prefs.blockQuic }) { Prefs.blockQuic = it }
        settingsSwitch(c, "Detailed core log", "Uses more battery. Applies at the next connect",
            { Prefs.detailedLog }) { Prefs.detailedLog = it }
        settingsRow(c, "MTU", "Packet size on the tunnel: ${Prefs.mtu}. ${Mtu.MIN}-${Mtu.MAX}; 1280 is the safe default on a mobile network, 1400 or 1500 can be faster on a clean one") { showMtuDialog() }
        settingsSwitch(c, "UDP relay", "Carry UDP (QUIC and the tunnel's DNS) through the SOCKS5 relay. Off drops every UDP flow: no QUIC and no DNS inside the tunnel, TCP only. Reconnect to apply",
            { Prefs.udpRelay }) { Prefs.udpRelay = it }
        settingsSwitch(c, "Block UDP except DNS", "Keep the UDP relay for the tunnel's own DNS and send every other UDP flow (QUIC and the rest) to the block outbound, so TCP carries the real traffic. Reconnect to apply",
            { Prefs.blockUdpExceptDns }) { Prefs.blockUdpExceptDns = it }
        settingsSwitch(c, "IPv6", "Carry IPv6 through the tunnel, the way the other apps do. Off means IPv6 is left out of the tunnel: an app that prefers it can then stall. Reconnect to apply",
            { Prefs.ipv6 }) { Prefs.ipv6 = it }
        settingsRow(c, "Speed test (proxy path)", "Download 10 MB through the running tunnel's SOCKS port, without tun2socks. Fast here and slow in a browser means the tun2socks layer is the limit") { proxySpeedTest() }

        c = settingsSection(root, "Certificates")
        settingsSwitch(c, "Unverified certificates",
            "Skip the certificate check for every TLS server, exactly like allowInsecure in a link. A server whose link already asks for it skips the check on its own",
            { Prefs.allowUnverified }) { Prefs.allowUnverified = it }
        settingsSwitch(c, "Pin certificates automatically",
            "When the normal check fails (fake SNI, expired certificate) trust the certificate the server really presents",
            { Prefs.autoPin }) { Prefs.autoPin = it }
        settingsSwitch(c, "Fragment", "Split the TLS hello for every server. Reconnect to apply",
            { Prefs.fragment }) { Prefs.fragment = it }
        settingsSwitch(c, "Mux (multiplexing)", "Let one connection carry many requests, so a page does not pay a handshake per request. Not used with Vision. Off by default: it shares one connection between streams, which can cap a large download. Reconnect to apply",
            { Prefs.mux }) { Prefs.mux = it }

        c = settingsSection(root, "Keep alive")
        settingsSwitch(c, "Never give up", "Keep restarting and switching servers instead of stopping after a few failures",
            { Prefs.keepAlive }) { Prefs.keepAlive = it }
        settingsSwitch(c, "Start after reboot", "Reconnect to the last server when the phone restarts",
            { Prefs.startOnBoot }) { Prefs.startOnBoot = it }

        c = settingsSection(root, "Subscriptions")
        settingsRow(c, "Auto-update subscriptions",
            SubAutoUpdate.summary(store.loadSubs(), System.currentTimeMillis(), Prefs.subAutoUpdateHours) +
                ". Runs while ÆNET is open or its process is alive; if Android stopped the app, due subscriptions update on the next open.") {
            SubUpdater.showIntervalPicker(this) { buildSettings() }
        }

        c = settingsSection(root, "More")
        settingsRow(c, "DNS, battery & VPN",
            "DNS ${Prefs.dnsPrimary}" + (if (Prefs.dnsSecondary.isNotEmpty()) " / ${Prefs.dnsSecondary}" else "") +
                " · battery optimization · always-on VPN") { showSettings() }
        settingsRow(c, "Apps that bypass the VPN", "Chosen apps skip the tunnel") { pickBypassApps() }
        settingsRow(c, "Core log", "Latest app and core messages") { showLog() }
        settingsRow(c, "Check for updates", "ÆNET ${try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }}") {
            checkForUpdates(manual = true)
        }
        settingsRow(c, "About", "Version and core") { showAbout() }
    }

    /** the tunnel MTU: a slider and the keyboard, both writing the same value */
    private fun showMtuDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), 0)
        }
        val label = TextView(this).apply {
            text = Prefs.mtu.toString(); textSize = 24f
            typeface = Typeface.DEFAULT_BOLD; setTextColor(getColor(R.color.white))
        }
        val bar = android.widget.SeekBar(this).apply {
            max = Mtu.MAX - Mtu.MIN
            progress = Prefs.mtu - Mtu.MIN
        }
        val input = EditText(this).apply {
            setText(Prefs.mtu.toString())
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            setTextColor(getColor(R.color.white))
        }
        bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, p: Int, fromUser: Boolean) {
                val v = Mtu.MIN + p
                label.text = v.toString()
                if (fromUser) input.setText(v.toString())
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {}
        })
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                val v = s?.toString()?.toIntOrNull() ?: return
                val n = Mtu.normalize(v)
                label.text = n.toString()
                bar.progress = n - Mtu.MIN
            }
        })
        box.addView(label)
        box.addView(bar)
        box.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Tunnel MTU")
            .setMessage("Packet size on the tunnel, ${Mtu.MIN} to ${Mtu.MAX}. Lower is safer on a mobile network; higher can be faster on a clean one. Reconnect to apply.")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Save") { _, _ ->
                Prefs.mtu = input.text.toString().toIntOrNull() ?: Prefs.mtu
                buildSettings()
                toast("MTU ${Prefs.mtu}. Reconnect to apply")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** download through the tunnel's SOCKS port: the same proxy path the phone uses, minus tun2socks */
    private fun proxySpeedTest() {
        val wait = AlertDialog.Builder(this).setTitle("Speed test")
            .setMessage("Downloading 10 MB through the proxy...")
            .setCancelable(false).create()
        wait.show()
        Engine.proxySpeedTest { mbps, note ->
            wait.dismiss()
            val text = if (mbps != null) String.format("%.1f Mbps\n%s", mbps, note)
            else "No answer through the proxy.\n$note\n\nConnect the tunnel first."
            AlertDialog.Builder(this).setTitle("Speed test").setMessage(text)
                .setPositiveButton("OK", null).show()
        }
    }

    // ---------------------------------------------------------------- add / edit / delete
    /**
     * The six ways to bring a server in, as a rounded bottom sheet: one
     * comfortable row per option (icon, title, one-line description)
     * instead of the bare system list. The actions are unchanged.
     */
    private fun showAddMenu() {
        val options = listOf(
            Triple(R.drawable.ic_clipboard, "Paste from clipboard", "Import a link you already copied"),
            Triple(R.drawable.ic_link, "Type a link", "A server link, or a subscription link"),
            Triple(R.drawable.ic_qr, "Scan QR", "Point the camera at a server QR code"),
            Triple(R.drawable.ic_import, "Import file", "Open a file that holds server links"),
            Triple(R.drawable.ic_edit, "New empty server", "Fill in the details yourself"),
            Triple(R.drawable.ic_subs, "Add subscription", "A server list that keeps itself updated")
        )
        val sheet = BottomSheetDialog(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_bottom_sheet)
            setPadding(dp(20), dp(10), dp(20), dp(26))
        }
        root.addView(View(this).apply { setBackgroundResource(R.drawable.bg_sheet_handle) },
            LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(16)
            })
        root.addView(TextView(this).apply {
            text = "Add server"; textSize = 20f; typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.white))
        })
        root.addView(TextView(this).apply {
            text = "Bring a server in, or start a subscription."
            textSize = 13f; setTextColor(getColor(R.color.grey))
            setPadding(0, dp(4), 0, dp(14))
        })
        options.forEachIndexed { i, (icon, title, desc) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(64)
                setBackgroundResource(R.drawable.bg_add_option)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                isClickable = true; isFocusable = true
                // one spoken label per row: title plus its description
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                contentDescription = "$title. $desc"
                setOnClickListener { sheet.dismiss(); onAddOption(i) }
            }
            row.addView(ImageView(this).apply {
                setImageResource(icon); setColorFilter(getColor(R.color.white))
                setBackgroundResource(R.drawable.bg_icon_circle)
                setPadding(dp(11), dp(11), dp(11), dp(11))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            texts.addView(TextView(this).apply {
                text = title; textSize = 15.5f; typeface = Typeface.DEFAULT_BOLD
                setTextColor(getColor(R.color.white))
            })
            texts.addView(TextView(this).apply {
                text = desc; textSize = 12.5f; setTextColor(getColor(R.color.grey))
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(14) })
            row.addView(TextView(this).apply {
                text = "›"; textSize = 20f; setTextColor(getColor(R.color.faint))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
            root.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { if (i > 0) topMargin = dp(8) })
        }
        // scrollable, so every option stays reachable on short screens
        val scroll = NestedScrollView(this).apply { addView(root) }
        sheet.setContentView(scroll)
        // let the sheet's rounded top corners show against the dim behind it
        (scroll.parent as? View)?.setBackgroundColor(Color.TRANSPARENT)
        sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        sheet.show()
    }

    private fun onAddOption(which: Int) {
        when (which) {
            0 -> {
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val t = cb.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
                if (t.isNullOrBlank()) toast("Clipboard is empty") else importText(t)
            }
            1 -> {
                val et = EditText(this).apply { hint = "vless:// vmess:// trojan:// ss:// or a subscription link"; setSingleLine(false); setTextColor(getColor(R.color.white)) }
                AlertDialog.Builder(this).setTitle("Link").setView(et)
                    .setPositiveButton("Add") { _, _ -> importText(et.text.toString()) }
                    .setNegativeButton("Cancel", null).show()
            }
            2 -> qrLauncher.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setBeepEnabled(false).setOrientationLocked(false).setPrompt("Scan server QR"))
            3 -> filePicker.launch("*/*")
            4 -> openEdit(null)
            5 -> addSubscription()
        }
    }

    private fun importText(text: String) {
        val t = text.trim()
        // a single http(s) link is a subscription
        if ((t.startsWith("http://") || t.startsWith("https://")) && !t.contains('\n') && !t.contains(' ')) {
            createSubscription("", t); return
        }
        val r = LinkParser.parseAll(t)
        if (r.servers.isNotEmpty()) {
            // new servers are unmeasured, so they go last, like in a ping sort
            r.servers.forEach { servers.add(it) }
            store.save(servers)
            if (store.selectedId == null) store.selectedId = r.servers.first().id
            refreshList()
            render()
        }
        toast("Added ${r.servers.size}" + if (r.failed.isNotEmpty()) ", failed ${r.failed.size}" else "")
        if (r.failed.isNotEmpty()) showError(r.failed.joinToString("\n"))
    }

    private fun openEdit(id: String?) {
        editLauncher.launch(Intent(this, EditActivity::class.java).apply { if (id != null) putExtra("id", id) })
    }

    private fun confirmDelete(s: Server) {
        AlertDialog.Builder(this).setTitle("Delete \"${s.name}\"")
            .setPositiveButton("Delete") { _, _ ->
                servers.removeAll { it.id == s.id }; store.save(servers); Guard.pings.remove(s.id); refreshList(); render()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    private companion object {
        /**
         * Preparation and connection work, shared by every instance of the screen: a rotation must not
         * shut the pool down under a connect that is still running.
         */
        val pool = Executors.newFixedThreadPool(4)
    }
}
