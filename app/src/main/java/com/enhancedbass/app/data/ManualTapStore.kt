package com.enhancedbass.app.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * User-recorded kick times, stored separately from the analyzed cache so
 * re-analysis never destroys manual edits.
 */
class ManualTapStore(context: Context) {
    private val file = File(context.filesDir, "manual_taps.json")

    private val _taps = MutableStateFlow<Map<String, LongArray>>(load())
    val taps: StateFlow<Map<String, LongArray>> = _taps.asStateFlow()

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    /** Bumped on every edit; playback uses it to rebuild the waveform. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    fun tapsFor(id: String): LongArray = _taps.value[id] ?: LongArray(0)

    fun add(id: String, atMs: Long) {
        val current = tapsFor(id)
        val updated = (current + atMs.coerceAtLeast(0)).sortedArray()
        _taps.value = _taps.value + (id to updated)
        persist()
        _version.value++
    }

    fun undo(id: String) {
        val current = tapsFor(id)
        if (current.isEmpty()) return
        _taps.value = _taps.value + (id to current.copyOf(current.size - 1))
        persist()
        _version.value++
    }

    fun clear(id: String) {
        if (!_taps.value.containsKey(id)) return
        _taps.value = _taps.value - id
        persist()
        _version.value++
    }

    /** Drops the previous loop take inside [startMs, endMs) before the next pass. */
    fun removeRange(id: String, startMs: Long, endMs: Long) {
        val current = tapsFor(id)
        if (current.isEmpty()) return
        val kept = tapsOutsideRange(current, startMs, endMs)
        if (kept.size == current.size) return
        _taps.value = if (kept.isEmpty()) {
            _taps.value - id
        } else {
            _taps.value + (id to kept)
        }
        persist()
        _version.value++
    }

    /** Restores an imported tap map in one step. */
    fun replace(id: String, times: LongArray) {
        val sorted = times.asSequence()
            .filter { it >= 0 }
            .sorted()
            .toList()
            .toLongArray()
        _taps.value = if (sorted.isEmpty()) _taps.value - id else _taps.value + (id to sorted)
        persist()
        _version.value++
    }

    fun setRecording(value: Boolean) {
        if (_recording.value == value) return
        _recording.value = value
        _version.value++
    }

    private fun persist() {
        try {
            val json = JSONObject()
            for ((id, times) in _taps.value) {
                json.put(id, JSONArray(times.toList()))
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.toString())
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not save manual taps", t)
        }
    }

    private fun load(): Map<String, LongArray> {
        if (!file.isFile) return emptyMap()
        return try {
            val json = JSONObject(file.readText())
            buildMap {
                json.keys().forEach { id ->
                    val array = json.optJSONArray(id) ?: return@forEach
                    val times = LongArray(array.length()) { array.getLong(it) }
                    if (times.isNotEmpty()) put(id, times.sortedArray())
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not read manual taps", t)
            emptyMap()
        }
    }

    private companion object {
        const val TAG = "EnhancedBass"
    }
}

/** Half-open range: a tap exactly on the loop end belongs to the next pass. */
internal fun tapsOutsideRange(taps: LongArray, startMs: Long, endMs: Long): LongArray =
    taps.filterNot { it >= startMs && it < endMs }.toLongArray()
