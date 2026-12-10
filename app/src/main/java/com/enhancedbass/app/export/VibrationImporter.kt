package com.enhancedbass.app.export

import com.enhancedbass.app.data.TrackProject
import com.enhancedbass.app.data.parseClipArray
import com.enhancedbass.app.haptics.BeatGrid
import org.json.JSONObject

data class ImportedTimeline(
    val project: TrackProject,
    val tapsMs: LongArray,
)

/**
 * Restores the editable inputs of an exported file: manual taps, clips and
 * tempo. The exported settings and final segments are intentionally ignored so
 * the importing device keeps its own gains and motor limits.
 */
object VibrationImporter {
    private const val FORMAT = "enhanced-bass.vibration"
    private const val VERSION = 1

    fun parse(text: String): ImportedTimeline? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        if (root.optString("format") != FORMAT) return null
        if (root.optInt("version", 0) != VERSION) return null

        val track = root.optJSONObject("track")
        val bpm = track?.takeIf { it.has("bpmOverride") && !it.isNull("bpmOverride") }
            ?.optDouble("bpmOverride")
            ?.takeIf { !it.isNaN() }
            ?.toFloat()
            ?.let { BeatGrid.clampBpm(it) }
        val taps = root.optJSONArray("manualTapsMs")?.let { array ->
            LongArray(array.length()) { array.optLong(it, 0L) }
                .filter { it >= 0 }
                .sorted()
                .toLongArray()
        } ?: LongArray(0)
        return ImportedTimeline(
            project = TrackProject(
                bpm = bpm,
                clips = parseClipArray(root.optJSONArray("clips")),
                autoKick = track?.optBoolean("autoKick", true) ?: true,
                autoBass = track?.optBoolean("autoBass", true) ?: true,
            ),
            tapsMs = taps,
        )
    }
}
