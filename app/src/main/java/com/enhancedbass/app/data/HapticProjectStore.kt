package com.enhancedbass.app.data

import android.content.Context
import android.util.Log
import com.enhancedbass.app.haptics.BeatGrid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/**
 * Timeline projects keyed by track id, stored apart from the analyzed cache so
 * editing survives re-analysis. An empty project means "use the automatic map".
 */
class HapticProjectStore(context: Context) {
    private val file = File(context.filesDir, "projects.json")

    private val _projects = MutableStateFlow<Map<String, TrackProject>>(load())
    val projects: StateFlow<Map<String, TrackProject>> = _projects.asStateFlow()

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun projectFor(trackId: String): TrackProject = _projects.value[trackId] ?: TrackProject()

    fun add(trackId: String, clip: HapticClip) =
        edit(trackId) { it.copy(clips = it.clips + clip) }

    fun update(trackId: String, clip: HapticClip) = edit(trackId) { project ->
        project.copy(clips = project.clips.map { if (it.id == clip.id) clip else it })
    }

    fun remove(trackId: String, clipId: String) =
        edit(trackId) { project -> project.copy(clips = project.clips.filterNot { it.id == clipId }) }

    fun setBpm(trackId: String, bpm: Float?) = edit(trackId) { it.copy(bpm = bpm) }

    fun setAutoKick(trackId: String, enabled: Boolean) =
        edit(trackId) { it.copy(autoKick = enabled) }

    fun setAutoBass(trackId: String, enabled: Boolean) =
        edit(trackId) { it.copy(autoBass = enabled) }

    fun clear(trackId: String) = edit(trackId) { TrackProject() }

    /** Restores an imported timeline in one step. */
    fun replace(trackId: String, project: TrackProject) = edit(trackId) { project }

    /**
     * Turns the analysed kick lane into normal editable clips and silences the
     * auto lane so deleting a clip actually removes that hit. Clips that
     * already sit within 60 ms of a detected hit are kept as-is.
     */
    fun materializeAutoKicks(trackId: String, kicks: List<HapticClip>) = edit(trackId) { project ->
        val existing = project.clips
            .filter { it.lane == HapticLane.KICK }
            .map { it.startMs }
        val fresh = kicks.filter { kick ->
            existing.none { abs(it - kick.startMs) < 60 }
        }
        project.copy(clips = project.clips + fresh, autoKick = false)
    }

    private fun edit(trackId: String, transform: (TrackProject) -> TrackProject) {
        val current = projectFor(trackId)
        val next = transform(current)
        if (next == current) return
        val all = _projects.value
        _projects.value = if (next.isEmpty()) all - trackId else all + (trackId to next)
        persist()
        _version.value++
    }

    private fun persist() {
        try {
            val json = JSONObject()
            for ((trackId, project) in _projects.value) {
                val array = JSONArray()
                for (clip in project.clips) {
                    array.put(
                        JSONObject()
                            .put("id", clip.id)
                            .put("lane", clip.lane.name)
                            .put("startMs", clip.startMs)
                            .put("durationMs", clip.durationMs)
                            .put("intensity", clip.intensity.toDouble())
                            .put("division", clip.division)
                            .put("fadeInMs", clip.fadeInMs)
                            .put("fadeOutMs", clip.fadeOutMs),
                    )
                }
                val entry = JSONObject()
                    .put("clips", array)
                    .put("autoKick", project.autoKick)
                    .put("autoBass", project.autoBass)
                project.bpm?.let { entry.put("bpm", it.toDouble()) }
                json.put(trackId, entry)
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.toString())
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not save timeline projects", t)
        }
    }

    private fun load(): Map<String, TrackProject> {
        if (!file.isFile) return emptyMap()
        return try {
            val json = JSONObject(file.readText())
            buildMap {
                json.keys().forEach { trackId ->
                    val entry = json.optJSONObject(trackId)
                    val clips = parseClipArray(entry?.optJSONArray("clips") ?: json.optJSONArray(trackId))
                    val bpm = entry?.takeIf { it.has("bpm") }?.optDouble("bpm")?.toFloat()
                        ?.let { BeatGrid.clampBpm(it) }
                    val project = TrackProject(
                        bpm = bpm,
                        clips = clips,
                        autoKick = entry?.optBoolean("autoKick", true) ?: true,
                        autoBass = entry?.optBoolean("autoBass", true) ?: true,
                    )
                    if (!project.isEmpty()) put(trackId, project)
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not read timeline projects", t)
            emptyMap()
        }
    }

    private companion object {
        const val TAG = "EnhancedBass"
    }
}
