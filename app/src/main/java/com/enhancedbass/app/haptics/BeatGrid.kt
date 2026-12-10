package com.enhancedbass.app.haptics

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToLong
import kotlin.math.sin

/** Tempo and beat phase of a track, in track milliseconds. */
class BeatGrid(val bpm: Float, val offsetMs: Long) {
    private val beatMs = 60_000.0 / bpm

    /** One 1/16 note: the editor's snap unit. */
    val sixteenthMs: Double get() = beatMs / 4.0

    fun stepMs(division: Int): Double = beatMs * 4.0 / division

    fun snap(ms: Long): Long {
        val step = sixteenthMs
        return offsetMs + (((ms - offsetMs) / step).roundToLong() * step).roundToLong()
    }

    /** Hit times in [startMs, endMs). Division 0 is a single hit at [startMs]. */
    fun hits(startMs: Long, endMs: Long, division: Int): List<Long> {
        if (division <= 0) return listOf(startMs)
        val step = stepMs(division)
        val out = ArrayList<Long>()
        var index = ceil((startMs - offsetMs) / step).toLong()
        while (true) {
            val at = offsetMs + (index * step).roundToLong()
            if (at >= endMs) break
            if (at >= startMs) out.add(at)
            index++
        }
        return out
    }

    companion object {
        private const val DEFAULT_BPM = 120f
        private const val MIN_BPM = 70.0
        private const val MAX_BPM = 180.0
        private const val BPM_STEP = 0.25
        private const val ONSET_LEVEL = 48

        fun clampBpm(bpm: Float): Float = bpm.coerceIn(40f, 240f)

        /** Tempo search over the kick channel: the candidate whose beats line up best wins. */
        fun detect(kick: ByteArray, frameMs: Int): BeatGrid {
            val onsets = onsets(kick, frameMs)
            if (onsets.size < 4) return BeatGrid(DEFAULT_BPM, 0)
            var bestBpm = MIN_BPM
            var bestStrength = -1.0
            var bpm = MIN_BPM
            while (bpm <= MAX_BPM) {
                val strength = alignment(onsets, bpm).first
                if (strength > bestStrength) {
                    bestStrength = strength
                    bestBpm = bpm
                }
                bpm += BPM_STEP
            }
            return BeatGrid(bestBpm.toFloat(), alignment(onsets, bestBpm).second)
        }

        /** Keeps the user's tempo and finds the beat phase that fits the kicks. */
        fun fit(kick: ByteArray, frameMs: Int, bpm: Float): BeatGrid {
            val clamped = clampBpm(bpm)
            return BeatGrid(clamped, alignment(onsets(kick, frameMs), clamped.toDouble()).second)
        }

        private class Onset(val ms: Double, val weight: Double)

        private fun onsets(kick: ByteArray, frameMs: Int): List<Onset> {
            val out = ArrayList<Onset>()
            var previous = 0
            for (i in kick.indices) {
                val level = kick[i].toInt() and 0xFF
                if (level >= ONSET_LEVEL && previous < ONSET_LEVEL) {
                    out.add(Onset(i.toDouble() * frameMs, level / 255.0))
                }
                previous = level
            }
            return out
        }

        /** Returns (strength 0..1, beat offset) of the onsets folded onto one beat period. */
        private fun alignment(onsets: List<Onset>, bpm: Double): Pair<Double, Long> {
            val period = 60_000.0 / bpm
            var re = 0.0
            var im = 0.0
            var total = 0.0
            for (onset in onsets) {
                val angle = 2 * PI * onset.ms / period
                re += onset.weight * cos(angle)
                im += onset.weight * sin(angle)
                total += onset.weight
            }
            if (total == 0.0) return 0.0 to 0L
            var phase = atan2(im, re) / (2 * PI) * period
            if (phase < 0) phase += period
            return hypot(re, im) / total to phase.roundToLong()
        }
    }
}
