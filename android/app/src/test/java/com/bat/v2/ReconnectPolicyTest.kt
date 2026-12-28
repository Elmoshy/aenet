package com.bat.v2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The guard must turn one drop into at most one recovery, and back off instead of looping. */
class ReconnectPolicyTest {

    @Test
    fun aProbeRightAfterConnectDoesNotCount() {
        val connectedAt = 1_000_000L
        assertFalse(ReconnectPolicy.probeCounts(connectedAt, connectedAt))
        assertFalse(ReconnectPolicy.probeCounts(connectedAt, connectedAt + ReconnectPolicy.GRACE_MS - 1))
        assertTrue(ReconnectPolicy.probeCounts(connectedAt, connectedAt + ReconnectPolicy.GRACE_MS))
    }

    @Test
    fun theFirstRecoveryStartsImmediately() {
        assertEquals(-1L, ReconnectPolicy.waitBeforeRecovery(0L, 5_000L))
    }

    @Test
    fun aSecondDropInsideTheGapIsFoldedIntoTheFirst() {
        val first = 10_000L
        // one second after the first recovery the guard must wait, not tear the tunnel down again
        assertEquals(
            ReconnectPolicy.MIN_GAP_MS - 1_000L,
            ReconnectPolicy.waitBeforeRecovery(first, first + 1_000L)
        )
        // the same moment twice: the second call still waits, it does not run alongside
        assertEquals(
            ReconnectPolicy.MIN_GAP_MS - 1_000L,
            ReconnectPolicy.waitBeforeRecovery(first, first + 1_000L)
        )
    }

    @Test
    fun aDropAfterTheGapRecoversImmediately() {
        val first = 10_000L
        assertEquals(-1L, ReconnectPolicy.waitBeforeRecovery(first, first + ReconnectPolicy.MIN_GAP_MS))
        assertEquals(-1L, ReconnectPolicy.waitBeforeRecovery(first, first + 10 * ReconnectPolicy.MIN_GAP_MS))
    }

    @Test
    fun backoffDoublesUpToTheCap() {
        assertEquals(15_000L, ReconnectPolicy.nextBackoff(0L))
        assertEquals(30_000L, ReconnectPolicy.nextBackoff(15_000L))
        assertEquals(60_000L, ReconnectPolicy.nextBackoff(30_000L))
        assertEquals(120_000L, ReconnectPolicy.nextBackoff(60_000L))
        assertEquals(240_000L, ReconnectPolicy.nextBackoff(120_000L))
        assertEquals(ReconnectPolicy.MAX_BACKOFF_MS, ReconnectPolicy.nextBackoff(240_000L))
        assertEquals(ReconnectPolicy.MAX_BACKOFF_MS, ReconnectPolicy.nextBackoff(ReconnectPolicy.MAX_BACKOFF_MS))
    }

    @Test
    fun oneFailedProbeIsRecheckedAndOnlyTheSecondCounts() {
        // the Windows build acts on the first failure; one re-check keeps a starved probe from tearing
        // down a tunnel that is fine, and two failures still land in about thirty seconds, not minutes
        assertEquals(2, ReconnectPolicy.FAILURES_TO_RECOVER)
        assertEquals(5_000L, ReconnectPolicy.RECHECK_MS)
        assertTrue(ReconnectPolicy.RECHECK_MS < ReconnectPolicy.PROBE_EVERY_MS)
    }

    @Test
    fun aTunnelThatIsStillMovingBytesIsNotDead() {
        // a speed test or a download starves the probe; restarting the tunnel there is what ended the transfer
        val now = 1_000_000L
        assertTrue(ReconnectPolicy.busyEnough(now - 5_000L, now))
        assertTrue(ReconnectPolicy.busyEnough(now - ReconnectPolicy.TRAFFIC_GRACE_MS + 1, now))
        assertFalse(ReconnectPolicy.busyEnough(now - ReconnectPolicy.TRAFFIC_GRACE_MS, now))
        assertFalse(ReconnectPolicy.busyEnough(0L, now))
    }
}
