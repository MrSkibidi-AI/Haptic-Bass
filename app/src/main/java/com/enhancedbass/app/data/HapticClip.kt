package com.enhancedbass.app.data

import org.json.JSONArray
import java.util.UUID

enum class HapticLane { KICK, BASS }

/**
 * One editable haptic layer on the timeline. Kick clips hit once at [startMs]
 * or repeat on the track grid when [division] is set; bass clips sustain at
 * [intensity] with optional fades.
 */
data class HapticClip(
    val id: String,
    val lane: HapticLane,
    val startMs: Long,
    val durationMs: Long,
    val intensity: Float = 1f,
    /** 0 = single hit, 4 / 8 / 16 = quarter / eighth / sixteenth notes. */
    val division: Int = 0,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
)

/** Per-track editor state. [bpm] null means "use the detected tempo". */
data class TrackProject(
    val bpm: Float? = null,
    val clips: List<HapticClip> = emptyList(),
    val autoKick: Boolean = true,
    val autoBass: Boolean = true,
) {
    fun isEmpty(): Boolean = bpm == null && clips.isEmpty() && autoKick && autoBass
}

private val CLIP_DIVISIONS = setOf(0, 4, 8, 16)

/** Shared by the project store and the JSON importer. */
internal fun parseClipArray(array: JSONArray?): List<HapticClip> {
    if (array == null) return emptyList()
    return buildList {
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val lane = runCatching {
                HapticLane.valueOf(item.getString("lane"))
            }.getOrNull() ?: continue
            val duration = item.optLong("durationMs", 0L)
            if (duration <= 0) continue
            add(
                HapticClip(
                    id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                    lane = lane,
                    startMs = item.optLong("startMs", 0L).coerceAtLeast(0),
                    durationMs = duration.coerceAtLeast(1),
                    intensity = item.optDouble("intensity", 1.0).toFloat().coerceIn(0f, 1f),
                    division = item.optInt("division", 0).takeIf { it in CLIP_DIVISIONS } ?: 0,
                    fadeInMs = item.optLong("fadeInMs", 0L).coerceAtLeast(0),
                    fadeOutMs = item.optLong("fadeOutMs", 0L).coerceAtLeast(0),
                ),
            )
        }
    }
}
