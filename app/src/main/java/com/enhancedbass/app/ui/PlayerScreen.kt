package com.enhancedbass.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.enhancedbass.app.data.AnalysisStatus
import com.enhancedbass.app.data.LibraryEntry
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(
    state: PlayerUiState,
    entry: LibraryEntry?,
    hapticsEnabled: Boolean,
    deviceInfo: DeviceInfo,
    manualTapCount: Int,
    tapRecording: Boolean,
    tapLeadMs: Int,
    onTogglePlayback: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onHapticsEnabledChange: (Boolean) -> Unit,
    onOpenLibrary: () -> Unit,
    onStartTapRecording: () -> Unit,
    onStopTapRecording: () -> Unit,
    onTap: () -> Unit,
    onUndoManualTap: () -> Unit,
    onClearManualTaps: () -> Unit,
    onTapLeadChange: (Int) -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
) {
    var dragPosition by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(state.mediaId) { dragPosition = null }
    LaunchedEffect(tapRecording, state.isPlaying, state.mediaId) {
        if (tapRecording && !state.isPlaying) onStopTapRecording()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Icon(
            Icons.Filled.MusicNote,
            contentDescription = null,
            modifier = Modifier.size(88.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))

        if (state.mediaId == null) {
            Text(
                if (state.connected) "Nothing playing" else "Connecting player…",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Pick a track from your library to start the bass.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            OutlinedButton(onClick = onOpenLibrary, enabled = state.connected) {
                Text("Browse library")
            }
            return@Column
        }

        Text(
            state.title.ifBlank { "Audio track" },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            playerStatus(state, entry),
            style = MaterialTheme.typography.bodySmall,
            color = if (entry?.status == AnalysisStatus.Failed) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(28.dp))
        val duration = state.durationMs.coerceAtLeast(0L)
        val max = duration.coerceAtLeast(1L).toFloat()
        val sliderValue = (dragPosition ?: state.positionMs.toFloat()).coerceIn(0f, max)
        Slider(
            value = sliderValue,
            onValueChange = { dragPosition = it },
            onValueChangeFinished = {
                dragPosition?.let { onSeek(it.toLong()) }
                dragPosition = null
            },
            valueRange = 0f..max,
            enabled = duration > 0,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(sliderValue.toLong()), style = MaterialTheme.typography.labelSmall)
            Text(formatTime(duration), style = MaterialTheme.typography.labelSmall)
        }

        Spacer(Modifier.height(20.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            FilledTonalIconButton(
                onClick = onPrevious,
                modifier = Modifier.size(56.dp),
                enabled = state.hasPrevious,
            ) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous track")
            }
            FilledIconButton(
                onClick = onTogglePlayback,
                modifier = Modifier.size(88.dp),
            ) {
                Icon(
                    if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(40.dp),
                )
            }
            FilledTonalIconButton(
                onClick = onNext,
                modifier = Modifier.size(56.dp),
                enabled = state.hasNext,
            ) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Next track")
            }
        }

        Spacer(Modifier.height(24.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Manual kick taps",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    when {
                        tapRecording ->
                            "Tap the pad on every kick. $manualTapCount recorded so far."
                        manualTapCount > 0 ->
                            "$manualTapCount taps recorded. They replace the auto kick " +
                                "timeline for this track."
                        else ->
                            "Play the song, then tap on every kick. Manual taps replace the " +
                                "auto kick timeline for this track."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (tapRecording) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .clip(MaterialTheme.shapes.large)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .pointerInput(Unit) {
                                detectTapGestures(onPress = { onTap() })
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "TAP",
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                "$manualTapCount taps",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onUndoManualTap,
                            enabled = manualTapCount > 0,
                        ) {
                            Text("Undo")
                        }
                        Button(
                            onClick = onStopTapRecording,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Stop recording")
                        }
                    }
                } else {
                    Button(
                        onClick = onStartTapRecording,
                        enabled = state.isPlaying && entry?.status == AnalysisStatus.Ready,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (manualTapCount > 0) {
                                "Record more taps"
                            } else {
                                "Start tap recording"
                            },
                        )
                    }
                    if (manualTapCount > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(onClick = onUndoManualTap) {
                                Text("Undo last")
                            }
                            OutlinedButton(
                                onClick = onClearManualTaps,
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Clear manual taps")
                            }
                        }
                    }
                }

                Text(
                    "Tap lead ${tapLeadMs} ms",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Slider(
                    value = tapLeadMs.toFloat(),
                    onValueChange = { onTapLeadChange(it.roundToInt()) },
                    valueRange = 0f..250f,
                    steps = 24,
                    enabled = !tapRecording,
                )
                Text(
                    "Each tap is placed this much earlier to cancel touch delay. " +
                        "Adjust while playing until the taps land on the beat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(28.dp))
        Card(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Bass haptics", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (!deviceInfo.hasVibrator) {
                            "No vibration motor on this device."
                        } else if (!hapticsEnabled) {
                            "Currently off."
                        } else {
                            "Synced to the bass of this track."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = hapticsEnabled,
                    onCheckedChange = onHapticsEnabledChange,
                    enabled = deviceInfo.hasVibrator,
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onImport,
                enabled = state.mediaId != null,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    Icons.Filled.FileOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Import JSON", maxLines = 1)
            }
            OutlinedButton(
                onClick = onExport,
                enabled = entry?.status == AnalysisStatus.Ready,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    Icons.Filled.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Export JSON", maxLines = 1)
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            "Haptics follow the cached bass timeline, not the audio itself. " +
                "They stop when you pause and re-sync from the current position when you resume.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private fun playerStatus(state: PlayerUiState, entry: LibraryEntry?): String {
    if (state.ended) return "Finished — press play to restart"
    return when {
        entry == null -> "This file is not in your library"
        entry.status == AnalysisStatus.Ready -> "Haptics ready"
        entry.status == AnalysisStatus.Analyzing ->
            "Preparing bass haptics ${(entry.progress * 100).roundToInt()}%"
        entry.status == AnalysisStatus.Failed -> "Haptic analysis failed for this file"
        else -> "Waiting to analyze"
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0) / 1000)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
