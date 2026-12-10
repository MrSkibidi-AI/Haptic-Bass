package com.enhancedbass.app.haptics

import org.junit.Assert.assertEquals
import org.junit.Test

class WaveformBuilderTest {
    private fun track(): HapticTrack {
        val count = 100
        val bass = ByteArray(count)
        val kick = ByteArray(count)
        for (i in 10..11) kick[i] = 255.toByte()
        return HapticTrack(10, bass, kick, count * 10L)
    }

    @Test
    fun firstSegmentCoversRemainderOfCurrentFrame() {
        val segments = WaveformBuilder.buildSegments(
            track = track(),
            fromMs = 5,
            bassGain = 0f,
            kickGain = 1f,
            hasAmplitudeControl = true,
        )!!
        // 5 ms of frame 0, then frames 1-9: the kick still starts at 95 ms.
        assertEquals(95L, segments.first().durationMs)
        var atMs = 0L
        var kickAtMs = -1L
        for (segment in segments) {
            if (segment.amplitude > 0) {
                kickAtMs = atMs
                break
            }
            atMs += segment.durationMs
        }
        assertEquals(95L, kickAtMs)
        assertEquals(20L, segments.first { it.amplitude > 0 }.durationMs)
    }

    @Test
    fun silentTailIsTrimmedToOneShortStep() {
        val segments = WaveformBuilder.buildSegments(
            track = track(),
            fromMs = 0,
            bassGain = 0f,
            kickGain = 1f,
            hasAmplitudeControl = true,
        )!!
        assertEquals(0, segments.last().amplitude)
        assertEquals(20L, segments.last().durationMs)
        // 255 is quantized to the nearest multiple of 8, same as playback.
        assertEquals(248, segments.first { it.amplitude > 0 }.amplitude)
    }

    @Test
    fun envelopeUsesTheSameKickShapeAsPlayback() {
        val envelope = WaveformBuilder.envelope(
            track = track(),
            bassGain = 0f,
            kickGain = 1f,
            kickLengthMs = 40,
            kickDecayPercent = 0,
        )
        assertEquals(10, envelope.frameMs)
        for (i in 10..13) {
            assertEquals(248, envelope.amplitudes[i].toInt() and 0xFF)
        }
        assertEquals(0, envelope.amplitudes[14].toInt() and 0xFF)
    }
}
