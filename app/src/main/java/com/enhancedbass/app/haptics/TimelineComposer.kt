package com.enhancedbass.app.haptics

import com.enhancedbass.app.data.TrackProject

/**
 * Layers the analysed cache with the project's clips and manual taps. Playback
 * and JSON export both go through here so they can never disagree.
 */
object TimelineComposer {
    fun compose(
        track: HapticTrack,
        project: TrackProject,
        tapsMs: LongArray,
        tapLeadMs: Int,
    ): ComposedTimeline {
        val grid = track.beatGrid(project.bpm)
        val shiftedTaps = if (tapLeadMs == 0 || tapsMs.isEmpty()) {
            tapsMs
        } else {
            LongArray(tapsMs.size) { (tapsMs[it] - tapLeadMs).coerceAtLeast(0) }
        }
        val manualKick = TimelineSynth.kickEnvelope(
            project.clips,
            grid,
            track.frameMs,
            track.frameCount,
        ) ?: TimelineSynth.tapEnvelope(shiftedTaps, track.frameMs, track.frameCount)
        return ComposedTimeline(
            bassOverride = blend(
                track.bass,
                TimelineSynth.bassEnvelope(project.clips, track.frameMs, track.frameCount),
                project.autoBass,
                track.frameCount,
            ),
            kickOverride = blend(track.kick, manualKick, project.autoKick, track.frameCount),
        )
    }

    /**
     * Mixes an analysed lane with manual overrides. Null means "use the cached
     * lane as-is"; a zero array silences it. [autoOn] keeps the analysed hits
     * under the manual clips instead of letting a clip hide the whole lane.
     */
    private fun blend(auto: ByteArray, manual: IntArray?, autoOn: Boolean, count: Int): IntArray? {
        if (autoOn && manual == null) return null
        val out = IntArray(count) { i ->
            if (autoOn && i < auto.size) auto[i].toInt() and 0xFF else 0
        }
        if (manual != null) {
            for (i in 0 until minOf(count, manual.size)) {
                if (manual[i] > out[i]) out[i] = manual[i]
            }
        }
        return out
    }
}

class ComposedTimeline(
    val bassOverride: IntArray?,
    val kickOverride: IntArray?,
)
