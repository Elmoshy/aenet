package com.bat.v2

/** The tunnel MTU the user picked. 1280 is the safe default on a mobile network, 1500 the Ethernet maximum. */
object Mtu {
    const val MIN = 1200
    const val MAX = 1500
    const val DEFAULT = 1280

    fun normalize(v: Int): Int = when {
        v < MIN -> MIN
        v > MAX -> MAX
        else -> v
    }
}
