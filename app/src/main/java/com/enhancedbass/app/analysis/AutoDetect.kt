package com.enhancedbass.app.analysis

import kotlin.math.roundToInt

/**
 * Turns the decoded low/kick-band peaks into haptic lanes.
 *
 * Kicks are found by positive spectral flux in the 90-250 Hz band instead of
 * by the low-band level: a kick attacks through that band, so it still stands
 * out while a sustained bass note is playing. Bass follows the low-band level
 * with a gate and a fast release so the rumble has dynamics instead of being a
 * near-constant drone.
 */
object AutoDetect {
    private const val PERCENTILE = 0.99f
    private const val ONSET_FLOOR = 0.20f
    private const val ONSET_GAP_FRAMES = 6
    private const val ONSET_RADIUS = 2

    private const val BASS_ATTACK = 0.20f
    private const val BASS_RELEASE = 0.05f
    private const val BASS_GATE = 0.06f
    private const val BASS_LEVEL = 0.50f

    /** True at each detected kick attack frame. */
    fun kickOnsets(band: FloatArray): BooleanArray {
        val count = band.size
        val onsets = BooleanArray(count)
        if (count <= ONSET_RADIUS * 2) return onsets

        val bandNorm = normalize(band, count)
        val flux = FloatArray(count)
        for (i in 1 until count) {
            flux[i] = (bandNorm[i] - bandNorm[i - 1]).coerceAtLeast(0f)
        }

        var last = -ONSET_GAP_FRAMES
        for (i in ONSET_RADIUS until count - ONSET_RADIUS) {
            val value = flux[i]
            if (value < ONSET_FLOOR) continue
            var isPeak = true
            for (j in i - ONSET_RADIUS..i + ONSET_RADIUS) {
                if (j != i && flux[j] > value) {
                    isPeak = false
                    break
                }
            }
            if (!isPeak) continue

            if (i - last < ONSET_GAP_FRAMES) {
                // Two attacks inside one 60 ms window: keep the stronger one.
                if (last >= 0 && value > flux[last]) {
                    onsets[last] = false
                    onsets[i] = true
                    last = i
                }
                continue
            }
            onsets[i] = true
            last = i
        }
        return onsets
    }

    /** Sustained bass level, 0..[BASS_LEVEL], with a soft gate and fast decay. */
    fun bassLane(low: FloatArray): ByteArray {
        val normalized = normalize(low, low.size)
        val out = ByteArray(normalized.size)
        var follower = 0f
        for (i in normalized.indices) {
            val value = normalized[i]
            follower += (value - follower) *
                if (value > follower) BASS_ATTACK else BASS_RELEASE
            val gated = ((follower - BASS_GATE) / (1f - BASS_GATE)).coerceIn(0f, 1f)
            out[i] = toByte(gated * BASS_LEVEL)
        }
        return out
    }

    /** Per-value normalisation against the 99th percentile, clamped to 0..1. */
    fun normalize(values: FloatArray, count: Int = values.size): FloatArray {
        if (count <= 0) return FloatArray(0)
        val sorted = values.copyOf(count)
        sorted.sort()
        val peak = sorted[((count - 1) * PERCENTILE).roundToInt().coerceIn(0, count - 1)]
        val scale = if (peak > 1e-5f) 1f / peak else 0f
        return FloatArray(count) { (values[it] * scale).coerceIn(0f, 1f) }
    }

    private fun toByte(value: Float): Byte =
        if (value < 0.045f) 0 else (value * 255f).roundToInt().coerceIn(1, 255).toByte()
}
