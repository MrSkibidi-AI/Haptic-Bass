package com.enhancedbass.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import com.enhancedbass.app.R
import com.enhancedbass.app.analysis.BassAnalyzer
import com.enhancedbass.app.export.VibrationImporter
import com.enhancedbass.app.haptics.HapticTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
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
    val failure: String? = null,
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

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val analysisQueue = Channel<String>(Channel.UNLIMITED)

    init {
        repeat(ANALYSIS_WORKERS) {
            scope.launch {
                for (id in analysisQueue) {
                    val track = _entries.value
                        .firstOrNull { it.track.id == id }
                        ?.track
                        ?: continue
                    analyze(track)
                }
            }
        }
        _entries.value
            .filter { it.status == AnalysisStatus.Pending }
            .forEach { analysisQueue.trySend(it.track.id) }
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
     * Scans a picked folder (and every subfolder) for audio files, adds them to
     * the library and queues the analysis. The tree grant survives restarts.
     */
    fun importFolder(treeUri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Folder provider does not grant persistable access", t)
        }
        scope.launch(Dispatchers.IO) {
            val found = try {
                scanTree(treeUri)
            } catch (t: Throwable) {
                Log.w(TAG, "Could not scan folder", t)
                emptyList()
            }
            var added = 0
            for (uri in found) {
                if (addFromTree(uri)) added++
            }
            _message.value = when {
                found.isEmpty() -> "No audio files found in that folder"
                added == 0 -> "Those tracks are already in the library"
                else -> "Added $added tracks — analysing in the background"
            }
        }
    }

    private fun addFromTree(uri: Uri): Boolean {
        val value = uri.toString()
        if (_entries.value.any { it.track.uri == value }) return false
        add(
            Track(
                id = UUID.randomUUID().toString(),
                uri = value,
                title = displayName(uri),
                addedAt = System.currentTimeMillis(),
            ),
        )
        return true
    }

    private fun scanTree(treeUri: Uri): List<Uri> {
        val root = DocumentsContract.getTreeDocumentId(treeUri)
        val audio = LinkedHashSet<Uri>()
        val folders = ArrayDeque<String>().apply { add(root) }
        while (folders.isNotEmpty()) {
            val parent = folders.removeLast()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parent)
            try {
                context.contentResolver.query(
                    children,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                    ),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0) ?: continue
                        val name = cursor.getString(1) ?: ""
                        val mime = cursor.getString(2) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            folders.add(id)
                        } else if (mime.startsWith("audio/") || isAudioName(name)) {
                            audio.add(DocumentsContract.buildDocumentUriUsingTree(treeUri, id))
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Could not read folder $parent", t)
            }
        }
        return audio.toList()
    }

    private fun isAudioName(name: String): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase()
        return extension in AUDIO_EXTENSIONS
    }

    fun clearMessage() {
        _message.value = null
    }

    /** Drops every cached analysis and re-queues the library after a settings change. */
    fun reanalyzeAll() {
        val entries = _entries.value
        if (entries.isEmpty()) return
        entries.forEach { cache.delete(it.track.id) }
        _entries.value = entries.map {
            it.copy(status = AnalysisStatus.Pending, progress = 0f, failure = null)
        }
        persist()
        _entries.value.forEach { analysisQueue.trySend(it.track.id) }
        _message.value = "Re-analysing ${entries.size} tracks"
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
        if (_entries.value.any { it.track.uri == track.uri }) return
        _entries.value = _entries.value + LibraryEntry(track, AnalysisStatus.Pending)
        persist()
        analysisQueue.trySend(track.id)
    }

    private suspend fun analyze(track: Track) {
        if (_entries.value.none { it.track.id == track.id }) return
        update(track.id) {
            it.copy(status = AnalysisStatus.Analyzing, progress = 0f, failure = null)
        }
        try {
            val hapticTrack: HapticTrack = analyzer.analyze(Uri.parse(track.uri)) { progress ->
                update(track.id) { it.copy(progress = progress) }
            }
            cache.save(track.id, hapticTrack)
            update(track.id) {
                it.copy(status = AnalysisStatus.Ready, progress = 1f, failure = null)
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Log.w(TAG, "Analysis failed for ${track.title}", t)
            val reason = t.message?.take(120)?.takeIf { it.isNotBlank() } ?: "Unsupported audio"
            update(track.id) {
                it.copy(status = AnalysisStatus.Failed, progress = 0f, failure = reason)
            }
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
        // Half the cores, capped at 3: batch decode gets faster without
        // starving playback or baking the phone during a folder import.
        val ANALYSIS_WORKERS =
            (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 3)

        val AUDIO_EXTENSIONS = setOf(
            "mp3", "m4a", "aac", "wav", "flac", "ogg", "opus", "wma",
            "amr", "mid", "midi", "3gp", "mp4",
        )
    }
}
