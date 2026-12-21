package com.bat.v2.core

/**
 * Which server auto-failover tries first when the connected one stops working.
 *
 * Servers here are often named with their speed ("DE 41Mbps"), so the speed is
 * read from the name: a number directly attached to Mbps, Mb/s or ميجا. Only
 * that number counts — other numbers in the name (a server number, a data cap
 * like 100GB) are ignored, and a name with no such label has no known speed.
 */
object Failover {

    /** strictly above this many Mbps, a server counts as fast */
    const val MIN_SPEED_MBPS = 30.0

    // a number (western or Arabic-Indic digits, optional decimal part) directly
    // before the unit; the lookarounds keep it from matching the tail of a
    // longer token or a unit that is really part of another word
    private val SPEED = Regex(
        """(?i)(?<![\p{L}\p{N}.])([0-9٠-٩۰-۹]+(?:[.,][0-9٠-٩۰-۹]+)?)\s*-?\s*(?:mbps|mb/s|mbit/s|ميجا|ميغا)(?![\p{L}\p{N}])"""
    )

    /** the speed written in the server name, in Mbps, or null when the name carries none */
    fun speedMbps(name: String): Double? {
        val raw = SPEED.find(name)?.groupValues?.get(1) ?: return null
        val ascii = buildString(raw.length) {
            for (c in raw) append(
                when (c) {
                    in '٠'..'٩' -> '0' + (c - '٠')
                    in '۰'..'۹' -> '0' + (c - '۰')
                    ',' -> '.'
                    else -> c
                }
            )
        }
        return ascii.toDoubleOrNull()
    }

    /**
     * Failover candidates, best first, the current server excluded:
     * 1. fast (speed in the name above [MIN_SPEED_MBPS]) with a known good
     *    ping, lowest ping first — these are what failover should land on;
     * 2. any other server with a known good ping, lowest ping first;
     * 3. servers with no measurement yet, fastest name first;
     * 4. servers whose last ping failed, fastest name first.
     * Tiers 2–4 are the fallback for when no fast, measured server exists:
     * nothing is invented, and every candidate still has to pass the live
     * test in Guard before anything connects to it. The sort is stable, so
     * remaining ties keep their list order.
     */
    fun candidates(servers: List<Server>, currentId: String, pings: Map<String, Long>): List<Server> {
        fun tier(s: Server): Int {
            val p = pings[s.id]
            val fast = (speedMbps(s.name) ?: 0.0) > MIN_SPEED_MBPS
            return when {
                fast && p != null && p > 0 -> 0
                p != null && p > 0 -> 1
                p == null || p == -2L -> 2       // not measured yet / measuring
                else -> 3                        // last ping failed
            }
        }
        return servers.filter { it.id != currentId }.sortedWith(
            compareBy<Server> { tier(it) }
                .thenBy { pings[it.id]?.takeIf { p -> p > 0 } ?: Long.MAX_VALUE }
                .thenByDescending { speedMbps(it.name) ?: -1.0 }
        )
    }
}
