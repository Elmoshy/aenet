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
            setImageResource(R.drawable.ic_back); setBackgroundColor(0)
            foreground = getDrawable(R.drawable.ripple_touch)
            contentDescription = getString(R.string.back)
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER; setPadding(px(10), px(10), px(10), px(10))
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(px(44), px(44)))
        header.addView(TextView(this).apply {
            text = getString(R.string.settings); textSize = 22f; typeface = AppFonts.display(this@SettingsActivity); setTextColor(getColor(R.color.white))
            setPadding(px(8), 0, 0, 0)
        })
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(48)))

        // ---- connection
        var c = section(getString(R.string.section_connection))
        row(c, getString(R.string.language_title), LanguageSettings.summary(this)) {
            LanguageSettings.show(this)
        }
        switchRow(c, getString(R.string.restart_automatically), getString(R.string.restart_automatically_desc), { Prefs.autoReconnect }) { Prefs.autoReconnect = it }
        switchRow(c, getString(R.string.pin_certificates_automatically), getString(R.string.pin_certificates_desc), { Prefs.autoPin }) { Prefs.autoPin = it }
        switchRow(c, getString(R.string.unverified_certificates), getString(R.string.unverified_certificates_desc), { Prefs.allowUnverified }) { Prefs.allowUnverified = it }
        switchRow(c, getString(R.string.detailed_core_log), getString(R.string.detailed_core_log_desc), { Prefs.detailedLog }) { Prefs.detailedLog = it }

        // ---- keep alive
        c = section(getString(R.string.keep_vpn_alive))
        switchRow(c, getString(R.string.never_give_up), getString(R.string.never_give_up_desc), { Prefs.keepAlive }) { Prefs.keepAlive = it }
        switchRow(c, getString(R.string.start_after_reboot), getString(R.string.start_after_reboot_desc), { Prefs.startOnBoot }) { Prefs.startOnBoot = it }
        batterySub = row(c, getString(R.string.battery_optimization), "") { openOrToast(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        row(c, getString(R.string.block_without_vpn), getString(R.string.block_without_vpn_desc)) {
            openOrToast(Intent(Settings.ACTION_VPN_SETTINGS))
        }

        // ---- subscriptions
        c = section(getString(R.string.subscriptions))
        subAutoSub = row(c, getString(R.string.auto_update_subscriptions), subAutoSummary()) {
            SubUpdater.showIntervalPicker(this) { subAutoSub?.text = subAutoSummary() }
        }
        note(getString(R.string.auto_update_note))

        // ---- DNS
        c = section(getString(R.string.section_dns))
        dnsPrimarySub = row(c, getString(R.string.dns_primary), Prefs.dnsPrimary) { askDns(true) }
        dnsSecondarySub = row(c, getString(R.string.dns_secondary), Prefs.dnsSecondary.ifEmpty { getString(R.string.none) }) { askDns(false) }
        row(c, getString(R.string.reset_dns), getString(R.string.dns_default)) {
            Prefs.dnsPrimary = "1.1.1.1"; Prefs.dnsSecondary = ""
            refreshDns(); Toast.makeText(this, getString(R.string.applies_next_connect), Toast.LENGTH_SHORT).show()
        }
        note(getString(R.string.dns_privacy_note))
    }

    private fun subAutoSummary(): String =
        SubAutoUpdate.localizedSummary(this, Store(this).loadSubs(), System.currentTimeMillis(), Prefs.subAutoUpdateHours)

    override fun onResume() {
        super.onResume()
        subAutoSub?.text = subAutoSummary()
        // keep the summary fresh if an automatic update lands while this screen is open
        SubUpdater.onChanged = { subAutoSub?.text = subAutoSummary() }
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        batterySub?.text = if (pm.isIgnoringBatteryOptimizations(packageName)) getString(R.string.battery_allowed)
        else getString(R.string.battery_not_allowed)
    }

    override fun onPause() {
        SubUpdater.onChanged = null
        super.onPause()
    }

    // ------------------------------------------------------------------ building blocks
    private fun section(title: String): LinearLayout {
        root.addView(TextView(this).apply {
            text = title.uppercase(); textSize = 11.5f; typeface = AppFonts.display(this@SettingsActivity)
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
        texts.addView(TextView(this).apply { text = title; textSize = 16f; typeface = AppFonts.display(this@SettingsActivity); setTextColor(getColor(R.color.white)) })
        val subTv = TextView(this).apply {
            text = sub; textSize = 12f; setTextColor(getColor(R.color.grey)); setPadding(0, px(2), 0, 0)
        }
        texts.addView(subTv)
        line.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (trailing != null) line.addView(trailing, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = px(12) })
        if (onClick != null) {
            line.isClickable = true
            line.foreground = getDrawable(R.drawable.ripple_touch)
            line.setOnClickListener { onClick() }
        }
        card.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return subTv
    }

    private fun switchRow(card: LinearLayout, title: String, sub: String, get: () -> Boolean, set: (Boolean) -> Unit) {
        val sw = SwitchCompat(this).apply { isChecked = get(); setOnCheckedChangeListener { _, v -> set(v) } }
        row(card, title, sub, sw) { sw.toggle() }
    }

    private fun openOrToast(i: Intent) {
        try { startActivity(i) } catch (e: Exception) { Toast.makeText(this, getString(R.string.cannot_open_android_screen), Toast.LENGTH_LONG).show() }
    }

    // ------------------------------------------------------------------ DNS
    private fun refreshDns() {
        dnsPrimarySub?.text = Prefs.dnsPrimary
        dnsSecondarySub?.text = Prefs.dnsSecondary.ifEmpty { getString(R.string.none) }
    }

    private fun validIpv4(v: String): Boolean {
        val p = v.split('.')
        return p.size == 4 && p.all { it.isNotEmpty() && it.length <= 3 && it.all { ch -> ch.isDigit() } && it.toInt() in 0..255 }
    }

    private fun askDns(primary: Boolean) {
        val input = EditText(this).apply {
            setText(if (primary) Prefs.dnsPrimary else Prefs.dnsSecondary)
            hint = if (primary) "1.1.1.1" else getString(R.string.dns_secondary_hint)
            inputType = InputType.TYPE_CLASS_PHONE
            setTextColor(getColor(R.color.white)); setHintTextColor(getColor(R.color.grey))
        }
        val box = LinearLayout(this).apply { setPadding(px(24), px(8), px(24), 0); addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        AlertDialog.Builder(this).setTitle(getString(if (primary) R.string.dns_primary else R.string.dns_secondary)).setView(box)
            .setPositiveButton(getString(R.string.save)) { _, _ ->
                val v = input.text.toString().trim()
                when {
                    v.isEmpty() && !primary -> { Prefs.dnsSecondary = "" }
                    !validIpv4(v) -> { Toast.makeText(this, getString(R.string.enter_valid_ipv4), Toast.LENGTH_LONG).show(); return@setPositiveButton }
                    primary -> Prefs.dnsPrimary = v
                    else -> Prefs.dnsSecondary = v
                }
                refreshDns()
                Toast.makeText(this, getString(R.string.applies_next_connect), Toast.LENGTH_SHORT).show()
            }.setNegativeButton(getString(R.string.cancel), null).show()
    }
}
