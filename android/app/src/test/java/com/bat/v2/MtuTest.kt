package com.bat.v2

import org.junit.Assert.assertEquals
import org.junit.Test

/** The MTU setting is clamped where it is read, so a stored value from any source is usable. */
class MtuTest {

    @Test
    fun theDefaultIsTheSafeMobileValue() {
        assertEquals(1280, Mtu.DEFAULT)
        assertEquals(1280, Mtu.normalize(Mtu.DEFAULT))
    }

    @Test
    fun belowTheRangeGoesToTheMinimum() {
        assertEquals(1200, Mtu.normalize(1000))
        assertEquals(1200, Mtu.normalize(0))
        assertEquals(1200, Mtu.normalize(-5))
    }

    @Test
    fun aboveTheRangeGoesToTheMaximum() {
        assertEquals(1500, Mtu.normalize(1501))
        assertEquals(1500, Mtu.normalize(9000))
    }

    @Test
    fun insideTheRangeIsKept() {
        assertEquals(1200, Mtu.normalize(1200))
        assertEquals(1400, Mtu.normalize(1400))
        assertEquals(1500, Mtu.normalize(1500))
    }
}
