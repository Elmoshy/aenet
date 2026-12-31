package com.bat.v2

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bat.v2.core.Server

class ServerAdapter(
    private val items: List<Server>,
    private val selectedId: () -> String?,
    private val connectedId: () -> String?,
    private val pings: Map<String, Long>,
    private val onSelect: (Server) -> Unit,
    private val onPing: (Server) -> Unit,
    private val onShare: (Server) -> Unit,
    private val onEdit: (Server) -> Unit,
    private val onDelete: (Server) -> Unit,
    private val onFavorite: (Server) -> Unit
) : RecyclerView.Adapter<ServerAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val card: View = v.findViewById(R.id.card)
        val badge: FlagBadgeView = v.findViewById(R.id.flagBadge)
        val liveDot: View = v.findViewById(R.id.liveDot)
        val name: TextView = v.findViewById(R.id.tvName)
        val proto: TextView = v.findViewById(R.id.tvProto)
        val host: TextView = v.findViewById(R.id.tvHost)
        val net: TextView = v.findViewById(R.id.tvNet)
        val certDot: View = v.findViewById(R.id.certDot)
        val ping: TextView = v.findViewById(R.id.tvPing)
        val favorite: ImageButton = v.findViewById(R.id.btnFavorite)
        val actions: View = v.findViewById(R.id.rowActions)
        val pingBtn: ImageButton = v.findViewById(R.id.btnRowPing)
        val share: ImageButton = v.findViewById(R.id.btnShare)
        val edit: ImageButton = v.findViewById(R.id.btnEdit)
        val del: ImageButton = v.findViewById(R.id.btnDel)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_server, parent, false))

    override fun getItemCount() = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val s = items[position]
        val ctx = h.itemView.context
        val selected = s.id == selectedId()

        val code = ServerBadge.code(s.name)
        h.badge.visibility = if (code == null) View.GONE else View.VISIBLE
        h.badge.setCountryCode(code)
        h.liveDot.visibility = if (s.id == connectedId()) View.VISIBLE else View.GONE
        h.name.text = ServerBadge.displayName(s.name)
        h.name.typeface = AppFonts.display(ctx)
        h.proto.text = s.protocol.uppercase()
        h.host.text = "${s.address}:${s.port}"
        h.net.text = "${s.network}/${s.security}" + if (s.fragment) " · " + ctx.getString(R.string.fragment) else ""

        val cert = CertUi.of(ctx, s)
        val tlsCertificate = s.security.equals("tls", ignoreCase = true)
        h.certDot.visibility = if (tlsCertificate) View.VISIBLE else View.GONE
        if (tlsCertificate) {
            val verified = cert.colorRes == R.color.ok
            h.certDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ctx.getColor(if (verified) R.color.ok else R.color.warn))
            }
            h.certDot.contentDescription = cert.description
        } else {
            h.certDot.contentDescription = null
        }

        h.favorite.setColorFilter(ctx.getColor(if (s.favorite) R.color.white else R.color.faint))
        h.favorite.contentDescription = ctx.getString(if (s.favorite) R.string.remove_from_favorites else R.string.add_to_favorites)
        h.favorite.setOnClickListener { onFavorite(s) }

        val p = pings[s.id]
        h.ping.typeface = AppFonts.value(ctx)
        when {
            p == null -> { h.ping.text = "- ms"; h.ping.setTextColor(ctx.getColor(R.color.grey)) }
            p > 0 -> {
                // a successful ping is always green, however slow; only failure is red
                h.ping.text = "$p ms"
                h.ping.setTextColor(ctx.getColor(R.color.ok))
            }
            p == -2L -> { h.ping.text = "···"; h.ping.setTextColor(ctx.getColor(R.color.grey)) }
            else -> { h.ping.text = ctx.getString(R.string.server_fail); h.ping.setTextColor(ctx.getColor(R.color.err)) }
        }

        h.card.setBackgroundResource(if (selected) R.drawable.bg_card_selected else R.drawable.bg_card)
        h.actions.visibility = View.VISIBLE
        h.card.setOnClickListener { onSelect(s) }
        h.pingBtn.setOnClickListener { onPing(s) }
        h.share.setOnClickListener { onShare(s) }
        h.edit.setOnClickListener { onEdit(s) }
        h.del.setOnClickListener { onDelete(s) }
    }
}
