package com.enhancedbass.app.haptics

import android.os.VibrationEffect
import android.util.Log
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class BuiltEffect(
    val effect: VibrationEffect,
    val durationMs: Long,
    val segmentCount: Int,
)

/** One timing/amplitude step of the waveform, shared with the JSON export. */
data class WaveformSegment(
    val durationMs: Long,
    val amplitude: Int,
)

/** Per-frame intensity preview used by the editor's VIBE strip. */
data class VibrationEnvelope(
    val frameMs: Int,
    val amplitudes: ByteArray,
)

object WaveformBuilder {
    private const val TAG = "EnhancedBass"
    private const val MAX_SEGMENTS = 4_000

    fun build(
        track: HapticTrack,
        fromMs: Long,
        bassGain: Float,
        kickGain: Float,
        hasAmplitudeControl: Boolean,
        bassOverride: IntArray? = null,
        kickOverride: IntArray? = null,
        speed: Float = 1f,
        kickLengthMs: Int = KickShaper.DEFAULT_LENGTH_MS,
        kickDecayPercent: Int = 0,
    ): BuiltEffect? {
        val segments = buildSegments(
            track, fromMs, bassGain, kickGain, hasAmplitudeControl,
            bassOverride, kickOverride, speed, kickLengthMs, kickDecayPercent,
        ) ?: return null
        val timings = LongArray(segments.size) { segments[it].durationMs }
        val amplitudes = IntArray(segments.size) { segments[it].amplitude }
        val effect = VibrationEffect.createWaveform(timings, amplitudes, -1)
        return BuiltEffect(effect, timings.sum(), segments.size)
    }

    /** The same steps the vibrator plays, without touching the vibrator. */
    fun buildSegments(
        track: HapticTrack,
        fromMs: Long,
        bassGain: Float,
        kickGain: Float,
        hasAmplitudeControl: Boolean,
        bassOverride: IntArray? = null,
        kickOverride: IntArray? = null,
        speed: Float = 1f,
        kickLengthMs: Int = KickShaper.DEFAULT_LENGTH_MS,
        kickDecayPercent: Int = 0,
    ): List<WaveformSegment>? {
        if (track.frameMs <= 0 || track.frameCount == 0) return null
        val origin = fromMs.coerceAtLeast(0)
        val startFrame = (origin / track.frameMs)
            .toInt()
            .coerceIn(0, track.frameCount)
        if (startFrame >= track.frameCount) return null

        val bass = bassGain.coerceIn(0f, 1f)
        val kick = kickGain.coerceIn(0f, 1f)
        if (bass == 0f && kick == 0f) return null
        val kickLane = if (kick > 0f) {
            shapeKickLane(track, kickOverride, kickLengthMs, kickDecayPercent)
        } else {
            null
        }
        val clampedSpeed = speed.coerceIn(0.1f, 3f)
        val frameDurationMs = (track.frameMs / clampedSpeed)
            .roundToLong()
            .coerceAtLeast(1L)
        // Cached frames sit on a 10 ms grid; the playhead does not. Play the
        // remainder of the current frame first so every later frame boundary
        // stays on the audio grid instead of drifting by up to a frame.
        val firstFrameMs = track.frameMs - (origin % track.frameMs)
        val firstDurationMs = (firstFrameMs / clampedSpeed)
            .roundToLong()
            .coerceAtLeast(1L)
        val segments = if (hasAmplitudeControl) {
            buildAmplitudeSegments(
                track, startFrame, firstDurationMs, bass, kick, bassOverride, kickLane,
                frameDurationMs,
            )
        } else {
            buildPulseSegments(
                track, startFrame, bass, kick, bassOverride, kickLane, frameDurationMs,
            )
        }
        if (segments.isEmpty()) return null
        return limit(segments).map { WaveformSegment(it.durationMs, it.amplitude) }
    }

    /**
     * The composed per-frame intensity, same gains and shaping as playback.
     * Used only for the editor preview; it never touches the vibrator.
     */
    fun envelope(
        track: HapticTrack,
        bassGain: Float,
        kickGain: Float,
        bassOverride: IntArray? = null,
        kickOverride: IntArray? = null,
        kickLengthMs: Int = KickShaper.DEFAULT_LENGTH_MS,
        kickDecayPercent: Int = 0,
    ): VibrationEnvelope {
        val bass = bassGain.coerceIn(0f, 1f)
        val kick = kickGain.coerceIn(0f, 1f)
        val kickLane = if (kick > 0f) {
            shapeKickLane(track, kickOverride, kickLengthMs, kickDecayPercent)
        } else {
            null
        }
        val amplitudes = ByteArray(track.frameCount) { i ->
            val bassFrame = bassOverride?.get(i) ?: track.bassAt(i)
            val kickFrame = kickLane?.get(i) ?: track.kickAt(i)
            quantize(max(bassFrame * bass, kickFrame * kick).roundToInt()).toByte()
        }
        return VibrationEnvelope(track.frameMs, amplitudes)
    }

    /**
     * Applies the kick envelope without touching the cached analysis or the
     * user's clips. Returns null when the cached/override lane is unchanged.
     */
    private fun shapeKickLane(
        track: HapticTrack,
        kickOverride: IntArray?,
        kickLengthMs: Int,
        kickDecayPercent: Int,
    ): IntArray? {
        val frames = (kickLengthMs.toFloat() / track.frameMs)
            .roundToInt()
            .coerceIn(2, KickShaper.MAX_LENGTH_MS / track.frameMs)
        if (frames <= 2 && kickDecayPercent <= 0) return kickOverride
        val raw = IntArray(track.frameCount) { i ->
            kickOverride?.get(i) ?: track.kickAt(i)
        }
        return KickShaper.shape(raw, track.frameMs, kickLengthMs, kickDecayPercent)
    }

    /** Flagship LRA: bass and kick channels with independent strength. */
    private fun buildAmplitudeSegments(
        track: HapticTrack,
        startFrame: Int,
        firstDurationMs: Long,
        bassGain: Float,
        kickGain: Float,
        bassOverride: IntArray?,
        kickLane: IntArray?,
        frameDurationMs: Long,
    ): ArrayList<Segment> {
        val segments = ArrayList<Segment>(track.frameCount - startFrame)
        var duration = firstDurationMs
        for (i in startFrame until track.frameCount) {
            val bassFrame = bassOverride?.get(i) ?: track.bassAt(i)
            val kickFrame = kickLane?.get(i) ?: track.kickAt(i)
            val bass = bassFrame * bassGain
            val kick = kickFrame * kickGain
            val amplitude = quantize(max(bass, kick).roundToInt())
            append(segments, amplitude, duration)
            duration = frameDurationMs
        }
        trimTrailingOff(segments)
        if (segments.isEmpty()) return segments
        append(segments, 0, 20L)
        return segments
    }

    /** Budget ERM: on/off pulses, no amplitude control needed. */
    private fun buildPulseSegments(
        track: HapticTrack,
        startFrame: Int,
        bassGain: Float,
        kickGain: Float,
        bassOverride: IntArray?,
        kickLane: IntArray?,
        frameDurationMs: Long,
    ): ArrayList<Segment> {
        val frameMs = track.frameMs
        val framesPerBlock = (50 / frameMs).coerceAtLeast(1)
        val threshold = (120 - 80 * max(bassGain, kickGain)).roundToInt().coerceIn(20, 140)
        val segments = ArrayList<Segment>()
        var i = startFrame

        while (i < track.frameCount) {
            val end = (i + framesPerBlock).coerceAtMost(track.frameCount)
            var peak = 0
            for (j in i until end) {
                val bassFrame = bassOverride?.get(j) ?: track.bassAt(j)
                val kickFrame = kickLane?.get(j) ?: track.kickAt(j)
                val bass = (bassFrame * bassGain).roundToInt()
                val kick = (kickFrame * kickGain).roundToInt()
                peak = max(peak, max(bass, kick))
            }
            append(
                segments,
                if (peak >= threshold) 255 else 0,
                (end - i).toLong() * frameDurationMs,
            )
            i = end
        }

        trimTrailingOff(segments)
        if (segments.isEmpty()) return segments
        append(segments, 0, 300L)
        return segments
    }

    /** Matches the played waveform: silence, a small floor, then 8-step levels. */
    private fun quantize(amplitude: Int): Int = when {
        amplitude <= 0 -> 0
        amplitude < 8 -> 8
        else -> (amplitude / 8) * 8
    }

    private fun append(segments: ArrayList<Segment>, amplitude: Int, durationMs: Long) {
        val last = segments.lastOrNull()
        if (last != null && last.amplitude == amplitude) {
            last.durationMs += durationMs
        } else {
            segments.add(Segment(amplitude, durationMs))
        }
    }

    private fun trimTrailingOff(segments: ArrayList<Segment>) {
        while (segments.isNotEmpty() && segments.last().amplitude == 0) {
            segments.removeAt(segments.lastIndex)
        }
    }

    /**
     * Keep the waveform small enough for OEM limits: quantize amplitude first,
     * then merge neighbours if the song still produces too many segments.
     */
    private fun limit(source: ArrayList<Segment>): List<Segment> {
        var segments: ArrayList<Segment> = source
        var step = 8
        while (segments.size > MAX_SEGMENTS && step <= 64) {
            val next = ArrayList<Segment>(segments.size)
            for (segment in segments) {
                val amplitude = if (segment.amplitude == 0) {
                    0
                } else {
                    max(step, (segment.amplitude / step) * step)
                }
                append(next, amplitude, segment.durationMs)
            }
            segments = next
            step *= 2
        }

        while (segments.size > MAX_SEGMENTS) {
            val next = ArrayList<Segment>((segments.size + 1) / 2)
            var i = 0
            while (i < segments.size) {
                if (i + 1 < segments.size) {
                    append(
                        next,
                        max(segments[i].amplitude, segments[i + 1].amplitude),
                        segments[i].durationMs + segments[i + 1].durationMs,
                    )
                } else {
                    append(next, segments[i].amplitude, segments[i].durationMs)
                }
                i += 2
            }
            segments = next
        }

        if (segments.size != source.size) {
            Log.w(TAG, "Waveform coarsened ${source.size} -> ${segments.size} segments")
        }
        return segments
    }

    private class Segment(val amplitude: Int, var durationMs: Long)
}
