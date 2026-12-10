package com.enhancedbass.app.haptics

import com.enhancedbass.app.data.HapticClip
import com.enhancedbass.app.data.HapticLane
import kotlin.math.min
import kotlin.math.roundToInt

/** Turns timeline clips into per-frame 0..255 overrides for the waveform builder. */
object TimelineSynth {
    /** Two 10 ms frames at full level: a crisp tap, not a decaying buzz. */
    private const val TAP_FRAMES = 2

    fun kickEnvelope(
        clips: List<HapticClip>,
        grid: BeatGrid,
        frameMs: Int,
        frameCount: Int,
    ): IntArray? {
        val kickClips = clips.filter { it.lane == HapticLane.KICK }
        if (kickClips.isEmpty()) return null
        val envelope = IntArray(frameCount)
        for (clip in kickClips) {
            if (clip.durationMs <= 0) continue
            val endMs = clip.startMs + clip.durationMs
            for (atMs in grid.hits(clip.startMs.coerceAtLeast(0), endMs, clip.division)) {
                writeTap(envelope, (atMs / frameMs).toInt(), clip.intensity)
            }
        }
        return envelope
    }

    fun bassEnvelope(
        clips: List<HapticClip>,
        frameMs: Int,
        frameCount: Int,
    ): IntArray? {
        val bassClips = clips.filter { it.lane == HapticLane.BASS }
        if (bassClips.isEmpty()) return null
        val envelope = IntArray(frameCount)
        for (clip in bassClips) {
            val start = (clip.startMs / frameMs).toInt().coerceIn(0, frameCount)
            val end = ((clip.startMs + clip.durationMs) / frameMs)
                .toInt()
                .coerceIn(start, frameCount)
            if (end <= start) continue

            val level = 255f * clip.intensity.coerceIn(0f, 1f)
            val fadeIn = (clip.fadeInMs / frameMs).toInt().coerceAtLeast(0)
            val fadeOut = (clip.fadeOutMs / frameMs).toInt().coerceAtLeast(0)
            for (i in start until end) {
                val position = i - start
                val remaining = end - 1 - i
                val inGain = if (fadeIn > 0) {
                    smooth((position.toFloat() / fadeIn).coerceIn(0f, 1f))
                } else {
                    1f
                }
                val outGain = if (fadeOut > 0) {
                    smooth((remaining.toFloat() / fadeOut).coerceIn(0f, 1f))
                } else {
                    1f
                }
                val value = (level * min(inGain, outGain)).roundToInt().coerceIn(0, 255)
                if (value > envelope[i]) envelope[i] = value
            }
        }
        return envelope
    }

    fun tapEnvelope(
        tapsMs: LongArray,
        frameMs: Int,
        frameCount: Int,
    ): IntArray? {
        if (tapsMs.isEmpty()) return null
        val envelope = IntArray(frameCount)
        for (tap in tapsMs) {
            writeTap(envelope, (tap / frameMs).toInt(), 1f)
        }
        return envelope
    }

    private fun writeTap(envelope: IntArray, startFrame: Int, intensity: Float) {
        val level = (255f * intensity.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        if (level == 0) return
        for (offset in 0 until TAP_FRAMES) {
            val frame = startFrame + offset
            if (frame !in envelope.indices) break
            if (level > envelope[frame]) envelope[frame] = level
        }
    }

    /** Ease-in/ease-out curve: gentler at the ends than a straight ramp. */
    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)
}
