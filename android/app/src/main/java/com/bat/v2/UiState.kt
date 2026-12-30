package com.bat.v2

import com.bat.v2.core.Server

/**
 * Display-only state for the redesigned UI: what the certificate situation of a server is,
 * and the small country badge shown on its card. Nothing here changes how a connection is
 * made — an unverified certificate still passes exactly as before, the UI only says so.
 */
object CertUi {

    /**
     * [short] is the chip on a server card, [long] the line in Diagnostics.
     * [badge] is the tiny label on the connection panel (under the ping),
     * and [description] its full contentDescription, so the compact badge
     * never hides what the state means — "U·A" still reads out in full.
     */
    class State(val short: String, val long: String, val badge: String, val description: String,
                val colorRes: Int, val bgRes: Int, val iconRes: Int)

    fun of(context: android.content.Context, s: Server): State = when {
        s.security == "reality" -> {
            val label = context.getString(R.string.cert_reality_label)
            val detail = context.getString(R.string.cert_reality_detail)
            State(label, detail, label, detail, R.color.grey2, R.drawable.bg_chip_neutral, R.drawable.ic_shield)
        }
        s.security != "tls" ->
            if (s.protocol == "ss") {
                val label = context.getString(R.string.cert_cipher_label)
                val detail = context.getString(R.string.cert_cipher_detail)
                State(label, detail, label, detail, R.color.grey2, R.drawable.bg_chip_neutral, R.drawable.ic_shield)
            } else {
                val label = context.getString(R.string.cert_no_tls_label)
                val detail = context.getString(R.string.cert_no_tls_detail)
                State(label, detail, label, detail, R.color.warn, R.drawable.bg_chip_warn, R.drawable.ic_shield_alert)
            }
        s.pin.isNotBlank() -> {
            val label = context.getString(R.string.cert_pinned_label)
            val detail = context.getString(R.string.cert_pinned_detail)
            State(label, detail, label, detail, R.color.ok, R.drawable.bg_chip_ok, R.drawable.ic_shield)
        }
        s.insecure -> State(context.getString(R.string.cert_no_check_label),
            context.getString(R.string.cert_link_insecure_detail), context.getString(R.string.cert_no_check_label),
            context.getString(R.string.cert_link_insecure_accessibility),
            R.color.warn, R.drawable.bg_chip_warn, R.drawable.ic_shield_alert)
        s.vcn.isNotBlank() -> {
            val label = context.getString(R.string.cert_verified_label)
            val detail = context.getString(R.string.cert_verified_detail)
            State(label, detail, label, detail, R.color.ok, R.drawable.bg_chip_ok, R.drawable.ic_shield)
        }
        Prefs.allowUnverified -> State(context.getString(R.string.cert_no_check_label),
            context.getString(R.string.cert_settings_insecure_detail), context.getString(R.string.cert_no_check_label),
            context.getString(R.string.cert_settings_insecure_accessibility),
            R.color.warn, R.drawable.bg_chip_warn, R.drawable.ic_shield_alert)
        s.autoPin || Prefs.autoPin -> State(context.getString(R.string.cert_unverified_allowed_label),
            context.getString(R.string.cert_unverified_allowed_detail), context.getString(R.string.cert_unverified_allowed_badge),
            context.getString(R.string.cert_unverified_allowed_accessibility),
            R.color.warn, R.drawable.bg_chip_warn, R.drawable.ic_shield_alert)
        else -> {
            val label = context.getString(R.string.cert_check_on_label)
            val detail = context.getString(R.string.cert_check_on_detail)
            State(label, detail, label, detail, R.color.ok, R.drawable.bg_chip_ok, R.drawable.ic_shield)
        }
    }
}

object ServerBadge {
    /**
     * Two-letter country code for the card badge, taken only from what the name itself says:
     * a flag emoji (🇩🇪) or a leading code token ("DE Frankfurt", "[NL] Amsterdam").
     * Returns null when the name carries no country — the badge is then hidden, never guessed.
     * The badge itself is drawn by FlagBadgeView from FlagSpecs data, never from the
     * emoji: some device fonts render flag emoji as bare letters instead of a flag.
     */
    fun code(name: String): String? {
        // flag emoji = two regional-indicator symbols U+1F1E6..U+1F1FF
        val cps = name.codePoints().toArray()
        for (i in 0 until cps.size - 1) {
            val a = cps[i]; val b = cps[i + 1]
            if (a in 0x1F1E6..0x1F1FF && b in 0x1F1E6..0x1F1FF)
                return "" + ('A' + (a - 0x1F1E6)) + ('A' + (b - 0x1F1E6))
        }
        val first = name.trim().trimStart('[', '(', '{').split(Regex("[\\s\\]})|·\\-–—/]+")).firstOrNull() ?: return null
        return if (first.length == 2 && first.all { it in 'A'..'Z' }) first else null
    }

    /** the name without its flag emoji (the badge already shows the country) */
    fun displayName(name: String): String {
        if (code(name) == null) return name
        val sb = StringBuilder()
        var skip = 0
        for (cp in name.codePoints().toArray()) {
            if (cp in 0x1F1E6..0x1F1FF && skip < 2) { skip++; continue }
            sb.appendCodePoint(cp)
        }
        return sb.toString().trim().ifBlank { name }
    }
}
