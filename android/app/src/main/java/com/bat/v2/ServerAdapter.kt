package com.bat.v2

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bat.v2.core.Server

class ServerAdapter(
    private val items: List<Server>,
    private val selectedId: () -> String?,
    private val connectedId: () -> String?,
    private val pings: Map<String, Long>,
    private val pingErrors: Map<String, String>,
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
        val certChip: View = v.findViewById(R.id.certChip)
        val certIcon: ImageView = v.findViewById(R.id.imgCert)
        val certText: TextView = v.findViewById(R.id.tvCert)
        val ping: TextView = v.findViewById(R.id.tvPing)
        val favorite: ImageButton = v.findViewById(R.id.btnFavorite)
        val divider: View = v.findViewById(R.id.actionsDivider)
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
        h.proto.text = s.protocol.uppercase()
        h.host.text = "${s.address}:${s.port}"
        h.net.text = "${s.network}/${s.security}" + if (s.fragment) " · frag" else ""

        val cert = CertUi.of(s)
        h.certChip.setBackgroundResource(cert.bgRes)
        h.certIcon.setImageResource(cert.iconRes)
        h.certIcon.setColorFilter(ctx.getColor(cert.colorRes))
        h.certText.text = cert.short
        h.certText.setTextColor(ctx.getColor(cert.colorRes))

        h.favorite.setColorFilter(ctx.getColor(if (s.favorite) R.color.white else R.color.faint))
        h.favorite.contentDescription = if (s.favorite) "Remove from favorites" else "Add to favorites"
        h.favorite.setOnClickListener { onFavorite(s) }

        val p = pings[s.id]
        when {
            p == null -> { h.ping.text = "- ms"; h.ping.setTextColor(ctx.getColor(R.color.grey)) }
            p > 0 -> {
                // this is a TCP handshake with whatever answers the server's host, not a round trip to the
                // machine: the name says so and the colour keeps it apart from the real number on the card
                h.ping.text = "$p ms"
                h.ping.setTextColor(ctx.getColor(R.color.ok))
                h.ping.contentDescription = "real delay: a request through this server, in milliseconds"
            }
            p == -2L -> { h.ping.text = "···"; h.ping.setTextColor(ctx.getColor(R.color.grey)) }
            else -> {
                h.ping.text = pingErrors[s.id] ?: "fail"
                h.ping.setTextColor(ctx.getColor(R.color.err))
            }
        }

        h.card.setBackgroundResource(if (selected) R.drawable.bg_card_selected else R.drawable.bg_card)
        h.divider.visibility = if (selected) View.VISIBLE else View.GONE
        h.actions.visibility = if (selected) View.VISIBLE else View.GONE
        h.card.setOnClickListener { onSelect(s) }
        h.pingBtn.setOnClickListener { onPing(s) }
        h.share.setOnClickListener { onShare(s) }
        h.edit.setOnClickListener { onEdit(s) }
        h.del.setOnClickListener { onDelete(s) }
    }
}
