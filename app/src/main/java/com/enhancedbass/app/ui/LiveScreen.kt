package com.enhancedbass.app.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.enhancedbass.app.live.LiveStatus
import kotlin.math.roundToInt

@Composable
fun LiveScreen(
    status: LiveStatus,
    level: Int,
    kicks: Int,
    message: String,
    delayMs: Int,
    hasVibrator: Boolean,
    enabled: Boolean,
    mic: Boolean,
    kickDetection: Boolean,
    sensitivity: Float,
    onMicChange: (Boolean) -> Unit,
    onKickDetectionChange: (Boolean) -> Unit,
    onSensitivityChange: (Float) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onDelayChange: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.GraphicEq,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Live haptics", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    "Vibrates with audio played in other apps. System audio reads the " +
                        "playback mix directly; Microphone hears the phone speaker for " +
                        "apps like SoundCloud that block capture. Nothing is recorded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = !mic,
                        onClick = { onMicChange(false) },
                        label = { Text("System audio") },
                        enabled = status == LiveStatus.Stopped || status == LiveStatus.Error,
                    )
                    FilterChip(
                        selected = mic,
                        onClick = { onMicChange(true) },
                        label = { Text("Microphone") },
                        enabled = status == LiveStatus.Stopped || status == LiveStatus.Error,
                    )
                }
                Text(
                    if (mic) {
                        "Hears the phone speaker. Keep media volume up and use the " +
                            "speaker, not headphones. SoundCloud needs this."
                    } else {
                        "Reads the playback mix directly. Works with YouTube, browsers " +
                            "and most players; SoundCloud blocks it."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Kick detection", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (mic) {
                                "Off by default: the microphone also hears the vibration " +
                                    "motor and room noise."
                            } else {
                                "Adds sharp taps on kicks. Turn it off to feel only bass."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = kickDetection,
                        onCheckedChange = onKickDetectionChange,
                        enabled = hasVibrator,
                    )
                }
                if (kickDetection) {
                    Text(
                        "Kick sensitivity ${(sensitivity * 100).roundToInt()}%",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Slider(
                        value = sensitivity,
                        onValueChange = onSensitivityChange,
                        valueRange = 0f..1f,
                        enabled = hasVibrator,
                    )
                }
                Text(
                    statusText(status),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (status == LiveStatus.Error) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
                if (status == LiveStatus.Error && message.isNotBlank()) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                LinearProgressIndicator(
                    progress = { level / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    if (kickDetection) {
                        "Kicks felt: $kicks"
                    } else {
                        "Bass only — enable kick detection when the source is clean."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    !hasVibrator -> Text(
                        "This device has no vibration motor.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )

                    !enabled -> Text(
                        "Haptics are disabled in Settings; capture can still be tested.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (status == LiveStatus.Stopped || status == LiveStatus.Error) {
                    Button(
                        onClick = onStart,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = hasVibrator,
                    ) {
                        Text(if (mic) "Start microphone haptics" else "Start live haptics")
                    }
                } else {
                    OutlinedButton(
                        onClick = onStop,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Stop")
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "Start this first, then play a song in the other app. A notification " +
                        "keeps capture alive while the screen is off; System audio also " +
                        "asks for capture permission each time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Live sync ${delayMs} ms",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Slider(
                    value = delayMs.toFloat(),
                    onValueChange = { onDelayChange(it.roundToInt()) },
                    valueRange = 0f..200f,
                    steps = 19,
                    enabled = hasVibrator,
                )
                Text(
                    "Raise it if the vibration feels early. Playback capture usually " +
                        "arrives just before the speaker, so 0-40 ms is the useful range.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "How it behaves",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "The bass reference is kept warm across pauses and track changes, " +
                        "so the next song starts at the right level instead of learning " +
                        "from silence.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "SoundCloud blocks system playback capture, so switch the source " +
                        "to Microphone for it. DRM-protected audio stays silent either way.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Stop the in-app player before going live; two haptic sources would " +
                        "fight over the motor. Starting live pauses it automatically. Kick " +
                        "length, decay and strengths follow the Settings sliders live.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun statusText(status: LiveStatus): String = when (status) {
    LiveStatus.Stopped -> "Off"
    LiveStatus.Starting -> "Starting capture…"
    LiveStatus.Waiting -> "Listening — play audio in another app"
    LiveStatus.Running -> "Live"
    LiveStatus.Error -> "Capture error"
}
