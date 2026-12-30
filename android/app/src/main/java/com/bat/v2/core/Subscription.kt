package com.bat.v2.core

import java.util.UUID

data class Subscription(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val updated: Long = 0L
) {
    fun toMap(): Map<String, Any?> = linkedMapOf("id" to id, "name" to name, "url" to url, "updated" to updated)

    companion object {
        fun fromMap(m: Map<*, *>) = Subscription(
            id = (m["id"] as? String) ?: UUID.randomUUID().toString(),
            name = (m["name"] as? String) ?: "",
            url = (m["url"] as? String) ?: "",
            updated = (m["updated"] as? Number)?.toLong() ?: 0L
        )
    }
}

/**
 * Subscription auto-update schedule. Pure logic (no Android), so it is covered
 * by the core tests. [Subscription.updated] is the last *successful* update of
 * that subscription (0 = never); due-ness is computed from it per subscription,
 * so one failing subscription never holds back or re-triggers the others.
 * An interval of 0 hours means Off.
 */
object SubAutoUpdate {
    val OPTIONS_HOURS = listOf(0, 1, 3, 4, 5, 6, 12, 24)
    const val DEFAULT_HOURS = 6

    /** anything not on the menu (old/corrupt value) falls back to the default */
    fun normalize(hours: Int): Int = if (hours in OPTIONS_HOURS) hours else DEFAULT_HOURS

    fun isDue(updated: Long, now: Long, hours: Int): Boolean {
        val h = normalize(hours)
        if (h == 0) return false
        if (updated <= 0L) return true
        // a timestamp in the future (clock moved back) is simply not due yet
        return now - updated >= h * 3600_000L
    }

    /** when this subscription next becomes due; null when Off or already due */
    fun nextDue(updated: Long, now: Long, hours: Int): Long? {
        val h = normalize(hours)
        if (h == 0 || updated <= 0L) return null
        val at = updated + h * 3600_000L
        return if (at > now) at else null
    }

    fun due(subs: List<Subscription>, now: Long, hours: Int): List<Subscription> =
        subs.filter { isDue(it.updated, now, hours) }

    fun localizedLabel(context: android.content.Context, hours: Int): String = when (val h = normalize(hours)) {
        0 -> context.getString(com.bat.v2.R.string.interval_off)
        1 -> context.getString(com.bat.v2.R.string.interval_every_hour)
        else -> context.getString(com.bat.v2.R.string.interval_every_hours, h)
    }

    fun localizedAgo(context: android.content.Context, ts: Long, now: Long): String {
        if (ts <= 0L) return context.getString(com.bat.v2.R.string.never)
        val mins = (now - ts) / 60_000L
        return when {
            mins < 1 -> context.getString(com.bat.v2.R.string.time_just_now)
            mins < 60 -> context.getString(com.bat.v2.R.string.time_minutes_ago, mins)
            mins < 24 * 60 -> context.getString(com.bat.v2.R.string.time_hours_ago, mins / 60)
            else -> context.getString(com.bat.v2.R.string.time_days_ago, mins / (24 * 60))
        }
    }

    fun localizedInFuture(context: android.content.Context, ts: Long, now: Long): String {
        val mins = (ts - now + 59_999L) / 60_000L
        return when {
            mins < 60 -> context.getString(com.bat.v2.R.string.time_in_minutes, maxOf(mins, 1))
            mins < 24 * 60 -> context.getString(com.bat.v2.R.string.time_in_hours, mins / 60)
            else -> context.getString(com.bat.v2.R.string.time_in_days, mins / (24 * 60))
        }
    }

    fun localizedSummary(context: android.content.Context, subs: List<Subscription>, now: Long, hours: Int): String {
        val h = normalize(hours)
        if (h == 0) return context.getString(com.bat.v2.R.string.summary_off)
        val head = localizedLabel(context, h)
        if (subs.isEmpty()) return context.getString(com.bat.v2.R.string.summary_no_subs, head)
        val last = subs.maxOf { it.updated }
        val lastPart = if (last > 0L)
            context.getString(com.bat.v2.R.string.summary_last_updated, localizedAgo(context, last, now))
        else context.getString(com.bat.v2.R.string.summary_not_updated)
        val next = subs.mapNotNull { nextDue(it.updated, now, h) }.minOrNull()
        val nextPart = when {
            due(subs, now, h).isNotEmpty() -> context.getString(com.bat.v2.R.string.summary_next_due_now)
            next != null -> context.getString(com.bat.v2.R.string.summary_next_update, localizedInFuture(context, next, now))
            else -> context.getString(com.bat.v2.R.string.summary_next_due_now)
        }
        return context.getString(com.bat.v2.R.string.summary_parts, head, lastPart, nextPart)
    }

    fun label(hours: Int): String = when (val h = normalize(hours)) {
        0 -> "Off"
        1 -> "Every 1 hour"
        else -> "Every $h hours"
    }

    /** "just now" / "5 min ago" / "3 h ago" / "2 d ago" / "never" */
    fun ago(ts: Long, now: Long): String {
        if (ts <= 0L) return "never"
        val mins = (now - ts) / 60_000L
        return when {
            mins < 1 -> "just now"
            mins < 60 -> "$mins min ago"
            mins < 24 * 60 -> "${mins / 60} h ago"
            else -> "${mins / (24 * 60)} d ago"
        }
    }

    /** "in 5 min" / "in 3 h" / "in 2 d" for a future timestamp */
    fun inFuture(ts: Long, now: Long): String {
        val mins = (ts - now + 59_999L) / 60_000L   // round up: "in 1 min", not "in 0 min"
        return when {
            mins < 60 -> "in ${maxOf(mins, 1)} min"
            mins < 24 * 60 -> "in ${mins / 60} h"
            else -> "in ${mins / (24 * 60)} d"
        }
    }

    /**
     * One line for Settings / the Subscriptions page: the chosen interval, the
     * most recent successful update and when the next one is due. Never shows
     * the subscription link itself.
     */
    fun summary(subs: List<Subscription>, now: Long, hours: Int): String {
        val h = normalize(hours)
        if (h == 0) return "Off — subscriptions update only when you tap Update"
        val head = label(h)
        if (subs.isEmpty()) return "$head · no subscriptions yet"
        val last = subs.maxOf { it.updated }
        val lastPart = if (last > 0L) "last updated ${ago(last, now)}" else "not updated yet"
        val next = subs.mapNotNull { nextDue(it.updated, now, h) }.minOrNull()
        val nextPart = when {
            due(subs, now, h).isNotEmpty() -> "next update due now"
            next != null -> "next update ${inFuture(next, now)}"
            else -> "next update due now"
        }
        return "$head · $lastPart · $nextPart"
    }
}

object Subs {
    /** subscription bodies are either a plain list of links or the same list in base64 */
    fun decode(body: String): String {
        val t = body.trim()
        if (t.contains("://")) return t
        return try { String(LinkParser.b64(t), Charsets.UTF_8) } catch (e: Exception) { t }
    }

    fun parse(body: String, subId: String): List<Server> =
        LinkParser.parseAll(decode(body)).servers.map { it.copy(sub = subId) }

    private fun key(s: Server) = "${s.protocol}|${s.address}|${s.port}|${s.secret}"

    /**
     * Replaces the servers of one subscription, keeping ids and pins of servers
     * that did not change. A server that stays keeps its place in the list, so
     * an update does not undo a ping ranking; brand-new servers go last.
     */
    fun merge(existing: List<Server>, subId: String, incoming: List<Server>): List<Server> {
        val old = existing.filter { it.sub == subId }.groupBy { key(it) }
        val usedIds = HashSet<String>()
        val updatedByOldId = HashMap<String, Server>()
        val added = ArrayList<Server>()
        for (n in incoming) {
            val o = old[key(n)]?.firstOrNull { it.id !in usedIds }
            if (o != null) {
                usedIds.add(o.id)
                updatedByOldId[o.id] =
                    n.copy(id = o.id, pin = if (n.pin.isBlank()) o.pin else n.pin, fragment = o.fragment, favorite = o.favorite, sub = subId)
            } else added.add(n.copy(sub = subId))
        }
        return existing.mapNotNull { e -> if (e.sub != subId) e else updatedByOldId[e.id] } + added
    }
}
