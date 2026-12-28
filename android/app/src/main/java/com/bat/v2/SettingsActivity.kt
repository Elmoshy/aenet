package com.bat.v2

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import com.bat.v2.core.SubAutoUpdate

/** Settings screen, built in code: sections with rows on the same black cards as the main screen. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private var batterySub: TextView? = null
    private var subAutoSub: TextView? = null
    private var dnsPrimarySub: TextView? = null
    private var dnsSecondarySub: TextView? = null

    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val scroll = ScrollView(this).apply { setBackgroundColor(getColor(R.color.bg)); isFillViewport = true; fitsSystemWindows = true }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16), px(8), px(16), px(32)) }
        scroll.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)

        // header: back + title (same height as the main screen header)
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back); setBackgroundColor(0); contentDescription = "back"
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; setPadding(px(10), px(10), px(10), px(10))
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(px(44), px(44)))
        header.addView(TextView(this).apply {
            text = "Settings"; textSize = 22f; typeface = Typeface.DEFAULT_BOLD; setTextColor(getColor(R.color.white))
            setPadding(px(8), 0, 0, 0)
        })
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(48)))

        // ---- connection
        var c = section("Connection")
        switchRow(c, "Restart automatically", "Restart the tunnel when it stops working", { Prefs.autoReconnect }) { Prefs.autoReconnect = it }
        switchRow(c, "Pin certificates automatically", "When the normal check fails (fake SNI, expired certificate) trust the certificate the server really presents", { Prefs.autoPin }) { Prefs.autoPin = it }
        switchRow(c, "Fragment", "Split the TLS hello for every server. Reconnect to apply", { Prefs.fragment }) { Prefs.fragment = it }
        switchRow(c, "Mux", "Share one connection between requests (not used with Vision). Reconnect to apply", { Prefs.mux }) { Prefs.mux = it }
        switchRow(c, "Unverified certificates", "Skip the certificate check for every TLS server, exactly like allowInsecure in a link", { Prefs.allowUnverified }) { Prefs.allowUnverified = it }
        switchRow(c, "Detailed core log", "Uses more battery. Applies at the next connect", { Prefs.detailedLog }) { Prefs.detailedLog = it }

        // ---- keep alive
        c = section("Keep VPN alive")
        switchRow(c, "Never give up", "Keep restarting the selected server, one try a minute, instead of stopping after a few failures", { Prefs.keepAlive }) { Prefs.keepAlive = it }
        switchRow(c, "Start after reboot", "Reconnect to the last server when the phone restarts. Connect once first so the VPN permission is granted", { Prefs.startOnBoot }) { Prefs.startOnBoot = it }
        batterySub = row(c, "Battery optimization", "") { openOrToast(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        row(c, "Block connections without VPN",
            "Opens Android VPN settings. Tap the gear next to ÆNET and turn on Always-on VPN and Block connections without VPN. This is the strongest kill switch and it survives a reboot") {
            openOrToast(Intent(Settings.ACTION_VPN_SETTINGS))
        }

        // ---- subscriptions
        c = section("Subscriptions")
        subAutoSub = row(c, "Auto-update subscriptions", subAutoSummary()) {
            SubUpdater.showIntervalPicker(this) { subAutoSub?.text = subAutoSummary() }
        }
        note("Auto-update runs while ÆNET is open or its process is alive (for example while the VPN is connected). " +
            "If Android stops the app, nothing updates in the background; due subscriptions update the next time you open ÆNET. " +
            "A failed update keeps the old servers and never interrupts a live connection.")

        // ---- DNS
        c = section("DNS")
        dnsPrimarySub = row(c, "DNS primary", Prefs.dnsPrimary) { askDns(true) }
        dnsSecondarySub = row(c, "DNS secondary", Prefs.dnsSecondary.ifEmpty { "none" }) { askDns(false) }
        row(c, "Reset DNS", "Back to 1.1.1.1") {
            Prefs.dnsPrimary = "1.1.1.1"; Prefs.dnsSecondary = ""
            refreshDns(); Toast.makeText(this, "Applies at the next connect", Toast.LENGTH_SHORT).show()
        }
        note("DNS requests travel through the tunnel, so your provider does not see them.")
    }

    private fun subAutoSummary(): String =
        SubAutoUpdate.summary(Store(this).loadSubs(), System.currentTimeMillis(), Prefs.subAutoUpdateHours)

    override fun onResume() {
        super.onResume()
        subAutoSub?.text = subAutoSummary()
        // keep the summary fresh if an automatic update lands while this screen is open
        SubUpdater.onChanged = { subAutoSub?.text = subAutoSummary() }
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        batterySub?.text = if (pm.isIgnoringBatteryOptimizations(packageName)) "Allowed. Android will not stop the app (recommended)"
        else "Not allowed. Tap to let the app run in the background without Android stopping it"
    }

    override fun onPause() {
        SubUpdater.onChanged = null
        super.onPause()
    }

    // ------------------------------------------------------------------ building blocks
    private fun section(title: String): LinearLayout {
        root.addView(TextView(this).apply {
            text = title.uppercase(); textSize = 11.5f; typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.14f; setTextColor(getColor(R.color.faint))
            setPadding(px(4), px(24), 0, px(9))
        })
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundResource(R.drawable.bg_card) }
        root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return card
    }

    private fun note(text: String) {
        root.addView(TextView(this).apply {
            this.text = text; textSize = 12f; setTextColor(getColor(R.color.grey)); setPadding(px(4), px(8), px(4), 0)
        })
    }

    /** one row; returns the grey second line so the caller can update it */
    private fun row(card: LinearLayout, title: String, sub: String, trailing: View? = null, onClick: (() -> Unit)? = null): TextView {
        if (card.childCount > 0) card.addView(View(this).apply { setBackgroundColor(getColor(R.color.stroke)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(14), px(12), px(14), px(12))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = title; textSize = 16f; setTextColor(getColor(R.color.white)) })
        val subTv = TextView(this).apply {
            text = sub; textSize = 12f; setTextColor(getColor(R.color.grey)); setPadding(0, px(2), 0, 0)
        }
        texts.addView(subTv)
        line.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (trailing != null) line.addView(trailing, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = px(12) })
        if (onClick != null) { line.isClickable = true; line.setOnClickListener { onClick() } }
        card.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return subTv
    }

    private fun switchRow(card: LinearLayout, title: String, sub: String, get: () -> Boolean, set: (Boolean) -> Unit) {
        val sw = SwitchCompat(this).apply { isChecked = get(); setOnCheckedChangeListener { _, v -> set(v) } }
        row(card, title, sub, sw) { sw.toggle() }
    }

    private fun openOrToast(i: Intent) {
        try { startActivity(i) } catch (e: Exception) { Toast.makeText(this, "Cannot open this Android screen on this phone", Toast.LENGTH_LONG).show() }
    }

    // ------------------------------------------------------------------ DNS
    private fun refreshDns() {
        dnsPrimarySub?.text = Prefs.dnsPrimary
        dnsSecondarySub?.text = Prefs.dnsSecondary.ifEmpty { "none" }
    }

    private fun validIpv4(v: String): Boolean {
        val p = v.split('.')
        return p.size == 4 && p.all { it.isNotEmpty() && it.length <= 3 && it.all { ch -> ch.isDigit() } && it.toInt() in 0..255 }
    }

    private fun askDns(primary: Boolean) {
        val input = EditText(this).apply {
            setText(if (primary) Prefs.dnsPrimary else Prefs.dnsSecondary)
            hint = if (primary) "1.1.1.1" else "8.8.8.8 (empty = none)"
            inputType = InputType.TYPE_CLASS_PHONE
            setTextColor(getColor(R.color.white)); setHintTextColor(getColor(R.color.grey))
        }
        val box = LinearLayout(this).apply { setPadding(px(24), px(8), px(24), 0); addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        AlertDialog.Builder(this).setTitle(if (primary) "DNS primary" else "DNS secondary").setView(box)
            .setPositiveButton("Save") { _, _ ->
                val v = input.text.toString().trim()
                when {
                    v.isEmpty() && !primary -> { Prefs.dnsSecondary = "" }
                    !validIpv4(v) -> { Toast.makeText(this, "Enter an IPv4 address like 1.1.1.1", Toast.LENGTH_LONG).show(); return@setPositiveButton }
                    primary -> Prefs.dnsPrimary = v
                    else -> Prefs.dnsSecondary = v
                }
                refreshDns()
                Toast.makeText(this, "Applies at the next connect", Toast.LENGTH_SHORT).show()
            }.setNegativeButton("Cancel", null).show()
    }
}
