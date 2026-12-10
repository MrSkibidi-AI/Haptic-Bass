package com.enhancedbass.app.export

import com.enhancedbass.app.data.HapticClip
import com.enhancedbass.app.data.TrackProject
import com.enhancedbass.app.haptics.HapticTrack
import com.enhancedbass.app.haptics.TimelineComposer
import com.enhancedbass.app.haptics.WaveformBuilder
import com.enhancedbass.app.haptics.WaveformSegment
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class ExportFile(val name: String, val json: String)

/**
 * Writes the exact timeline playback would send, plus the inputs that produced
 * it, so the result is reproducible outside the app.
 */
object VibrationExporter {
    private const val FORMAT = "enhanced-bass.vibration"
    private const val VERSION = 1

    fun build(
        trackId: String,
        title: String,
        track: HapticTrack,
        project: TrackProject,
        tapsMs: LongArray,
        bassGain: Float,
        kickGain: Float,
        kicksOnly: Boolean,
        tapLeadMs: Int,
        timingOffsetMs: Int,
        amplitudeControl: Boolean,
        kickLengthMs: Int = 20,
        kickDecayPercent: Int = 0,
        nowMs: Long = System.currentTimeMillis(),
    ): ExportFile {
        val composed = TimelineComposer.compose(track, project, tapsMs, tapLeadMs)
        val segments = WaveformBuilder.buildSegments(
            track = track,
            fromMs = 0,
            bassGain = if (kicksOnly) 0f else bassGain,
            kickGain = kickGain,
            hasAmplitudeControl = amplitudeControl,
            bassOverride = composed.bassOverride,
            kickOverride = composed.kickOverride,
            kickLengthMs = kickLengthMs,
            kickDecayPercent = kickDecayPercent,
        ).orEmpty()

        val bpm = project.bpm ?: track.beatGrid(null).bpm
        val json = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("generatedAt", Instant.ofEpochMilli(nowMs).toString())
            .put(
                "track",
                JSONObject()
                    .put("id", trackId)
                    .put("title", title)
                    .put("durationMs", track.durationMs)
                    .put("frameMs", track.frameMs)
                    .put("frameCount", track.frameCount)
                    .put("bpm", bpm.toDouble())
                    .put("bpmOverride", project.bpm?.toDouble() ?: JSONObject.NULL)
                    .put("autoKick", project.autoKick)
                    .put("autoBass", project.autoBass)
                    .put("manualTapCount", tapsMs.size)
                    .put("clipCount", project.clips.size),
            )
            .put(
                "settings",
                JSONObject()
                    .put("bassGain", bassGain.toDouble())
                    .put("kickGain", kickGain.toDouble())
                    .put("kicksOnly", kicksOnly)
                    .put("tapLeadMs", tapLeadMs)
                    .put("timingOffsetMs", timingOffsetMs)
                    .put("amplitudeControl", amplitudeControl)
                    .put("kickLengthMs", kickLengthMs)
                    .put("kickDecayPercent", kickDecayPercent),
            )
            .put("manualTapsMs", JSONArray(tapsMs.toList()))
            .put("clips", clipsJson(project.clips))
            .put("segments", segmentsJson(segments))
        return ExportFile(fileName(title), json.toString(2))
    }

    private fun clipsJson(clips: List<HapticClip>): JSONArray {
        val array = JSONArray()
        for (clip in clips) {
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
        return array
    }

    private fun segmentsJson(segments: List<WaveformSegment>): JSONArray {
        val array = JSONArray()
        var atMs = 0L
        for (segment in segments) {
            array.put(
                JSONObject()
                    .put("atMs", atMs)
                    .put("durationMs", segment.durationMs)
                    .put("amplitude", segment.amplitude),
            )
            atMs += segment.durationMs
        }
        return array
    }

    private fun fileName(title: String): String {
        val base = title.trim().ifBlank { "track" }
        val safe = base.replace(Regex("""[\\/:*?"<>|]"""), "_").take(80)
        return "$safe.vibration.json"
    }
}
