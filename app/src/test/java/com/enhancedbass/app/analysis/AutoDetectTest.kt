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
    fun aWeakRepeatInsideOneHundredSixtyMsIsTheSameKick() {
        val band = FloatArray(120) { 0.01f }
        band[20] = 0.8f
        band[33] = 0.3f
        val onsets = AutoDetect.kickOnsets(band)
        assertTrue(onsets[20])
        assertFalse("the kick body was counted twice", onsets[33])
    }

    @Test
    fun aStrongerSecondHitStillCounts() {
        val band = FloatArray(120) { 0.01f }
        // A louder early value keeps the 99th-percentile scale above both hits,
        // so neither one clamps to full scale.
        band[1] = 0.5f
        band[20] = 0.2f
        band[33] = 0.9f
        val onsets = AutoDetect.kickOnsets(band)
        assertTrue("the first real hit survives", onsets[20])
        assertTrue("the stronger second hit counts", onsets[33])
    }

    @Test
    fun midBandConfirmationRejectsBassOnlyPeaks() {
        val band = FloatArray(140) { 0.01f }
        band[20] = 0.4f
        band[60] = 0.6f
        band[100] = 1f
        val mid = FloatArray(140) { 0.01f }
        val without = AutoDetect.kickOnsets(band)
        val with = AutoDetect.kickOnsets(band, mid = mid, confirmWithMid = true)
        assertTrue(without[20])
        assertFalse("bass slide was accepted with drum checking", with[20])
        assertTrue("a dominant kick still counts", with[100])
    }

    @Test
    fun sustainedBassNoteIsNotAKick() {
        val frames = 200
        val band = FloatArray(frames) { 0.02f }
        val high = FloatArray(frames) { 0.02f }
        // A bass note starts and then holds: the attack is sharp but there is
        // no decay and no click, which is exactly the shape that used to
        // become a kick.
        for (i in 40 until frames) band[i] = 0.72f

        val onsets = AutoDetect.kickOnsets(band, high = high)
        assertFalse("held bass was counted as kicks", onsets.any { it })
    }

    @Test
    fun broadbandClickConfirmsAKickOverLoudBass() {
        val frames = 200
        val band = FloatArray(frames) { 0.3f }
        val high = FloatArray(frames) { 0.3f }
        band[100] = 1f
        high[100] = 1f
        // Keep the 99th-percentile scale at full level despite the one click.
        for (i in 190..192) {
            band[i] = 1f
            high[i] = 1f
        }

        val onsets = AutoDetect.kickOnsets(band, high = high)
        assertTrue("the kick click was missed", onsets[100])
    }

    @Test
    fun hardstyleKicksOnEveryBeatAreAllFound() {
        val frames = 400
        val band = FloatArray(frames) { 0.08f }
        val high = FloatArray(frames) { 0.05f }
        val hits = listOf(20, 60, 100, 140, 180, 220, 260, 300, 340, 380)
        for (hit in hits) {
            // 90-250 Hz body jumps, then rings out over the next ~80 ms.
            band[hit] = 1f
            for (j in 1..7) {
                if (hit + j < frames) band[hit + j] = (1f - j * 0.12f).coerceAtLeast(0.08f)
            }
            high[hit] = 1f
        }

        val onsets = AutoDetect.kickOnsets(band, high = high)
        for (hit in hits) assertTrue("missed beat at $hit", onsets[hit])
        assertEquals(hits.size, onsets.count { it })
    }

    @Test
    fun hiHatsAloneDoNotBecomeKicks() {
        val frames = 300
        val band = FloatArray(frames) { 0.1f }
        val high = FloatArray(frames) { 0.05f }
        for (i in 20 until frames step 25) high[i] = 1f

        val onsets = AutoDetect.kickOnsets(band, high = high)
        assertFalse("hats were counted as kicks", onsets.any { it })
    }

    @Test
    fun bassLaneFollowsLoudAndQuietSections() {
        val low = FloatArray(300) { 0.1f }
        for (i in 100 until 200) low[i] = 0.5f
        // Keep the loud section below the 99th-percentile scaling.
        low[50] = 0.5f
        low[250] = 0.5f
        val bass = AutoDetect.bassLane(low)

        assertTrue((bass[150].toInt() and 0xFF) >= 240)
        val quiet = bass[240].toInt() and 0xFF
        assertTrue("quiet section should fade down, was $quiet", quiet in 5..80)
    }

    @Test
    fun kickDuckingPullsTheBassSustainDown() {
        val bass = ByteArray(60) { 200.toByte() }
        val onsets = BooleanArray(60).apply { this[20] = true }
        val ducked = AutoDetect.duckBassForKicks(bass, onsets, 10)
        // The quiet run starts 2 frames early so the kick rises out of it.
        assertEquals(200, ducked[17].toInt() and 0xFF)
        assertTrue((ducked[18].toInt() and 0xFF) < 100)
        assertTrue((ducked[20].toInt() and 0xFF) < 100)
        assertTrue((ducked[34].toInt() and 0xFF) > (ducked[20].toInt() and 0xFF))
    }

    @Test
    fun bassLaneGatesSilenceAndFollowsLevel() {
        val low = FloatArray(300)
        for (i in 100 until 200) low[i] = 0.5f
        val bass = AutoDetect.bassLane(low)
        assertEquals(0, bass[0].toInt())
        assertEquals(0, bass[50].toInt())
        // Analysed bass reaches full scale, same as a 100% manual clip.
        assertTrue((bass[150].toInt() and 0xFF) >= 240)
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
