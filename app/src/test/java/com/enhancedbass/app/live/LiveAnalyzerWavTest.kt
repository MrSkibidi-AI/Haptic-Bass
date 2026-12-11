package com.enhancedbass.app.live

import com.enhancedbass.app.analysis.Biquad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * End-to-end check of the streaming detector against the bundled 120 BPM demo.
 * Uses the same filters and frame size as LiveHapticsService, so a regression in
 * either detector or filter wiring shows up without a phone.
 */
class LiveAnalyzerWavTest {

    @Test
    fun findsTheFourOnTheFloorKicksInTheDemo() {
        val file = listOf(
            File("src/main/res/raw/demo_bass.wav"),
            File("app/src/main/res/raw/demo_bass.wav"),
        ).firstOrNull { it.isFile }
        assumeTrue("demo WAV not available from the test working directory", file != null)

        val bytes = file!!.readBytes()
        val dataAt = findDataChunk(bytes)
        val sampleRate = readInt(bytes, 24)
        val channels = readShort(bytes, 22)
        val bits = readShort(bytes, 34)
        assertEquals(16, bits)
        assertTrue(channels >= 1)

        val frameSamples = sampleRate * FRAME_MS / 1_000
        val lowA = Biquad.lowPass(sampleRate, 120.0)
        val lowB = Biquad.lowPass(sampleRate, 120.0)
        val bandHigh = Biquad.highPass(sampleRate, 90.0)
        val bandLow = Biquad.lowPass(sampleRate, 250.0)
        val analyzer = LiveAnalyzer(FRAME_MS)

        val onsets = ArrayList<Long>()
        val dataSize = dataAt.second - dataAt.first
        var x = 0
        var sample = 0
        var lowPeak = 0.0
        var bandPeak = 0.0
        while (x + 1 < dataSize) {
            val offset = dataAt.first + x
            val value = readShort(bytes, offset) / 32_768.0
            x += 2
            var mono = value
            if (channels == 2 && x + 1 < dataSize) {
                mono = (mono + readShort(bytes, dataAt.first + x) / 32_768.0) / 2.0
                x += 2
            }
            sample++
            val low = lowB.process(lowA.process(mono))
            if (abs(low) > lowPeak) lowPeak = abs(low)
            val band = bandLow.process(bandHigh.process(mono))
            if (abs(band) > bandPeak) bandPeak = abs(band)
            if (sample < frameSamples) continue
            sample = 0
            val frame = analyzer.push(lowPeak.toFloat(), bandPeak.toFloat())
            lowPeak = 0.0
            bandPeak = 0.0
            if (frame?.onset == true) onsets.add(frame.index * FRAME_MS)
        }

        println("onsets(ms)=$onsets")
        assertTrue("expected at least 28 kicks, got ${onsets.size}", onsets.size >= 28)
        val gaps = onsets.zipWithNext { a, b -> b - a }
        val median = gaps.sorted()[gaps.size / 2]
        assertTrue("median gap should be 500 ms, got $median", abs(median - 500) <= 35)
        assertTrue("every gap should stay near the beat", gaps.all { abs(it - 500) < 120 })
    }

    private fun findDataChunk(bytes: ByteArray): Pair<Int, Int> {
        var at = 12
        while (at + 8 <= bytes.size) {
            val id = String(bytes, at, 4, Charsets.US_ASCII)
            val size = readInt(bytes, at + 4)
            if (id == "data") return (at + 8) to (at + 8 + size)
            at += 8 + size + (size % 2)
        }
        error("No data chunk")
    }

    private fun readInt(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 0xFF) or
            ((bytes[at + 1].toInt() and 0xFF) shl 8) or
            ((bytes[at + 2].toInt() and 0xFF) shl 16) or
            ((bytes[at + 3].toInt() and 0xFF) shl 24)

    private fun readShort(bytes: ByteArray, at: Int): Int {
        val value = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
        return if (value >= 0x8000) value - 0x10000 else value
    }

    private companion object {
        const val FRAME_MS = 10
    }
}
