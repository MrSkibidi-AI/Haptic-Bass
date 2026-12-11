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
    private const val ONSET_GAP_FRAMES = 10
    private const val ONSET_RADIUS = 2

    /** A weaker repeat this soon after a hit is the same kick's body, not a new kick. */
    private const val DOUBLE_GAP_FRAMES = 16
    private const val DOUBLE_RATIO = 1.35f

    /** Experimental drum check: a mid-band attack confirms the kick. */
    private const val MID_ONSET_FLOOR = 0.12f
    private const val MID_STRONG_LEVEL = 0.88f

    private const val BASS_ATTACK = 0.20f
    private const val BASS_RELEASE = 0.05f
    private const val BASS_GATE = 0.06f
    /** Full scale, so analysed bass hits as hard as a 100% manual clip. */
    private const val BASS_LEVEL = 1.0f

    private const val DUCK_MS = 140
    private const val DUCK_LEAD_MS = 20
    private const val DUCK_HOLD_MS = 40
    private const val DUCK_LEVEL = 0.15f

    /**
     * True at each detected kick attack frame.
     *
     * [mid] is optional; when [confirmWithMid] is set a kick needs a mid-band
     * attack too, unless the low kick band is already dominant. That rejects
     * bass slides and low room noise without losing a clean 808-style kick.
     */
    fun kickOnsets(
        band: FloatArray,
        mid: FloatArray? = null,
        confirmWithMid: Boolean = false,
    ): BooleanArray {
        val count = band.size
        val onsets = BooleanArray(count)
        if (count <= ONSET_RADIUS * 2) return onsets

        val bandNorm = normalize(band, count)
        val flux = fluxOf(bandNorm, count)
        val midFlux = if (confirmWithMid && mid != null && mid.size >= count) {
            fluxOf(normalize(mid, count), count)
        } else {
            null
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
            if (midFlux != null && !hasMidAttack(midFlux, i, bandNorm[i])) continue

            if (i - last < ONSET_GAP_FRAMES) {
                // Two attacks inside one 100 ms window: keep the stronger one.
                if (last >= 0 && value > flux[last]) {
                    onsets[last] = false
                    onsets[i] = true
                    last = i
                }
                continue
            }
            if (last >= 0 &&
                i - last < DOUBLE_GAP_FRAMES &&
                value < flux[last] * DOUBLE_RATIO
            ) {
                // The body of the previous kick, not a second hit.
                continue
            }
            onsets[i] = true
            last = i
        }
        return onsets
    }

    /**
     * Pulls the sustain down before and during each kick so the tap starts
     * from a quiet motor, then lets the bass swell back over 140 ms.
     */
    fun duckBassForKicks(
        bass: ByteArray,
        onsets: BooleanArray,
        frameMs: Int,
    ): ByteArray {
        if (frameMs <= 0 || bass.isEmpty()) return bass
        val lead = (DUCK_LEAD_MS / frameMs).coerceAtLeast(1)
        val hold = (DUCK_HOLD_MS / frameMs).coerceAtLeast(1)
        val recover = (DUCK_MS / frameMs).coerceAtLeast(1)
        val out = bass.copyOf()
        for (i in onsets.indices) {
            if (!onsets[i]) continue
            val start = (i - lead).coerceAtLeast(0)
            val end = minOf(i + hold + recover, out.size)
            for (j in start until end) {
                val factor = if (j < i + hold) {
                    DUCK_LEVEL
                } else {
                    DUCK_LEVEL + (1f - DUCK_LEVEL) * ((j - i - hold).toFloat() / recover)
                }
                val value = (out[j].toInt() and 0xFF) * factor
                out[j] = value.roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return out
    }

    private fun fluxOf(normalized: FloatArray, count: Int): FloatArray =
        FloatArray(count) { i ->
            if (i == 0) 0f else (normalized[i] - normalized[i - 1]).coerceAtLeast(0f)
        }

    private fun hasMidAttack(midFlux: FloatArray, index: Int, bandLevel: Float): Boolean {
        if (bandLevel >= MID_STRONG_LEVEL) return true
        val from = (index - 1).coerceAtLeast(0)
        val to = (index + 1).coerceAtMost(midFlux.lastIndex)
        for (j in from..to) {
            if (midFlux[j] >= MID_ONSET_FLOOR) return true
        }
        return false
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
