package com.bat.v2.core

/** Picks only completed, successful ping samples. Negative values mean failed or still pending. */
object FastestServerSelector {
    fun select(servers: Iterable<Server>, pings: Map<String, Long>): Server? =
        servers.mapNotNull { server ->
            pings[server.id]?.takeIf { it > 0L }?.let { server to it }
        }.minByOrNull { it.second }?.first
}
