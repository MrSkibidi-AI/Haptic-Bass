package com.enhancedbass.app.haptics

import kotlin.math.roundToInt

/**
 * Extends each kick onset with a tail at playback time. The analysed and
 * manual timelines stay two-frame taps, so changing the shape never needs a
 * cache rebuild or rewrites the user's map.
 */
object KickShaper {
    const val MIN_LENGTH_MS = 20
    const val MAX_LENGTH_MS = 80
    const val DEFAULT_LENGTH_MS = 20

    /**
     * @param decayPercent 0 keeps the tail flat; 100 fades it to silence at
     * the end of the kick.
     */
    fun shape(raw: IntArray, frameMs: Int, lengthMs: Int, decayPercent: Int): IntArray {
        if (frameMs <= 0 || raw.isEmpty()) return raw
        val frames = (lengthMs.toFloat() / frameMs)
            .roundToInt()
            .coerceIn(2, MAX_LENGTH_MS / frameMs)
        if (frames <= 2) return raw
        val decay = decayPercent.coerceIn(0, 100) / 100f
        val shaped = raw.copyOf()
        for (i in raw.indices) {
            val level = raw[i]
            if (level <= 0) continue
            // Only the first frame of a tap owns the tail; the second attack
            // frame and overlapping kicks keep their own (higher) values.
            if (i > 0 && raw[i - 1] > 0) continue
            for (j in 1 until frames) {
                val at = i + j
                if (at >= raw.size) break
                val factor = if (j < 2) {
                    1f
                } else {
                    1f - decay * ((j - 1).toFloat() / (frames - 2).toFloat())
                }
                val value = (level * factor).roundToInt().coerceIn(0, 255)
                if (value > shaped[at]) shaped[at] = value
            }
        }
        return shaped
    }
}
