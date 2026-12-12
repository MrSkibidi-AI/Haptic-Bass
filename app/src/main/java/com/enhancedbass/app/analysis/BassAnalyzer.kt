package com.enhancedbass.app.analysis

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.enhancedbass.app.haptics.HapticTrack
import com.enhancedbass.app.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

class BassAnalyzer(
    private val context: Context,
    private val settings: SettingsRepository,
) {

    suspend fun analyze(
        uri: Uri,
        onProgress: (Float) -> Unit = {},
    ): HapticTrack = withContext(Dispatchers.Default) {
        val bassCutoffHz = settings.bassCutoffHz.value.toDouble()
        val kickLowHz = settings.kickLowHz.value.toDouble()
        val drumAware = settings.drumAware.value
        val extractor = MediaExtractor()
        try {
            if (uri.scheme == "file") {
                val path = uri.path ?: error("Missing file path")
                extractor.setDataSource(path)
                decode(extractor, onProgress, bassCutoffHz, kickLowHz, drumAware)
            } else {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    extractor.setDataSource(pfd.fileDescriptor)
                    decode(extractor, onProgress, bassCutoffHz, kickLowHz, drumAware)
                } ?: error("Could not open audio file")
            }
        } finally {
            extractor.release()
        }
    }

    private suspend fun decode(
        extractor: MediaExtractor,
        onProgress: (Float) -> Unit,
        bassCutoffHz: Double,
        kickLowHz: Double,
        drumAware: Boolean,
    ): HapticTrack {
        val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
            extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
                ?.startsWith("audio/") == true
        } ?: error("No audio track found")

        extractor.selectTrack(trackIndex)
        val format = extractor.getTrackFormat(trackIndex)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: error("Unknown audio format")
        val durationUs = format.getLongOrZero(MediaFormat.KEY_DURATION)

        val codec = MediaCodec.createDecoderByType(mime)
        try {
            codec.configure(format, null, null, 0)
            codec.start()

            val processor = FrameProcessor()
            processor.configure(
                sampleRate = format.getIntOr(MediaFormat.KEY_SAMPLE_RATE, 44_100),
                channels = format.getIntOr(MediaFormat.KEY_CHANNEL_COUNT, 2),
                encoding = format.getIntOr(
                    MediaFormat.KEY_PCM_ENCODING,
                    AudioFormat.ENCODING_PCM_16BIT,
                ),
                bassCutoffHz = bassCutoffHz,
                kickLowHz = kickLowHz,
            )

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastProgress = -1f
            var idleLoops = 0

            while (!outputDone) {
                currentCoroutineContext().ensureActive()
                var progressed = false

                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val input = codec.getInputBuffer(inputIndex)
                        if (input != null) {
                            input.clear()
                            val size = extractor.readSampleData(input, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    0,
                                    0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    size,
                                    extractor.sampleTime.coerceAtLeast(0),
                                    0,
                                )
                                extractor.advance()
                            }
                            progressed = true
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        progressed = true
                        val out = codec.outputFormat
                        processor.configure(
                            sampleRate = out.getIntOr(
                                MediaFormat.KEY_SAMPLE_RATE,
                                processor.sampleRate,
                            ),
                            channels = out.getIntOr(
                                MediaFormat.KEY_CHANNEL_COUNT,
                                processor.channels,
                            ),
                            encoding = out.getIntOr(
                                MediaFormat.KEY_PCM_ENCODING,
                                processor.encoding,
                            ),
                            bassCutoffHz = bassCutoffHz,
                            kickLowHz = kickLowHz,
                        )
                    }

                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit

                    else -> if (outputIndex >= 0) {
                        progressed = true
                        val output = codec.getOutputBuffer(outputIndex)
                        if (output != null && info.size > 0) {
                            processor.process(output, info)
                            if (durationUs > 0) {
                                val totalSamples =
                                    durationUs.toDouble() * processor.sampleRate / 1_000_000.0
                                val progress =
                                    (processor.samplesProcessed / totalSamples)
                                        .toFloat()
                                        .coerceIn(0f, 1f)
                                if (progress - lastProgress >= 0.01f) {
                                    lastProgress = progress
                                    onProgress(progress)
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                }

                idleLoops = if (progressed) 0 else idleLoops + 1
                if (idleLoops > 500) error("Audio decoder stalled")
            }

            onProgress(1f)
            val decoded = processor.finish()
            return buildTrack(
                decoded.low,
                decoded.band,
                decoded.mid,
                decoded.high,
                processor.frameMs,
                drumAware,
            )
        } finally {
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            codec.release()
        }
    }

    /**
     * Turn the decoded band peaks into the haptic lanes: a gated bass sustain,
     * and short full-strength taps on kick attacks.
     */
    private fun buildTrack(
        frames: FloatArray,
        bandFrames: FloatArray,
        midFrames: FloatArray,
        highFrames: FloatArray,
        frameMs: Int,
        drumAware: Boolean,
    ): HapticTrack {
        if (frames.isEmpty()) error("No audio decoded")

        val onsets = AutoDetect.kickOnsets(
            bandFrames,
            mid = midFrames,
            confirmWithMid = drumAware,
            high = highFrames,
        )
        val bassBytes = AutoDetect.duckBassForKicks(
            AutoDetect.bassLane(frames),
            onsets,
            frameMs,
        )
        val kickBytes = ByteArray(frames.size)
        var tap = 0f
        var tapHold = 0

        for (i in frames.indices) {
            if (onsets[i]) {
                // Full scale, like a manual clip: a quieter analysed kick used
                // to sit under the bass and stop punching.
                tap = 1f
                tapHold = TAP_HOLD_FRAMES
            } else if (tapHold > 0) {
                tapHold--
            } else {
                tap = 0f
            }
            kickBytes[i] = toByte(tap)
        }

        return HapticTrack(
            frameMs = frameMs,
            bass = bassBytes,
            kick = kickBytes,
            durationMs = frames.size.toLong() * frameMs,
            waveform = buildWaveform(frames),
        )
    }

    /** Bass-band (≤ BASS_MAX_HZ) peak per column, for the editor's timeline overview. */
    private fun buildWaveform(lowFrames: FloatArray): ByteArray {
        if (lowFrames.isEmpty()) return ByteArray(0)
        val bins = WAVEFORM_BINS.coerceAtMost(lowFrames.size)
        val sorted = lowFrames.copyOf()
        sorted.sort()
        val peak = sorted[((sorted.size - 1) * 0.99f).roundToInt().coerceIn(0, sorted.lastIndex)]
        val scale = if (peak > 1e-5f) 1f / peak else 0f
        val out = ByteArray(bins)
        for (bin in 0 until bins) {
            val start = bin * lowFrames.size / bins
            val end = (((bin + 1) * lowFrames.size) / bins).coerceAtMost(lowFrames.size)
            var localPeak = 0f
            for (i in start until end) {
                if (lowFrames[i] > localPeak) localPeak = lowFrames[i]
            }
            out[bin] = (localPeak * scale * 255f).roundToInt().coerceIn(0, 255).toByte()
        }
        return out
    }

    private fun toByte(value: Float): Byte =
        if (value < 0.045f) {
            0
        } else {
            (value * 255f).roundToInt().coerceIn(1, 255).toByte()
        }

    private companion object {
        /** Two 10 ms frames: a full-strength tap, no decaying tail. */
        const val TAP_HOLD_FRAMES = 1
        const val WAVEFORM_BINS = 1500
    }

    private data class DecodedFrames(
        val low: FloatArray,
        val band: FloatArray,
        val mid: FloatArray,
        val high: FloatArray,
    )

    private class FrameProcessor {
        var sampleRate = 44_100
            private set
        var channels = 2
            private set
        var encoding = AudioFormat.ENCODING_PCM_16BIT
            private set

        val frameMs = 10
        var samplesProcessed = 0L
            private set

        private var bassCutoffHz = 120.0
        private var kickLowHz = 90.0
        private var biquad1 = Biquad.lowPass(sampleRate, bassCutoffHz)
        private var biquad2 = Biquad.lowPass(sampleRate, bassCutoffHz)
        private var bandHighPass = Biquad.highPass(sampleRate, kickLowHz)
        private var bandLowPass = Biquad.lowPass(sampleRate, kickLowHz * 2.8)
        private var midHighPass = Biquad.highPass(sampleRate, kickLowHz * 2.8)
        private var midLowPass = Biquad.lowPass(sampleRate, kickLowHz * 2.8 * 3.0)
        private var highHighPass = Biquad.highPass(sampleRate, 1_500.0)
        private var highLowPass = Biquad.lowPass(sampleRate, 6_000.0)
        private var samplesPerFrame = sampleRate * frameMs / 1000
        private val frames = ArrayList<Float>(4096)
        private val bandFrames = ArrayList<Float>(4096)
        private val midFrames = ArrayList<Float>(4096)
        private val highFrames = ArrayList<Float>(4096)

        private var frameSquares = 0.0
        private var bandPeak = 0.0
        private var midPeak = 0.0
        private var highPeak = 0.0
        private var frameSamples = 0
        private var channelSum = 0.0
        private var channelIndex = 0

        fun configure(
            sampleRate: Int,
            channels: Int,
            encoding: Int,
            bassCutoffHz: Double,
            kickLowHz: Double,
        ) {
            val sr = sampleRate.coerceAtLeast(8_000)
            val ch = channels.coerceAtLeast(1)
            val bass = bassCutoffHz.coerceIn(60.0, 160.0)
            val kick = kickLowHz.coerceIn(60.0, 150.0)
            if (sr == this.sampleRate &&
                ch == this.channels &&
                encoding == this.encoding &&
                bass == this.bassCutoffHz &&
                kick == this.kickLowHz &&
                frames.isEmpty()
            ) {
                return
            }
            this.sampleRate = sr
            this.channels = ch
            this.encoding = encoding
            this.bassCutoffHz = bass
            this.kickLowHz = kick
            val kickHigh = (kick * 2.8).coerceAtMost(sr * 0.45)
            val midLow = (kick * 2.8).coerceAtMost(sr * 0.40)
            val midHigh = (kickHigh * 3.0).coerceAtMost(sr * 0.45)
            val highLow = 1_500.0.coerceAtMost(sr * 0.30)
            val highHigh = 6_000.0.coerceAtMost(sr * 0.45)
            biquad1 = Biquad.lowPass(sr, bass)
            biquad2 = Biquad.lowPass(sr, bass)
            bandHighPass = Biquad.highPass(sr, kick)
            bandLowPass = Biquad.lowPass(sr, kickHigh)
            midHighPass = Biquad.highPass(sr, midLow)
            midLowPass = Biquad.lowPass(sr, midHigh)
            highHighPass = Biquad.highPass(sr, highLow)
            highLowPass = Biquad.lowPass(sr, highHigh)
            samplesPerFrame = (sr * frameMs / 1000).coerceAtLeast(1)
            frameSquares = 0.0
            bandPeak = 0.0
            midPeak = 0.0
            highPeak = 0.0
            frameSamples = 0
            channelSum = 0.0
            channelIndex = 0
        }

        fun process(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
            buffer.order(ByteOrder.LITTLE_ENDIAN)
            buffer.position(info.offset)
            buffer.limit((info.offset + info.size).coerceAtMost(buffer.capacity()))

            when (encoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> {
                    val floats = buffer.asFloatBuffer()
                    while (floats.hasRemaining()) processInterleaved(floats.get().toDouble())
                }

                AudioFormat.ENCODING_PCM_8BIT -> {
                    while (buffer.hasRemaining()) {
                        val value = ((buffer.get().toInt() and 0xFF) - 128) / 128.0
                        processInterleaved(value)
                    }
                }

                else -> {
                    val shorts = buffer.asShortBuffer()
                    while (shorts.hasRemaining()) {
                        processInterleaved(shorts.get() / 32768.0)
                    }
                }
            }
        }

        private fun processInterleaved(value: Double) {
            channelSum += value
            channelIndex++
            if (channelIndex >= channels) {
                val mono = channelSum / channels
                channelSum = 0.0
                channelIndex = 0
                processMono(mono)
            }
        }

        private fun processMono(value: Double) {
            val filtered = biquad2.process(biquad1.process(value))
            frameSquares += filtered * filtered

            val band = bandLowPass.process(bandHighPass.process(value))
            val bandAbs = abs(band)
            if (bandAbs > bandPeak) bandPeak = bandAbs

            val mid = midLowPass.process(midHighPass.process(value))
            val midAbs = abs(mid)
            if (midAbs > midPeak) midPeak = midAbs

            val high = highLowPass.process(highHighPass.process(value))
            val highAbs = abs(high)
            if (highAbs > highPeak) highPeak = highAbs

            frameSamples++
            samplesProcessed++
            if (frameSamples >= samplesPerFrame) flushFrame()
        }

        private fun flushFrame() {
            frames.add(sqrt(frameSquares / frameSamples.coerceAtLeast(1)).toFloat())
            bandFrames.add(bandPeak.toFloat())
            midFrames.add(midPeak.toFloat())
            highFrames.add(highPeak.toFloat())
            frameSquares = 0.0
            bandPeak = 0.0
            midPeak = 0.0
            highPeak = 0.0
            frameSamples = 0
        }

        fun finish(): DecodedFrames {
            if (frameSamples > 0) flushFrame()
            return DecodedFrames(
                low = frames.toFloatArray(),
                band = bandFrames.toFloatArray(),
                mid = midFrames.toFloatArray(),
                high = highFrames.toFloatArray(),
            )
        }
    }
}

private fun MediaFormat.getIntOr(key: String, default: Int): Int =
    if (containsKey(key)) getInteger(key) else default

private fun MediaFormat.getLongOrZero(key: String): Long =
    if (containsKey(key)) getLong(key) else 0L
