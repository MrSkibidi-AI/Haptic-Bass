package com.enhancedbass.app.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveAnalyzerTest {

    private fun run(
        frames: Int,
        low: (Int) -> Float,
        band: (Int) -> Float,
        kickLengthMs: Int = 20,
        kickDecayPercent: Int = 60,
        sensitivity: Float = 0.5f,
        kickDetection: Boolean = true,
    ): List<LiveAnalyzer.Frame> {
        val analyzer = LiveAnalyzer(sensitivity = sensitivity, kickDetection = kickDetection)
        val out = ArrayList<LiveAnalyzer.Frame>(frames)
        for (i in 0 until frames) {
            analyzer.push(low(i), band(i), kickLengthMs, kickDecayPercent)?.let(out::add)
        }
        return out
    }

    @Test
    fun findsKicksOnTopOfSustainedBass() {
        val hits = listOf(50, 100, 150, 200, 250)
        val out = run(
            frames = 300,
            low = { 0.2f },
            band = { i -> if (i in hits) 0.7f else 0.03f },
        )
        val onsets = out.filter { it.onset }.map { it.index.toInt() }
        assertEquals(hits, onsets)
    }

    @Test
    fun firstFrameIsHeldBackForTheFluxCheck() {
        val analyzer = LiveAnalyzer()
        assertNull(analyzer.push(0.1f, 0.01f))
        val second = analyzer.push(0.1f, 0.01f)
        assertEquals(0L, second?.index)
    }

    @Test
    fun steadyBandDoesNotFireAndUsesAlmostAllFrames() {
        val out = run(frames = 120, low = { 0.1f }, band = { 0.2f })
        assertTrue(out.none { it.onset })
        assertEquals(119, out.size)
    }

    @Test
    fun bassLaneAttacksAndReleases() {
        val out = run(
            frames = 320,
            low = { i -> if (i in 100 until 200) 0.5f else 0f },
            band = { 0.02f },
        )
        // 100 frames of silence, then 100 frames of bass: the lane must be up
        // well inside the note.
        assertTrue(out[150].bass > 0.4f)
        // 100 frames after the note ends, the follower has released and is gated.
        assertTrue(out[315].bass < 0.02f)
        assertEquals(0, out[50].bass.toInt())
    }

    @Test
    fun kickDetectionCanBeTurnedOffForMicrophoneNoise() {
        val out = run(
            frames = 300,
            low = { 0.2f },
            band = { i -> if (i % 20 == 0) 0.7f else 0.03f },
            kickDetection = false,
        )
        assertTrue(out.none { it.onset })
        assertTrue(out.any { it.bass > 0.1f })
    }

    @Test
    fun rapidNoiseCannotFireMoreThanEightTimesPerSecond() {
        val out = run(
            frames = 400,
            low = { 0.2f },
            band = { i -> if (i % 4 == 0) 0.8f else 0.03f },
        )
        val onsets = out.filter { it.onset }.map { it.index }
        assertTrue(onsets.isNotEmpty())
        assertTrue(
            "onsets were ${onsets.take(20)}",
            onsets.zipWithNext().all { (a, b) -> b - a >= 10 },
        )
    }

    @Test
    fun kickTailFollowsTheConfiguredShape() {
        val out = run(
            frames = 100,
            low = { 0.3f },
            band = { i -> if (i == 30) 0.8f else 0.02f },
            kickLengthMs = 80,
            kickDecayPercent = 50,
        )
        val onset = out.first { it.onset }
        assertEquals(30L, onset.index)
        val tail = out.filter { it.index in onset.index..onset.index + 7 }
        assertTrue(onset.kick > 0.5f)
        assertTrue(tail.last().kick > 0f)
        assertTrue(tail.last().kick < onset.kick)
        assertEquals(0f, out.first { it.index == onset.index + 8 }.kick, 0.001f)
    }
}
