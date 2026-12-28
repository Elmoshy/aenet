package com.bat.v2

/**
 * Timing rules for [Guard], kept free of Android so they can be tested on the JVM.
 *
 * The rule the guard must obey: one drop produces at most one recovery. A recovery is refused
 * while the tunnel is still warming up, while another recovery is in flight, or while the
 * previous one is still recent. Repeated failures back off instead of looping.
 */
object ReconnectPolicy {
    /** a tunnel that just came up gets this long before a failed probe counts against it */
    const val GRACE_MS = 20_000L

    /**
     * A failed probe is re-checked once, five seconds later, and only the second failure counts as a
     * dead tunnel. The Windows build acts on the first failure; one re-check keeps a starved probe from
     * tearing down a tunnel that is fine, without the two-to-four minutes three failures used to cost.
     */
    const val FAILURES_TO_RECOVER = 2

    /** how long after a failed probe the tunnel is looked at again before it is called dead */
    const val RECHECK_MS = 5_000L

    /** two recoveries closer than this are the same drop seen twice, not two drops */
    const val MIN_GAP_MS = 20_000L

    const val FIRST_BACKOFF_MS = 15_000L
    const val MAX_BACKOFF_MS = 300_000L

    /** a start that never reports a state must not block recovery forever */
    const val START_WATCHDOG_MS = 20_000L

    /**
     * How often a live tunnel is probed. The probe is one request through the tunnel, so it costs
     * traffic of its own; at 25 s it ran 144 requests an hour on the same path as the user's traffic,
     * and three failures are needed before anything happens, so a slower beat costs little.
     */
    const val PROBE_EVERY_MS = 25_000L

    /**
     * How long to wait before a recovery may start, or -1 when it may start now.
     * [lastRecoverAt] is 0 when nothing has been recovered yet.
     */
    fun waitBeforeRecovery(lastRecoverAt: Long, now: Long): Long {
        if (lastRecoverAt <= 0L) return -1L
        val left = MIN_GAP_MS - (now - lastRecoverAt)
        return if (left > 0L) left else -1L
    }

    /** the delay to use after a failed attempt: 15s, 30s, 60s ... capped at [MAX_BACKOFF_MS] */
    fun nextBackoff(current: Long): Long =
        if (current <= 0L) FIRST_BACKOFF_MS else minOf(current * 2, MAX_BACKOFF_MS)

    /**
     * A probe that comes back empty while the tunnel is still moving the user's bytes is a busy tunnel,
     * not a dead one: a speed test or a large download starves a small probe for as long as it runs, and
     * restarting the tunnel there is what ends the transfer. Traffic seen inside this window wins over a
     * failed probe.
     */
    const val TRAFFIC_GRACE_MS = 20_000L

    /** true when traffic moved recently enough that a failed probe must not count as a drop */
    fun busyEnough(trafficSeenAt: Long, now: Long): Boolean =
        trafficSeenAt > 0L && now - trafficSeenAt < TRAFFIC_GRACE_MS

    /** false while the tunnel is inside its warm-up window, when a probe says nothing about it */
    fun probeCounts(connectedAt: Long, now: Long): Boolean =
        connectedAt <= 0L || now - connectedAt >= GRACE_MS
}
