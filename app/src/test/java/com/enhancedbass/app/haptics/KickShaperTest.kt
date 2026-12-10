package com.enhancedbass.app.haptics

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class KickShaperTest {
    private fun tap(): IntArray {
        val raw = IntArray(20)
        raw[5] = 255
        raw[6] = 255
        return raw
    }

    @Test
    fun defaultLengthKeepsTheCrispTwoFrameTap() {
        val raw = tap()
        assertArrayEquals(raw, KickShaper.shape(raw, 10, 20, 60))
    }

    @Test
    fun longerKickHoldsThenDecays() {
        val shaped = KickShaper.shape(tap(), 10, 50, 100)
        assertEquals(255, shaped[5])
        assertEquals(255, shaped[6])
        assertEquals(170, shaped[7])
        assertEquals(85, shaped[8])
        assertEquals(0, shaped[9])
    }

    @Test
    fun flatTailKeepsTheLevelUntilTheEnd() {
        val shaped = KickShaper.shape(tap(), 10, 40, 0)
        assertEquals(255, shaped[7])
        assertEquals(255, shaped[8])
        assertEquals(0, shaped[9])
    }
}
