package com.enhancedbass.app.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    enabled: Boolean,
    bassGain: Float,
    kickGain: Float,
    kicksOnly: Boolean,
    offsetMs: Int,
    kickLengthMs: Int,
    kickDecayPercent: Int,
    deviceInfo: DeviceInfo,
    onEnabledChange: (Boolean) -> Unit,
    onBassGainChange: (Float) -> Unit,
    onKickGainChange: (Float) -> Unit,
    onKicksOnlyChange: (Boolean) -> Unit,
    onOffsetChange: (Int) -> Unit,
    onKickLengthChange: (Int) -> Unit,
    onKickDecayChange: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsSection("Haptics") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Enable haptics", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Bass sustain plus crisp taps on kicks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    enabled = deviceInfo.hasVibrator,
                )
            }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Kicks only", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Mute the bass rumble and vibrate only on kick attacks.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = kicksOnly,
                    onCheckedChange = onKicksOnlyChange,
                    enabled = enabled && deviceInfo.hasVibrator,
                )
            }

            Text(
                "Bass strength ${(bassGain * 100).roundToInt()}%",
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = bassGain,
                onValueChange = onBassGainChange,
                valueRange = 0f..1f,
                enabled = enabled && deviceInfo.hasVibrator && !kicksOnly,
            )

            Text(
                "Kick strength ${(kickGain * 100).roundToInt()}%",
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = kickGain,
                onValueChange = onKickGainChange,
                valueRange = 0f..1f,
                enabled = enabled && deviceInfo.hasVibrator,
            )

            Text(
                "Kick length $kickLengthMs ms",
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = kickLengthMs.toFloat(),
                onValueChange = { onKickLengthChange(it.roundToInt()) },
                valueRange = 20f..80f,
                steps = 5,
                enabled = enabled && deviceInfo.hasVibrator,
            )
            Text(
                "A longer pulse drives the motor harder than a 20 ms click. " +
                    "The OnePlus 12 is already at maximum amplitude, so length is the " +
                    "remaining strength control.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                "Kick decay $kickDecayPercent%",
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = kickDecayPercent.toFloat(),
                onValueChange = { onKickDecayChange(it.roundToInt()) },
                valueRange = 0f..100f,
                steps = 9,
                enabled = enabled && deviceInfo.hasVibrator && kickLengthMs > 20,
            )
            Text(
                "0% keeps the tail flat; 100% fades it to silence at the end of the kick.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text(
                "Sync offset ${signedMs(offsetMs)}",
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = offsetMs.toFloat(),
                onValueChange = { onOffsetChange(it.roundToInt()) },
                valueRange = -200f..200f,
                steps = 39,
                enabled = enabled && deviceInfo.hasVibrator,
            )
            Text(
                "Positive values shift haptics earlier; negative values delay them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsSection("Device") {
            InfoRow(
                "Vibration motor",
                when {
                    !deviceInfo.hasVibrator -> "Not detected"
                    deviceInfo.hasAmplitudeControl -> "LRA, amplitude controlled"
                    else -> "ERM, on/off only"
                },
            )
            InfoRow("Vibrators", deviceInfo.vibratorCount.toString())
            InfoRow("Android API", Build.VERSION.SDK_INT.toString())
            InfoRow(
                "Output",
                if (deviceInfo.hasAmplitudeControl) {
                    "Separate bass + kick channels"
                } else {
                    "On/off bass pulses"
                },
            )
        }

        SettingsSection("Good to know") {
            Text(
                "Local files get a full cached analysis. The Live tab captures " +
                    "SoundCloud, YouTube and other apps as they play; DRM audio and " +
                    "apps that block playback capture stay silent.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Battery saver mutes Android media haptics. Turning the screen off with the " +
                    "power button briefly interrupts vibration; the app re-sends the rest " +
                    "of the waveform automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Analysis happens once per track and is cached on the device. " +
                    "Playback itself adds no audio processing.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "If the taps feel clipped or mushy, lower the system vibration intensity " +
                    "for media. Android scales the app's waveform on top of it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun signedMs(value: Int): String =
    if (value > 0) "+$value ms" else "$value ms"
