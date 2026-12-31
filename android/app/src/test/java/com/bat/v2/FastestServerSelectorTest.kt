package com.bat.v2

import com.bat.v2.core.FastestServerSelector
import com.bat.v2.core.Server
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FastestServerSelectorTest {
    @Test
    fun selectsTheLowestSuccessfulLatencyAndSkipsFailures() {
        val slow = Server(id = "slow")
        val dead = Server(id = "dead")
        val fast = Server(id = "fast")
        assertEquals(fast, FastestServerSelector.select(listOf(slow, dead, fast), mapOf(
            "slow" to 183L,
            "dead" to -1L,
            "fast" to 27L
        )))
    }

    @Test
    fun skipsUnmeasuredAndInFlightServers() {
        val waiting = Server(id = "waiting")
        val measuring = Server(id = "measuring")
        assertNull(FastestServerSelector.select(listOf(waiting, measuring), mapOf("measuring" to -2L)))
    }

    @Test
    fun returnsNullWhenNoServerResponded() {
        val a = Server(id = "a")
        val b = Server(id = "b")
        assertNull(FastestServerSelector.select(listOf(a, b), mapOf("a" to -1L, "b" to -1L)))
    }
}
