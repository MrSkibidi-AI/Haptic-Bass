package com.enhancedbass.app.data

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class ManualTapStoreTest {
    @Test
    fun loopRangeRemovesTapsHalfOpen() {
        val taps = longArrayOf(100, 999, 1_000, 1_500, 1_999, 2_000, 2_500)
        assertArrayEquals(
            longArrayOf(100, 999, 2_000, 2_500),
            tapsOutsideRange(taps, 1_000, 2_000),
        )
    }

    @Test
    fun emptyOrOutsideRangesLeaveTapsAlone() {
        val taps = longArrayOf(10, 20)
        assertArrayEquals(taps, tapsOutsideRange(taps, 30, 40))
        assertArrayEquals(longArrayOf(), tapsOutsideRange(taps, 0, 100))
    }
}
