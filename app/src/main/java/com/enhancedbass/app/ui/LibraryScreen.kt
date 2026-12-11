package com.enhancedbass.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.enhancedbass.app.data.AnalysisStatus
import com.enhancedbass.app.data.LibraryEntry
import com.enhancedbass.app.data.Track
import kotlin.math.roundToInt

@Composable
fun LibraryScreen(
    entries: List<LibraryEntry>,
    deviceInfo: DeviceInfo,
    batterySaver: Boolean,
    playerReady: Boolean,
    updateVersion: String?,
    onInstallUpdate: () -> Unit,
    onImport: () -> Unit,
    onImportFolder: () -> Unit,
    onPlayAll: () -> Unit,
    onAddDemo: () -> Unit,
    onAddHoteiDemo: () -> Unit,
    onPlay: (Track) -> Unit,
    onDelete: (Track) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            DeviceCard(deviceInfo = deviceInfo, batterySaver = batterySaver)
        }
        if (updateVersion != null) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "Update $updateVersion available",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Download the newer APK and install it over this build.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = onInstallUpdate, modifier = Modifier.fillMaxWidth()) {
                            Text("Download & install")
                        }
                    }
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = onImport, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Import files")
                }
                OutlinedButton(onClick = onImportFolder, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Analyse folder")
                }
            }
        }
        item {
            OutlinedButton(onClick = onAddHoteiDemo, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.MusicNote, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Hotei demo — song + 89 kicks")
            }
        }
        if (entries.any { it.status == AnalysisStatus.Ready || it.status == AnalysisStatus.Failed }) {
            item {
                OutlinedButton(
                    onClick = onPlayAll,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = playerReady,
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Play all")
                }
            }
        }
        if (entries.isEmpty()) {
            item {
                EmptyLibrary(onAddDemo = onAddDemo)
            }
        } else {
            items(entries, key = { it.track.id }) { entry ->
                TrackCard(
                    entry = entry,
                    playerReady = playerReady,
                    onPlay = onPlay,
                    onDelete = onDelete,
                )
            }
        }
    }
}

@Composable
private fun DeviceCard(deviceInfo: DeviceInfo, batterySaver: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        when {
                            !deviceInfo.hasVibrator -> "No vibration motor detected"
                            deviceInfo.hasAmplitudeControl -> "Flagship LRA haptics"
                            else -> "Basic motor haptics"
                        },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        when {
                            !deviceInfo.hasVibrator -> "This device cannot vibrate."
                            deviceInfo.hasAmplitudeControl ->
                                "Crisp kick taps over a quiet bass sustain."
                            else ->
                                "On/off bass pulses (${deviceInfo.vibratorCount} vibrator)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (batterySaver) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Battery saver is on. Android mutes media haptics while it is active.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackCard(
    entry: LibraryEntry,
    playerReady: Boolean,
    onPlay: (Track) -> Unit,
    onDelete: (Track) -> Unit,
) {
    val playable = playerReady &&
        (entry.status == AnalysisStatus.Ready || entry.status == AnalysisStatus.Failed)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = playable) { onPlay(entry.track) },
    ) {
        Column {
            Row(
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.track.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        statusText(entry),
                        style = MaterialTheme.typography.bodySmall,
                        color = when (entry.status) {
                            AnalysisStatus.Failed -> MaterialTheme.colorScheme.error
                            AnalysisStatus.Ready -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                IconButton(onClick = { onPlay(entry.track) }, enabled = playable) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play")
                }
                IconButton(onClick = { onDelete(entry.track) }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete")
                }
            }
            if (entry.status == AnalysisStatus.Analyzing) {
                LinearProgressIndicator(
                    progress = { entry.progress },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun statusText(entry: LibraryEntry): String = when (entry.status) {
    AnalysisStatus.Pending -> "Waiting to analyze"
    AnalysisStatus.Analyzing -> "Analyzing bass ${(entry.progress * 100).roundToInt()}%"
    AnalysisStatus.Ready -> "Haptics ready"
    AnalysisStatus.Failed -> "Analysis failed — ${entry.failure ?: "plays without haptics"}"
}

@Composable
private fun EmptyLibrary(onAddDemo: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Filled.GraphicEq,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text("No tracks yet", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "Import a local audio file, or share one to Haptic Bass from Files. " +
                "For SoundCloud and other streaming apps use the Live tab, which " +
                "captures playback while it runs.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onAddDemo) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Try the demo track")
        }
    }
}
