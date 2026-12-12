package com.enhancedbass.app.analysis

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Turns the decoded band peaks into haptic lanes.
 *
 * Kicks are short broadband attacks: the 90-250 Hz body jumps and then falls
 * away, and the 1.5-6 kHz click confirms real drums. A sustained 808 slide or
 * a palm-muted guitar raises the low band without that attack-and-decay shape,
 * so it stays bass instead of becoming a random kick. Bass follows RMS level
 * with a slow attack and a long release, giving the rumble the song's own
 * dynamics and fades instead of a near-constant drone.
 */
object AutoDetect {
    private const val PERCENTILE = 0.99f
    private const val ONSET_FLOOR = 0.14f
    private const val ONSET_GAP_FRAMES = 12
    private const val ONSET_RADIUS = 2

    /** A weaker repeat this soon after a hit is the same kick's body, not a new kick. */
    private const val DOUBLE_GAP_FRAMES = 16
    private const val DOUBLE_RATIO = 1.35f

    /** A kick jumps clear of the previous 40 ms; a slide swells gradually. */
    private const val ATTACK_LOOKBACK = 4
    private const val ATTACK_RATIO = 1.20f
    private const val MIN_BAND_LEVEL = 0.16f
    private const val PROMINENCE = 1.7f
    private const val LOCAL_RADIUS = 8

    /** Attack confirmation from the mid/high bands. */
    private const val MID_ONSET_FLOOR = 0.10f
    private const val HIGH_ONSET_FLOOR = 0.06f
    private const val MID_STRONG_LEVEL = 0.88f
    private const val STRONG_LEVEL = 0.80f

    private const val BASS_ATTACK = 0.10f
    private const val BASS_RELEASE = 0.035f
    private const val BASS_GATE = 0.05f
    private const val BASS_CURVE = 1.35f
    /** Full scale, so analysed bass hits as hard as a 100% manual clip. */
    private const val BASS_LEVEL = 1.0f
    private const val BASS_FADE_IN_MS = 120
    private const val BASS_FADE_OUT_MS = 400

    private const val DUCK_MS = 140
    private const val DUCK_LEAD_MS = 20
    private const val DUCK_HOLD_MS = 40
    private const val DUCK_LEVEL = 0.15f

    /**
     * True at each detected kick attack frame.
     *
     * [mid] and [high] are optional band envelopes. A high-band click confirms
     * a kick even when its body sustains; without the high band the attack
     * must jump clearly and then decay. [confirmWithMid] keeps the older
     * optional drum check for callers that do not decode the high band.
     */
    fun kickOnsets(
        band: FloatArray,
        mid: FloatArray? = null,
        confirmWithMid: Boolean = false,
        high: FloatArray? = null,
    ): BooleanArray {
        val count = band.size
        val onsets = BooleanArray(count)
        if (count <= ONSET_RADIUS * 2) return onsets

        val bandNorm = normalize(band, count)
        val flux = fluxOf(bandNorm, count)
        val midFlux = if (mid != null && mid.size >= count) {
            fluxOf(normalize(mid, count), count)
        } else {
            null
        }
        val highFlux = if (high != null && high.size >= count) {
            fluxOf(normalize(high, count), count)
        } else {
            null
        }

        var last = -ONSET_GAP_FRAMES
        for (i in ONSET_RADIUS until count - ONSET_RADIUS) {
            val value = flux[i]
            val localFloor = max(ONSET_FLOOR, localFlux(flux, i) * PROMINENCE)
            if (value < localFloor) continue
            var isPeak = true
            for (j in i - ONSET_RADIUS..i + ONSET_RADIUS) {
                if (j != i && flux[j] > value) {
                    isPeak = false
                    break
                }
            }
            if (!isPeak) continue
            if (bandNorm[i] < MIN_BAND_LEVEL) continue

            val previousWindow = (i - ATTACK_LOOKBACK).coerceAtLeast(0) until i
            var before = 0f
            for (j in previousWindow) before = max(before, bandNorm[j])
            val sharp = before <= 0.01f || bandNorm[i] >= before * ATTACK_RATIO
            val decaying = hasDecayed(bandNorm, i)
            val clicked = hasAttack(highFlux, i, HIGH_ONSET_FLOOR)
            val midHit = hasAttack(midFlux, i, MID_ONSET_FLOOR)

            if (confirmWithMid && !midHit && bandNorm[i] < MID_STRONG_LEVEL) continue
            val confirmed = if (highFlux != null) {
                clicked || (sharp && decaying) || (confirmWithMid && sharp && midHit)
            } else {
                (sharp && (decaying || midHit)) || bandNorm[i] >= STRONG_LEVEL
            }
            if (!confirmed) continue

            if (i - last < ONSET_GAP_FRAMES) {
                // Two attacks inside one 120 ms window: keep the stronger one.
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

    /** Mean flux just outside the candidate peak, so dense mixes raise the bar. */
    private fun localFlux(flux: FloatArray, index: Int): Float {
        var sum = 0f
        var n = 0
        for (j in (index - LOCAL_RADIUS).coerceAtLeast(0)..(index + LOCAL_RADIUS).coerceAtMost(flux.lastIndex)) {
            if (j in (index - ONSET_RADIUS)..(index + ONSET_RADIUS)) continue
            sum += flux[j]
            n++
        }
        return if (n == 0) 0f else sum / n
    }

    private fun hasAttack(flux: FloatArray?, index: Int, floor: Float): Boolean {
        if (flux == null) return false
        val from = (index - 1).coerceAtLeast(0)
        val to = (index + 1).coerceAtMost(flux.lastIndex)
        for (j in from..to) {
            if (flux[j] >= floor) return true
        }
        return false
    }

    /** A kick body falls away within ~120 ms; a held bass note does not. */
    private fun hasDecayed(level: FloatArray, index: Int): Boolean {
        val from = (index + 3).coerceAtMost(level.lastIndex)
        val to = (index + 12).coerceAtMost(level.lastIndex)
        if (from > to) return true
        var later = Float.MAX_VALUE
        for (j in from..to) later = min(later, level[j])
        return later <= level[index] * 0.92f
    }

    /**
     * Sustained bass level, 0..[BASS_LEVEL]. RMS frames are normalised by the
     * song peak, shaped for contrast, then eased in and out so level changes
     * feel like fades instead of steps.
     */
    fun bassLane(low: FloatArray): ByteArray {
        val normalized = normalize(low, low.size)
        val out = ByteArray(normalized.size)
        var follower = 0f
        val fadeIn = (BASS_FADE_IN_MS / FRAME_MS).coerceAtLeast(1)
        val fadeOut = (BASS_FADE_OUT_MS / FRAME_MS).coerceAtLeast(1)
        val last = normalized.lastIndex
        for (i in normalized.indices) {
            val gated = ((normalized[i] - BASS_GATE) / (1f - BASS_GATE)).coerceIn(0f, 1f)
            val target = gated.pow(BASS_CURVE)
            follower += (target - follower) *
                if (target > follower) BASS_ATTACK else BASS_RELEASE
            val edge = min(
                smoothstep((i.toFloat() / fadeIn).coerceIn(0f, 1f)),
                smoothstep(((last - i).toFloat() / fadeOut).coerceIn(0f, 1f)),
            )
            out[i] = toByte(follower * BASS_LEVEL * edge)
        }
        return out
    }

    private fun smoothstep(t: Float): Float = t * t * (3f - 2f * t)

    private const val FRAME_MS = 10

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
