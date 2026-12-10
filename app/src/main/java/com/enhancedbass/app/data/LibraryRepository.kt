package com.enhancedbass.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.enhancedbass.app.R
import com.enhancedbass.app.analysis.BassAnalyzer
import com.enhancedbass.app.export.VibrationImporter
import com.enhancedbass.app.haptics.HapticTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Track(
    val id: String,
    val uri: String,
    val title: String,
    val addedAt: Long,
)

enum class AnalysisStatus { Pending, Analyzing, Ready, Failed }

data class LibraryEntry(
    val track: Track,
    val status: AnalysisStatus,
    val progress: Float = 0f,
)

class LibraryRepository(
    private val context: Context,
    private val cache: HapticCache,
    private val manualTaps: ManualTapStore,
    private val projects: HapticProjectStore,
    private val analyzer: BassAnalyzer,
    private val scope: CoroutineScope,
) {
    private val libraryFile = File(context.filesDir, "library.json")

    private val _entries = MutableStateFlow(loadLibrary())
    val entries: StateFlow<List<LibraryEntry>> = _entries.asStateFlow()

    init {
        scope.launch {
            _entries.value
                .filter { it.status == AnalysisStatus.Pending }
                .forEach { analyze(it.track) }
        }
    }

    fun import(uri: Uri) {
        if (_entries.value.any { it.track.uri == uri.toString() }) return
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Provider does not grant persistable access", t)
        }

        val track = Track(
            id = UUID.randomUUID().toString(),
            uri = uri.toString(),
            title = displayName(uri),
            addedAt = System.currentTimeMillis(),
        )
        add(track)
    }

    /**
     * Shared files only keep their read grant for the current process, so copy
     * them into app storage before analysis and playback.
     */
    fun importShared(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            uris.forEach { uri -> importSharedOne(uri) }
        }
    }

    private suspend fun importSharedOne(uri: Uri) = withContext(Dispatchers.IO) {
        try {
            val name = displayName(uri)
            val extension = name.substringAfterLast('.', "audio")
                .lowercase()
                .filter { it.isLetterOrDigit() }
                .take(8)
                .ifBlank { "audio" }
            val imports = File(context.filesDir, "imports").apply { mkdirs() }
            val target = File(imports, "${UUID.randomUUID()}.$extension")
            context.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Could not open shared file")

            add(
                Track(
                    id = UUID.randomUUID().toString(),
                    uri = Uri.fromFile(target).toString(),
                    title = name,
                    addedAt = System.currentTimeMillis(),
                ),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Could not import shared audio", t)
        }
    }

    fun addDemo() {
        if (_entries.value.any { it.track.title == DEMO_TITLE }) return
        val file = File(context.filesDir, "demo_bass.wav")
        if (!file.isFile) {
            try {
                context.resources.openRawResource(R.raw.demo_bass).use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Could not create demo track", t)
                return
            }
        }
        add(
            Track(
                id = UUID.randomUUID().toString(),
                uri = Uri.fromFile(file).toString(),
                title = DEMO_TITLE,
                addedAt = System.currentTimeMillis(),
            ),
        )
    }

    fun remove(track: Track) {
        _entries.value = _entries.value.filterNot { it.track.id == track.id }
        cache.delete(track.id)
        manualTaps.clear(track.id)
        projects.clear(track.id)
        persist()
    }

    /**
     * Bundled test track: the song and its exported vibration project, so a
     * fresh install can try a full 89-clip edit without importing files.
     */
    fun addHoteiDemo() {
        if (_entries.value.any { it.track.title == HOTEI_TITLE }) return
        val audio = File(context.filesDir, "hotei_demo.m4a")
        if (!audio.isFile) {
            try {
                context.resources.openRawResource(R.raw.hotei_demo).use { input ->
                    audio.outputStream().use { output -> input.copyTo(output) }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Could not create Hotei demo", t)
                return
            }
        }
        val imported = try {
            context.resources.openRawResource(R.raw.hotei_demo_vibration)
                .bufferedReader(Charsets.UTF_8)
                .use { VibrationImporter.parse(it.readText()) }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not read Hotei demo JSON", t)
            null
        }
        val track = Track(
            id = UUID.randomUUID().toString(),
            uri = Uri.fromFile(audio).toString(),
            title = HOTEI_TITLE,
            addedAt = System.currentTimeMillis(),
        )
        add(track)
        if (imported != null) {
            manualTaps.replace(track.id, imported.tapsMs)
            projects.replace(track.id, imported.project)
        }
    }

    private fun add(track: Track) {
        _entries.value = _entries.value + LibraryEntry(track, AnalysisStatus.Pending)
        persist()
        scope.launch { analyze(track) }
    }

    private suspend fun analyze(track: Track) {
        update(track.id) { it.copy(status = AnalysisStatus.Analyzing, progress = 0f) }
        try {
            val hapticTrack: HapticTrack = analyzer.analyze(Uri.parse(track.uri)) { progress ->
                update(track.id) { it.copy(progress = progress) }
            }
            cache.save(track.id, hapticTrack)
            update(track.id) { it.copy(status = AnalysisStatus.Ready, progress = 1f) }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Log.w(TAG, "Analysis failed for ${track.title}", t)
            update(track.id) { it.copy(status = AnalysisStatus.Failed, progress = 0f) }
        }
    }

    @Synchronized
    private fun update(id: String, transform: (LibraryEntry) -> LibraryEntry) {
        _entries.value = _entries.value.map { entry ->
            if (entry.track.id == id) transform(entry) else entry
        }
    }

    private fun loadLibrary(): List<LibraryEntry> {
        if (!libraryFile.isFile) return emptyList()
        return try {
            val array = JSONArray(libraryFile.readText())
            (0 until array.length()).mapNotNull { index ->
                val json = array.getJSONObject(index)
                val track = Track(
                    id = json.getString("id"),
                    uri = json.getString("uri"),
                    title = json.getString("title"),
                    addedAt = json.optLong("addedAt"),
                )
                LibraryEntry(
                    track = track,
                    status = if (cache.has(track.id)) AnalysisStatus.Ready else AnalysisStatus.Pending,
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not read library", t)
            emptyList()
        }
    }

    private fun persist() {
        try {
            val array = JSONArray()
            for (entry in _entries.value) {
                array.put(
                    JSONObject()
                        .put("id", entry.track.id)
                        .put("uri", entry.track.uri)
                        .put("title", entry.track.title)
                        .put("addedAt", entry.track.addedAt),
                )
            }
            val tmp = File(libraryFile.parentFile, "${libraryFile.name}.tmp")
            tmp.writeText(array.toString())
            if (libraryFile.exists()) libraryFile.delete()
            if (!tmp.renameTo(libraryFile)) {
                tmp.copyTo(libraryFile, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not save library", t)
        }
    }

    private fun displayName(uri: Uri): String {
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        } catch (_: Throwable) {
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "Audio track"
    }

    private companion object {
        const val TAG = "EnhancedBass"
        const val DEMO_TITLE = "Demo Bass Loop"
        const val HOTEI_TITLE = "IGARASHI KANTA - Hotei"
    }
}
