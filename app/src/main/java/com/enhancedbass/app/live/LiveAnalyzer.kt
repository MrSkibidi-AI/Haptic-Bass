package com.enhancedbass.app.live

import kotlin.math.roundToInt

/**
 * Streaming version of the offline detector for audio captured from other apps.
 *
 * Differences from [com.enhancedbass.app.analysis.AutoDetect], which can look at
 * the whole song:
 * - levels are normalised against a rolling 5 s percentile plus a slowly
 *   decaying peak, so a track change does not need a fresh learning ramp
 *   ("pre-loaded" bass). The held peak carries the calibration across gaps;
 * - kick flux compares raw differences on the current scale, so a scale jump
 *   from a new louder peak cannot hide the attack that caused it;
 * - a kick is confirmed one frame later than offline (radius 1), because the
 *   next flux value is needed and cannot be read ahead.
 *
 * One push is one [frameMs] frame of band peaks. The returned frame is the
 * previous push's frame: the one-frame hold is what makes the onset check
 * possible.
 */
class LiveAnalyzer(
    private val frameMs: Int = 10,
    sensitivity: Float = 0.5f,
    private val kickDetection: Boolean = true,
) {
    private val onsetFloor = 0.32f - 0.20f * sensitivity.coerceIn(0f, 1f)
    private val minOnsetPeak = 0.010f - 0.006f * sensitivity.coerceIn(0f, 1f)
    private val lowOnsetFloor = 0.10f - 0.04f * sensitivity.coerceIn(0f, 1f)

    data class Frame(
        val index: Long,
        val bass: Float,
        val kick: Float,
        val onset: Boolean,
    )

    private val refSize = (REF_WINDOW_MS / frameMs).coerceAtLeast(50)
    private val lowRing = FloatArray(refSize)
    private val bandRing = FloatArray(refSize)
    private var ringAt = 0
    private var ringCount = 0
    private var lowScale = 0f
    private var bandScale = 0f
    private var lowHold = 0f
    private var bandHold = 0f
    private var refresh = 0

    private var frameIndex = 0L
    private var hasPending = false
    private var pendingBass = 0f
    private var pendingLowNorm = 0f
    private var follower = 0f

    private var previousBandRaw = 0f
    private var previousBandPeak = 0f
    private var previousLowRaw = 0f
    private var previousDiff = 0f
    private var previousDiff2 = 0f
    private var previousLowDiff = 0f
    private var lastOnset = -100L

    private val tail = FloatArray(TAIL_FRAMES)

    fun reset() {
        lowRing.fill(0f)
        bandRing.fill(0f)
        tail.fill(0f)
        ringAt = 0
        ringCount = 0
        lowScale = 0f
        bandScale = 0f
        lowHold = 0f
        bandHold = 0f
        refresh = 0
        frameIndex = 0L
        hasPending = false
        pendingBass = 0f
        pendingLowNorm = 0f
        follower = 0f
        previousBandRaw = 0f
        previousBandPeak = 0f
        previousLowRaw = 0f
        previousDiff = 0f
        previousDiff2 = 0f
        previousLowDiff = 0f
        lastOnset = -100L
    }

    fun push(
        lowPeak: Float,
        bandPeak: Float,
        kickLengthMs: Int = 20,
        kickDecayPercent: Int = 60,
    ): Frame? {
        val low = lowPeak.coerceAtLeast(0f)
        val band = bandPeak.coerceAtLeast(0f)
        lowRing[ringAt] = low
        bandRing[ringAt] = band
        ringAt = (ringAt + 1) % refSize
        ringCount = (ringCount + 1).coerceAtMost(refSize)

        lowHold = maxOf(low, lowHold * HOLD_DECAY)
        bandHold = maxOf(band, bandHold * HOLD_DECAY)
        // Silence leaves the scale at zero; open the window as soon as the
        // first real note arrives instead of waiting up to 250 ms.
        if ((lowScale == 0f && low > MIN_REF_LOW) ||
            (bandScale == 0f && band > MIN_REF_BAND)
        ) {
            refresh = 0
        }
        if (refresh <= 0) {
            val lowRef = maxOf(lowHold, percentile(lowRing, ringCount))
            val bandRef = maxOf(bandHold, percentile(bandRing, ringCount))
            lowScale = if (lowRef > MIN_REF_LOW) 1f / lowRef else 0f
            bandScale = if (bandRef > MIN_REF_BAND) 1f / bandRef else 0f
            refresh = REFRESH_FRAMES
        }
        refresh--

        // Flux uses raw differences on the current scale, so the scale changing
        // with this frame still compares the previous frames fairly.
        // The first frame has no earlier sample to rise from. Starting its
        // difference at zero prevents a fake attack at capture start.
        val diff = if (hasPending) {
            (band - previousBandRaw).coerceAtLeast(0f)
        } else {
            0f
        }
        val lowDiff = if (hasPending) {
            (low - previousLowRaw).coerceAtLeast(0f)
        } else {
            0f
        }
        val fluxNow = diff * bandScale
        val fluxPrevious = previousDiff * bandScale
        val fluxPrevious2 = previousDiff2 * bandScale
        val lowFluxPrevious = previousLowDiff * lowScale

        val lowConfirmed = lowFluxPrevious >= lowOnsetFloor &&
            pendingLowNorm >= MIN_LOW_ONSET
        // A clean kick can stand out in the kick band while the bass is already
        // loud, so a very strong band attack is enough on its own.
        val strongBand = fluxPrevious >= onsetFloor * 2.5f

        val onsetFrame = frameIndex - 1
        var onset = false
        if (kickDetection &&
            hasPending &&
            onsetFrame >= 0 &&
            fluxPrevious >= onsetFloor &&
            fluxPrevious >= fluxPrevious2 &&
            fluxPrevious >= fluxNow &&
            previousBandPeak > minOnsetPeak &&
            (lowConfirmed || strongBand) &&
            onsetFrame - lastOnset >= ONSET_GAP
        ) {
            val strength = (0.55f + 0.45f * pendingLowNorm).coerceAtMost(1f)
            paintTail(onsetFrame, strength, kickLengthMs, kickDecayPercent)
            lastOnset = onsetFrame
            onset = true
        }

        val out = if (hasPending) {
            val slot = (onsetFrame % TAIL_FRAMES).toInt()
            val kick = tail[slot]
            tail[slot] = 0f
            Frame(index = onsetFrame, bass = pendingBass, kick = kick, onset = onset)
        } else {
            null
        }

        follower += (low * lowScale - follower) *
            if (low * lowScale > follower) BASS_ATTACK else BASS_RELEASE
        val normalized = (low * lowScale).coerceIn(0f, 1f)
        val gated = ((follower - BASS_GATE) / (1f - BASS_GATE)).coerceIn(0f, 1f)
        pendingBass = gated * BASS_LEVEL
        pendingLowNorm = normalized

        previousDiff2 = previousDiff
        previousDiff = diff
        previousLowDiff = lowDiff
        previousBandRaw = band
        previousBandPeak = band
        previousLowRaw = low
        frameIndex++
        hasPending = true
        return out
    }

    private fun paintTail(from: Long, strength: Float, lengthMs: Int, decayPercent: Int) {
        val frames = (lengthMs.toFloat() / frameMs)
            .roundToInt()
            .coerceIn(2, TAIL_FRAMES)
        val decay = decayPercent.coerceIn(0, 100) / 100f
        for (j in 0 until frames) {
            val factor = if (j < 2) {
                1f
            } else {
                1f - decay * ((j - 1).toFloat() / (frames - 2).toFloat())
            }
            val slot = ((from + j) % TAIL_FRAMES).toInt()
            tail[slot] = maxOf(tail[slot], strength * factor)
        }
    }

    private fun percentile(values: FloatArray, count: Int): Float {
        if (count <= 0) return 0f
        val sorted = values.copyOf(count)
        sorted.sort()
        return sorted[((count - 1) * 0.99f).roundToInt().coerceIn(0, count - 1)]
    }

    private companion object {
        const val REF_WINDOW_MS = 5_000
        const val REFRESH_FRAMES = 25
        const val HOLD_DECAY = 0.999f
        const val MIN_REF_LOW = 0.010f
        const val MIN_REF_BAND = 0.004f
        const val MIN_LOW_ONSET = 0.10f
        const val ONSET_GAP = 12L
        const val TAIL_FRAMES = 8

        const val BASS_ATTACK = 0.20f
        const val BASS_RELEASE = 0.05f
        const val BASS_GATE = 0.06f
        const val BASS_LEVEL = 0.50f
    }
}
