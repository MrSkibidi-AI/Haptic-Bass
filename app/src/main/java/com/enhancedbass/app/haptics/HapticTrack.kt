package com.enhancedbass.app.haptics

class HapticTrack(
    val frameMs: Int,
    val bass: ByteArray,
    val kick: ByteArray,
    val durationMs: Long,
    val waveform: ByteArray = ByteArray(0),
) {
    init {
        require(bass.size == kick.size) { "Bass and kick timelines must match" }
    }

    val frameCount: Int get() = bass.size

    fun bassAt(index: Int): Int = bass[index].toInt() and 0xFF

    fun kickAt(index: Int): Int = kick[index].toInt() and 0xFF

    /** The project's tempo override, or the tempo detected from the kick channel. */
    fun beatGrid(bpmOverride: Float?): BeatGrid =
        bpmOverride?.let { BeatGrid.fit(kick, frameMs, it) } ?: BeatGrid.detect(kick, frameMs)
}
