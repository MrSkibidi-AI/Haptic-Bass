package com.enhancedbass.app.haptics

import com.enhancedbass.app.data.HapticClip
import com.enhancedbass.app.data.HapticLane
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineSynthTest {
    private val frameMs = 10
    private val grid = BeatGrid(120f, 0)

    @Test
    fun kickClipRepeatsOnGrid() {
        val clip = HapticClip(
            id = "k",
            lane = HapticLane.KICK,
            startMs = 0,
            durationMs = 1_000,
            intensity = 1f,
            division = 4,
        )
        val envelope = TimelineSynth.kickEnvelope(listOf(clip), grid, frameMs, 200)!!
        assertEquals(255, envelope[0])
        assertEquals(255, envelope[50])
        assertEquals(0, envelope[25])
    }

    @Test
    fun oneHitKickFiresOnceAndIntensityScalesPeak() {
        val clip = HapticClip(
            id = "k",
            lane = HapticLane.KICK,
            startMs = 100,
            durationMs = 500,
            intensity = 0.5f,
        )
        val envelope = TimelineSynth.kickEnvelope(listOf(clip), grid, frameMs, 100)!!
        assertEquals(128, envelope[10])
        assertEquals(128, envelope[11])
        assertEquals(0, envelope[12])
        assertEquals(0, envelope[60])
    }

    @Test
    fun bassFadesInAndOut() {
        val bass = HapticClip(
            id = "b",
            lane = HapticLane.BASS,
            startMs = 0,
            durationMs = 1_000,
            intensity = 1f,
            fadeInMs = 100,
            fadeOutMs = 100,
        )
        val envelope = TimelineSynth.bassEnvelope(listOf(bass), frameMs, 100)!!
        assertEquals(0, envelope[0])
        assertEquals(255, envelope[50])
        assertEquals(0, envelope[99])
    }

    @Test
    fun bassFadeEasesInAndOut() {
        val bass = HapticClip(
            id = "b",
            lane = HapticLane.BASS,
            startMs = 0,
            durationMs = 1_000,
            intensity = 1f,
            fadeInMs = 200,
            fadeOutMs = 0,
        )
        val envelope = TimelineSynth.bassEnvelope(listOf(bass), frameMs, 100)!!
        // 25% into the fade: smoothstep gives ~0.156, a straight ramp would be 0.25.
        assertEquals(40, envelope[5])
        assertEquals(255, envelope[50])
    }

    @Test
    fun laneFiltersReturnNullWhenEmpty() {
        val bass = HapticClip("b", HapticLane.BASS, 0, 500, 1f)
        assertNull(TimelineSynth.kickEnvelope(listOf(bass), grid, frameMs, 100))
        assertTrue(TimelineSynth.kickEnvelope(emptyList(), grid, frameMs, 100) == null)
    }

    @Test
    fun gridHitsAndSnapUseSixteenths() {
        assertEquals(listOf(0L, 500L), grid.hits(0, 1_000, 4))
        assertEquals(8, grid.hits(100, 1_100, 16).size)
        assertEquals(125L, grid.snap(130))
    }

    @Test
    fun detectFindsTempoOfSteadyKicks() {
        val kick = ByteArray(2_000)
        for (beat in 0 until 40) {
            val start = beat * 50
            for (i in start until start + 3) kick[i] = 255.toByte()
        }
        val detected = BeatGrid.detect(kick, frameMs)
        assertTrue(kotlin.math.abs(detected.bpm - 120f) < 1f)
    }
}
