package com.enhancedbass.app.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoDetectTest {
    @Test
    fun bandFluxFindsKicksDuringSustainedBass() {
        val frames = 400
        val band = FloatArray(frames)
        val hits = listOf(10, 60, 110, 160, 210, 260, 310, 360)
        for (i in band.indices) band[i] = 0.04f
        for (hit in hits) band[hit] = 0.6f

        val onsets = AutoDetect.kickOnsets(band)
        for (hit in hits) assertTrue("missed $hit", onsets[hit])
        assertEquals(hits.size, onsets.count { it })

        // A quiet bass with no kick-band attack never triggers a kick.
        val bassOnly = AutoDetect.kickOnsets(FloatArray(frames) { 0.2f })
        assertFalse(bassOnly.any { it })
    }

    @Test
    fun closerThanSixtyMsKeepsTheStrongerHit() {
        val band = FloatArray(100) { 0.01f }
        band[20] = 0.3f
        band[24] = 0.8f
        band[80] = 1f
        val onsets = AutoDetect.kickOnsets(band)
        assertFalse(onsets[20])
        assertTrue(onsets[24])
        assertTrue(onsets[80])
    }

    @Test
    fun bassLaneGatesSilenceAndFollowsLevel() {
        val low = FloatArray(300)
        for (i in 100 until 200) low[i] = 0.5f
        val bass = AutoDetect.bassLane(low)
        assertEquals(0, bass[0].toInt())
        assertEquals(0, bass[50].toInt())
        assertTrue((bass[150].toInt() and 0xFF) > 0)
        assertEquals(0, bass[299].toInt())
    }

    @Test
    fun normalizationUsesThePercentilePeak() {
        val values = FloatArray(100) { 0.1f }
        values[50] = 1f
        values[51] = 0.8f
        val normalized = AutoDetect.normalize(values)
        assertEquals(1f, normalized[50], 0.001f)
        assertEquals(0.125f, normalized[0], 0.001f)
    }
}
