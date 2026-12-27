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

    /** consecutive failed probes before the tunnel is considered dead */
    const val FAILURES_TO_RECOVER = 3

    /** two recoveries closer than this are the same drop seen twice, not two drops */
    const val MIN_GAP_MS = 20_000L

    const val FIRST_BACKOFF_MS = 15_000L
    const val MAX_BACKOFF_MS = 300_000L

    /** a start that never reports a state must not block recovery forever */
    const val START_WATCHDOG_MS = 20_000L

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

    /** false while the tunnel is inside its warm-up window, when a probe says nothing about it */
    fun probeCounts(connectedAt: Long, now: Long): Boolean =
        connectedAt <= 0L || now - connectedAt >= GRACE_MS
}
