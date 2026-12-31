package com.bat.v2

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.bat.v2.core.CertFetcher
import com.bat.v2.core.Server
import java.util.concurrent.Executors

/** Every field of a server in one form (like NetMod's edit screen). Save writes to the Store. */
class EditActivity : AppCompatActivity() {

    private lateinit var store: Store
    private var base = Server()
    private val texts = LinkedHashMap<String, EditText>()
    private val spinners = LinkedHashMap<String, Spinner>()
    private lateinit var swAuto: Switch
    private lateinit var swFrag: Switch
    private lateinit var swInsecure: Switch
    private val pool = Executors.newSingleThreadExecutor()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        intent.getStringExtra("id")?.let { id -> store.get(id)?.let { base = it } }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(32)) }
        root.addView(title(getString(if (intent.hasExtra("id")) R.string.edit_server_title else R.string.new_server_title)))

        section(root, getString(R.string.server_section))
        text(root, "name", getString(R.string.server_name), base.name)
        spin(root, "protocol", getString(R.string.protocol), listOf("trojan", "vless", "vmess", "ss"), base.protocol)
        text(root, "address", getString(R.string.address), base.address)
        text(root, "port", getString(R.string.port), base.port.toString(), number = true)
        text(root, "secret", getString(R.string.password_uuid), base.secret)
        spin(root, "method", getString(R.string.cipher_security), listOf("", "auto", "aes-128-gcm", "aes-256-gcm", "chacha20-poly1305", "none"), base.method)
        spin(root, "flow", getString(R.string.flow_vless), listOf("", "xtls-rprx-vision"), base.flow)
        text(root, "encryption", getString(R.string.encryption_vless), base.encryption)
        text(root, "alterId", getString(R.string.alter_id_vmess), base.alterId.toString(), number = true)

        section(root, getString(R.string.transport_section))
        spin(root, "network", getString(R.string.network), listOf("tcp", "ws", "grpc", "httpupgrade", "xhttp"), base.network)
        spin(root, "headerType", getString(R.string.header_type_tcp), listOf("none", "http"), base.headerType)
        text(root, "host", getString(R.string.host), base.host)
        text(root, "path", getString(R.string.path_grpc), base.path)
        text(root, "mode", getString(R.string.mode_grpc_xhttp), base.mode)

        section(root, getString(R.string.security_section))
        spin(root, "security", getString(R.string.security), listOf("none", "tls", "reality"), base.security)
        text(root, "sni", getString(R.string.sni), base.sni)
        spin(root, "fp", getString(R.string.fingerprint), listOf("", "chrome", "firefox", "safari", "ios", "android", "edge", "random", "randomized"), base.fp)
        text(root, "alpn", getString(R.string.alpn_comma_separated), base.alpn)
        text(root, "pin", getString(R.string.pinned_certificate_sha256), base.pin)
        root.addView(Button(this).apply {
            text = getString(R.string.read_certificate_from_server)
            setBackgroundResource(R.drawable.bg_btn_ghost); setTextColor(getColor(R.color.white))
            foreground = getDrawable(R.drawable.ripple_touch)
            isAllCaps = false
            setOnClickListener { fetchCert() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(12) })
        swInsecure = Switch(this).apply {
            text = getString(R.string.allow_insecure_desc)
            isChecked = base.insecure
            setTextColor(getColor(R.color.white))
        }
        root.addView(swInsecure)
        text(root, "vcn", getString(R.string.verify_certificate_name_vcn), base.vcn)
        swAuto = Switch(this).apply {
            text = getString(R.string.pin_certificate_auto_desc)
            isChecked = base.autoPin
            setTextColor(getColor(R.color.white))
        }
        root.addView(swAuto)
        swFrag = Switch(this).apply {
            text = getString(R.string.split_tls_hello_desc)
            isChecked = base.fragment
            setTextColor(getColor(R.color.white))
        }
        root.addView(swFrag)
        text(root, "pbk", getString(R.string.reality_public_key), base.pbk)
        text(root, "sid", getString(R.string.reality_short_id), base.sid)
        text(root, "spx", getString(R.string.reality_spider_x), base.spx)

        root.addView(Button(this).apply {
            text = getString(R.string.save)
            setBackgroundResource(R.drawable.bg_btn_white); setTextColor(getColor(R.color.bg))
            foreground = getDrawable(R.drawable.ripple_touch)
            typeface = AppFonts.display(this@EditActivity); isAllCaps = false
            setOnClickListener { save() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(24) })

        setContentView(ScrollView(this).apply { addView(root); setBackgroundColor(getColor(R.color.bg)); isFillViewport = true })
    }

    override fun onDestroy() { pool.shutdownNow(); super.onDestroy() }

    // ------------------------------------------------------------ form helpers
    private fun title(t: String) = TextView(this).apply {
        text = t; textSize = 22f; typeface = AppFonts.display(this@EditActivity)
        setTextColor(getColor(R.color.white))
    }

    private fun section(root: LinearLayout, t: String) = root.addView(TextView(this).apply {
        text = t.uppercase(); textSize = 11.5f; typeface = AppFonts.display(this@EditActivity)
        letterSpacing = 0.14f; setTextColor(getColor(R.color.faint)); setPadding(dp(4), dp(24), 0, dp(4))
    })

    private fun label(root: LinearLayout, t: String) = root.addView(TextView(this).apply {
        text = t; textSize = 12f; setTextColor(getColor(R.color.grey)); setPadding(0, dp(8), 0, 0)
    })

    private fun text(root: LinearLayout, key: String, label: String, value: String, number: Boolean = false) {
        label(root, label)
        val et = EditText(this).apply {
            setText(value); setSingleLine(true); setTextColor(getColor(R.color.white))
            setHintTextColor(getColor(R.color.grey))
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            if (number) inputType = InputType.TYPE_CLASS_NUMBER
            gravity = Gravity.START
        }
        texts[key] = et
        root.addView(et)
    }

    private fun spin(root: LinearLayout, key: String, label: String, options: List<String>, value: String) {
        label(root, label)
        val opts = if (value in options) options else options + value
        val sp = Spinner(this)
        sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, opts.map { if (it.isEmpty()) getString(R.string.spinner_none) else it })
        sp.setSelection(opts.indexOf(value).coerceAtLeast(0))
        spinners[key] = sp
        sp.tag = opts
        root.addView(sp)
    }

    private fun t(k: String) = texts[k]!!.text.toString().trim()

    @Suppress("UNCHECKED_CAST")
    private fun sv(k: String): String {
        val sp = spinners[k]!!
        return (sp.tag as List<String>)[sp.selectedItemPosition]
    }

    private fun collect() = base.copy(
        name = t("name").ifBlank { t("address") },
        protocol = sv("protocol"), address = t("address"),
        port = t("port").toIntOrNull() ?: 443, secret = t("secret"),
        method = sv("method"), flow = sv("flow"), encryption = t("encryption").ifBlank { "none" },
        alterId = t("alterId").toIntOrNull() ?: 0,
        network = sv("network"), headerType = sv("headerType"),
        host = t("host"), path = t("path"), mode = t("mode"),
        security = sv("security"), sni = t("sni"), fp = sv("fp"), alpn = t("alpn"),
        pin = t("pin"), vcn = t("vcn"), autoPin = swAuto.isChecked, insecure = swInsecure.isChecked,
        fragment = swFrag.isChecked,
        pbk = t("pbk"), sid = t("sid"), spx = t("spx")
    )

    private fun save() {
        val s = collect()
        if (s.address.isBlank()) { Toast.makeText(this, getString(R.string.address_empty), Toast.LENGTH_SHORT).show(); return }
        store.upsert(s)
        setResult(RESULT_OK)
        finish()
    }

    private fun fetchCert() {
        val s = collect()
        if (s.address.isBlank()) { Toast.makeText(this, getString(R.string.address_empty), Toast.LENGTH_SHORT).show(); return }
        Toast.makeText(this, getString(R.string.reading_certificate), Toast.LENGTH_SHORT).show()
        pool.execute {
            try {
                // the pin the core understands is the hash of the whole chain, base64
                val h = CertFetcher.chainHash(s.address, s.port, s.sni)
                runOnUiThread { texts["pin"]!!.setText(h) }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, getString(R.string.failed_message, e.message ?: e.toString()), Toast.LENGTH_LONG).show() }
            }
        }
    }
}
