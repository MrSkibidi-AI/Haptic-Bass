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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.enhancedbass.app.update.UpdateState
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
    bassCutoffHz: Int,
    kickLowHz: Int,
    autoRecover: Boolean,
    drumAware: Boolean,
    autoUpdate: Boolean,
    updateState: UpdateState,
    deviceInfo: DeviceInfo,
    onEnabledChange: (Boolean) -> Unit,
    onBassGainChange: (Float) -> Unit,
    onKickGainChange: (Float) -> Unit,
    onKicksOnlyChange: (Boolean) -> Unit,
    onOffsetChange: (Int) -> Unit,
    onKickLengthChange: (Int) -> Unit,
    onKickDecayChange: (Int) -> Unit,
    onBassCutoffChange: (Int) -> Unit,
    onKickLowChange: (Int) -> Unit,
    onAutoRecoverChange: (Boolean) -> Unit,
    onDrumAwareChange: (Boolean) -> Unit,
    onAutoUpdateChange: (Boolean) -> Unit,
    onReanalyze: () -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenLive: () -> Unit,
) {
    var section by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    val versionName = remember {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = section == 0,
                onClick = { section = 0 },
                label = { Text("Haptics") },
            )
            FilterChip(
                selected = section == 1,
                onClick = { section = 1 },
                label = { Text("Experimental") },
            )
        }

        if (section == 0) {
            HapticsSettings(
                enabled = enabled,
                bassGain = bassGain,
                kickGain = kickGain,
                kicksOnly = kicksOnly,
                offsetMs = offsetMs,
                kickLengthMs = kickLengthMs,
                kickDecayPercent = kickDecayPercent,
                bassCutoffHz = bassCutoffHz,
                kickLowHz = kickLowHz,
                autoRecover = autoRecover,
                deviceInfo = deviceInfo,
                onEnabledChange = onEnabledChange,
                onBassGainChange = onBassGainChange,
                onKickGainChange = onKickGainChange,
                onKicksOnlyChange = onKicksOnlyChange,
                onOffsetChange = onOffsetChange,
                onKickLengthChange = onKickLengthChange,
                onKickDecayChange = onKickDecayChange,
                onBassCutoffChange = onBassCutoffChange,
                onKickLowChange = onKickLowChange,
                onAutoRecoverChange = onAutoRecoverChange,
                onReanalyze = onReanalyze,
            )
        } else {
            ExperimentalSettings(
                drumAware = drumAware,
                autoUpdate = autoUpdate,
                updateState = updateState,
                versionName = versionName,
                onDrumAwareChange = onDrumAwareChange,
                onAutoUpdateChange = onAutoUpdateChange,
                onReanalyze = onReanalyze,
                onCheckUpdates = onCheckUpdates,
                onInstallUpdate = onInstallUpdate,
                onOpenLive = onOpenLive,
            )
        }
    }
}

@Composable
private fun ColumnScope.HapticsSettings(
    enabled: Boolean,
    bassGain: Float,
    kickGain: Float,
    kicksOnly: Boolean,
    offsetMs: Int,
    kickLengthMs: Int,
    kickDecayPercent: Int,
    bassCutoffHz: Int,
    kickLowHz: Int,
    autoRecover: Boolean,
    deviceInfo: DeviceInfo,
    onEnabledChange: (Boolean) -> Unit,
    onBassGainChange: (Float) -> Unit,
    onKickGainChange: (Float) -> Unit,
    onKicksOnlyChange: (Boolean) -> Unit,
    onOffsetChange: (Int) -> Unit,
    onKickLengthChange: (Int) -> Unit,
    onKickDecayChange: (Int) -> Unit,
    onBassCutoffChange: (Int) -> Unit,
    onKickLowChange: (Int) -> Unit,
    onAutoRecoverChange: (Boolean) -> Unit,
    onReanalyze: () -> Unit,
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

    SettingsSection("Frequency") {
        Text(
            "Bass cutoff $bassCutoffHz Hz",
            style = MaterialTheme.typography.bodyLarge,
        )
        Slider(
            value = bassCutoffHz.toFloat(),
            onValueChange = { onBassCutoffChange(it.roundToInt()) },
            valueRange = 60f..160f,
            steps = 9,
        )
        Text(
            "Kick low cut $kickLowHz Hz",
            style = MaterialTheme.typography.bodyLarge,
        )
        Slider(
            value = kickLowHz.toFloat(),
            onValueChange = { onKickLowChange(it.roundToInt()) },
            valueRange = 60f..150f,
            steps = 8,
        )
        Text(
            "Kick band runs from the low cut to about 2.8x it. Lower bass cutoff " +
                "and higher kick cut separate a repeating kick from the bass rumble.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = onReanalyze, modifier = Modifier.fillMaxWidth()) {
            Text("Re-analyse library")
        }
        Text(
            "Frequency changes apply to Live immediately on its next start. Local " +
                "tracks keep their cached analysis until re-analyse.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SettingsSection("Recovery") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Auto-recover haptics", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "If Android silently stops the waveform, re-send it from the " +
                        "playhead every 20 seconds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = autoRecover,
                onCheckedChange = onAutoRecoverChange,
                enabled = enabled && deviceInfo.hasVibrator,
            )
        }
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

@Composable
private fun ColumnScope.ExperimentalSettings(
    drumAware: Boolean,
    autoUpdate: Boolean,
    updateState: UpdateState,
    versionName: String,
    onDrumAwareChange: (Boolean) -> Unit,
    onAutoUpdateChange: (Boolean) -> Unit,
    onReanalyze: () -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenLive: () -> Unit,
) {
    SettingsSection("Live mode") {
        Text(
            "Paused for now. Live haptics for other apps stay here until they are " +
                "ready for the main tabs.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = onOpenLive, modifier = Modifier.fillMaxWidth()) {
            Text("Open live mode")
        }
    }

    SettingsSection("Drum analysis") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Drum-aware detection", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Adds a mid-band attack check so bass slides and low noise are " +
                        "less likely to become kicks. On-device only, no cloud model.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = drumAware, onCheckedChange = onDrumAwareChange)
        }
        OutlinedButton(onClick = onReanalyze, modifier = Modifier.fillMaxWidth()) {
            Text("Re-analyse with this setting")
        }
        Text(
            "This is a signal-processing model, not a neural network. It needs a " +
                "re-analysis to change existing tracks.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SettingsSection("Updates") {
        InfoRow("Installed version", versionName)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Auto-check for updates", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Checks the release feed once at launch and lets you download " +
                        "and install a newer APK.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = autoUpdate, onCheckedChange = onAutoUpdateChange)
        }

        Text(
            updateText(updateState),
            style = MaterialTheme.typography.bodySmall,
            color = when (updateState) {
                is UpdateState.Failed -> MaterialTheme.colorScheme.error
                is UpdateState.Available -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )

        when (updateState) {
            is UpdateState.Available -> {
                Button(onClick = onInstallUpdate, modifier = Modifier.fillMaxWidth()) {
                    Text("Download & install ${updateState.version}")
                }
            }

            is UpdateState.Downloading -> {
                OutlinedButton(
                    onClick = {},
                    modifier = Modifier.fillMaxWidth(),
                    enabled = false,
                ) {
                    Text("Downloading ${(updateState.progress * 100).roundToInt()}%")
                }
            }

            else -> {
                OutlinedButton(
                    onClick = onCheckUpdates,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = updateState != UpdateState.Checking,
                ) {
                    Text(if (updateState == UpdateState.Checking) "Checking…" else "Check now")
                }
            }
        }

        Text(
            "Downloads the APK and opens the system package installer. After it " +
                "finishes, tap Open to return to Haptic Bass; your library, clips and " +
                "settings stay in place.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun updateText(state: UpdateState): String = when (state) {
    UpdateState.Idle -> "Not checked yet."
    UpdateState.Checking -> "Checking the release feed…"
    UpdateState.UpToDate -> "You are up to date."
    is UpdateState.Available -> {
        val notes = state.notes.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        if (notes.isBlank()) "Version ${state.version} is available." else notes.take(180)
    }
    is UpdateState.Downloading -> "Downloading ${(state.progress * 100).roundToInt()}%"
    is UpdateState.Ready -> "Version ${state.version} downloaded. Opening the installer…"
    is UpdateState.Failed -> "Update check failed: ${state.message}"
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
