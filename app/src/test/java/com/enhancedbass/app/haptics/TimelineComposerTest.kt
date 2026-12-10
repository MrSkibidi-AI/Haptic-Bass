package com.enhancedbass.app.haptics

import com.enhancedbass.app.data.HapticClip
import com.enhancedbass.app.data.HapticLane
import com.enhancedbass.app.data.TrackProject
import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineComposerTest {
    private fun track(
        kickFrames: Map<Int, Int> = emptyMap(),
        bassFrames: Map<Int, Int> = emptyMap(),
    ): HapticTrack {
        val count = 100
        val bass = ByteArray(count) { (bassFrames[it] ?: 0).toByte() }
        val kick = ByteArray(count) { (kickFrames[it] ?: 0).toByte() }
        return HapticTrack(10, bass, kick, count * 10L)
    }

    @Test
    fun autoOffSilencesAnalysedLanes() {
        val composed = TimelineComposer.compose(
            track = track(kickFrames = mapOf(10 to 255), bassFrames = mapOf(0 to 120)),
            project = TrackProject(autoKick = false, autoBass = false),
            tapsMs = LongArray(0),
            tapLeadMs = 0,
        )
        assertEquals(0, composed.kickOverride!![10])
        assertEquals(0, composed.bassOverride!![0])
    }

    @Test
    fun tapLeadShiftsManualTapEarlier() {
        val composed = TimelineComposer.compose(
            track = track(),
            project = TrackProject(autoKick = false, autoBass = false),
            tapsMs = longArrayOf(500),
            tapLeadMs = 60,
        )
        val kick = composed.kickOverride!!
        assertEquals(255, kick[44])
        assertEquals(255, kick[45])
        assertEquals(0, kick[46])
        assertEquals(0, kick[50])
    }

    @Test
    fun autoKickStaysUnderManualTaps() {
        val composed = TimelineComposer.compose(
            track = track(kickFrames = mapOf(10 to 255)),
            project = TrackProject(autoKick = true, autoBass = true),
            tapsMs = longArrayOf(500),
            tapLeadMs = 0,
        )
        val kick = composed.kickOverride!!
        assertEquals(255, kick[10])
        assertEquals(255, kick[50])
    }

    @Test
    fun kickClipReplacesManualTaps() {
        val clip = HapticClip("k", HapticLane.KICK, startMs = 200, durationMs = 300)
        val composed = TimelineComposer.compose(
            track = track(),
            project = TrackProject(clips = listOf(clip), autoKick = false),
            tapsMs = longArrayOf(500),
            tapLeadMs = 0,
        )
        val kick = composed.kickOverride!!
        assertEquals(255, kick[20])
        assertEquals(0, kick[50])
    }
}
