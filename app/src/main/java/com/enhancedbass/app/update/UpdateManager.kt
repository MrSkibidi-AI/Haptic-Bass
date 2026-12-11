package com.enhancedbass.app.update

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import com.enhancedbass.app.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(
        val version: String,
        val url: String,
        val notes: String,
    ) : UpdateState

    data class Downloading(val progress: Float) : UpdateState
    data class Ready(val version: String, val path: String) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Checks the private repo's public release feed. The repo has to be public for
 * the anonymous GitHub API call to work; a private repo simply reports that no
 * public feed exists instead of pretending an update was checked.
 */
class UpdateManager(
    private val context: Context,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    fun check(silent: Boolean = false) {
        scope.launch {
            if (_state.value == UpdateState.Checking) return@launch
            _state.value = UpdateState.Checking
            try {
                val result = withContext(Dispatchers.IO) { fetchLatest() }
                _state.value = if (result == null) UpdateState.UpToDate else UpdateState.Available(
                    version = result.version,
                    url = result.url,
                    notes = result.notes,
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Update check failed", t)
                _state.value = if (silent) {
                    UpdateState.Idle
                } else {
                    UpdateState.Failed(t.message ?: "Could not check for updates")
                }
            }
        }
    }

    fun install() {
        val available = _state.value as? UpdateState.Available ?: return
        scope.launch {
            _state.value = UpdateState.Downloading(0f)
            try {
                val apk = withContext(Dispatchers.IO) {
                    download(available.url) { progress ->
                        _state.value = UpdateState.Downloading(progress)
                    }
                }
                _state.value = UpdateState.Ready(available.version, apk.absolutePath)
                launchInstaller(apk)
            } catch (t: Throwable) {
                Log.w(TAG, "Update download failed", t)
                _state.value = UpdateState.Failed(t.message ?: "Could not download the update")
            }
        }
    }

    private fun fetchLatest(): Latest? {
        val connection = URL(API_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "HapticBass")
        try {
            val code = connection.responseCode
            if (code == 404) error("No public release feed yet")
            if (code != 200) error("GitHub returned HTTP $code")
            val json = connection.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(json)
            val tag = root.optString("tag_name").ifBlank { root.optString("name") }
            val version = tag.trim().removePrefix("v").removePrefix("V")
            if (version.isBlank() || !isNewer(version, currentVersion())) return null
            val assets = root.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                    val url = asset.optString("browser_download_url")
                    if (url.isNotBlank()) {
                        return Latest(version, url, root.optString("body"))
                    }
                }
            }
            return null
        } finally {
            connection.disconnect()
        }
    }

    private fun download(url: String, onProgress: (Float) -> Unit): File {
        val target = File(context.cacheDir, "haptic-bass-update.apk")
        if (target.exists()) target.delete()
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "HapticBass")
        try {
            if (connection.responseCode != 200) {
                error("Download returned HTTP ${connection.responseCode}")
            }
            val total = connection.contentLengthLong.coerceAtLeast(0L)
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (total > 0) onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            if (target.length() <= 0L) error("Downloaded file is empty")
            return target
        } finally {
            connection.disconnect()
        }
    }

    private fun launchInstaller(apk: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk,
        )
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        // File managers and Termux also claim APK files; prefer the system
        // installer so the update opens its normal install screen.
        val installer = context.packageManager
            .queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName }
            .firstOrNull { it.contains("packageinstaller", ignoreCase = true) }
        if (installer != null) intent.setPackage(installer)
        context.startActivity(intent)
    }

    private fun currentVersion(): String {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return info.versionName ?: "0"
    }

    private data class Latest(val version: String, val url: String, val notes: String)

    companion object {
        private const val TAG = "HapticBass"
        private const val TIMEOUT_MS = 10_000
        private const val API_URL =
            "https://api.github.com/repos/MrSkibidi-AI/Haptic-Bass/releases/latest"

        /** True when [candidate] is a newer dotted version than [current]. */
        fun isNewer(candidate: String, current: String): Boolean {
            val a = candidate.split('.')
            val b = current.split('.')
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { "0" }.takeWhile(Char::isDigit).toIntOrNull() ?: 0
                val y = b.getOrElse(i) { "0" }.takeWhile(Char::isDigit).toIntOrNull() ?: 0
                if (x != y) return x > y
            }
            return false
        }
    }
}
