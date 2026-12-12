package com.enhancedbass.app.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Tab(val label: String, val icon: ImageVector) {
    Library("Library", Icons.Filled.LibraryMusic),
    Player("Player", Icons.Filled.PlayCircle),
    Live("Live", Icons.Filled.GraphicEq),
    Edit("Edit", Icons.Filled.Timeline),
    Settings("Settings", Icons.Filled.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(viewModel: MainViewModel = viewModel()) {
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val libraryMessage by viewModel.libraryMessage.collectAsStateWithLifecycle()
    val playerState by viewModel.player.collectAsStateWithLifecycle()
    val hapticsEnabled by viewModel.hapticsEnabled.collectAsStateWithLifecycle()
    val bassGain by viewModel.bassGain.collectAsStateWithLifecycle()
    val kickGain by viewModel.kickGain.collectAsStateWithLifecycle()
    val kicksOnly by viewModel.kicksOnly.collectAsStateWithLifecycle()
    val offset by viewModel.hapticsOffset.collectAsStateWithLifecycle()
    val tapLead by viewModel.tapLead.collectAsStateWithLifecycle()
    val kickLength by viewModel.kickLength.collectAsStateWithLifecycle()
    val kickDecay by viewModel.kickDecay.collectAsStateWithLifecycle()
    val manualTaps by viewModel.manualTaps.collectAsStateWithLifecycle()
    val tapRecording by viewModel.tapRecording.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val liveStatus by viewModel.liveStatus.collectAsStateWithLifecycle()
    val liveLevel by viewModel.liveLevel.collectAsStateWithLifecycle()
    val liveKicks by viewModel.liveKicks.collectAsStateWithLifecycle()
    val liveMessage by viewModel.liveMessage.collectAsStateWithLifecycle()
    val liveDelay by viewModel.liveDelay.collectAsStateWithLifecycle()
    val liveMic by viewModel.liveMic.collectAsStateWithLifecycle()
    val micKicks by viewModel.micKicks.collectAsStateWithLifecycle()
    val systemKicks by viewModel.systemKicks.collectAsStateWithLifecycle()
    val liveSensitivity by viewModel.liveSensitivity.collectAsStateWithLifecycle()
    val bassCutoff by viewModel.bassCutoff.collectAsStateWithLifecycle()
    val kickLow by viewModel.kickLow.collectAsStateWithLifecycle()
    val autoRecover by viewModel.autoRecover.collectAsStateWithLifecycle()
    val drumAware by viewModel.drumAware.collectAsStateWithLifecycle()
    val autoUpdate by viewModel.autoUpdate.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val projectionManager = remember {
        context.getSystemService(MediaProjectionManager::class.java)
    }
    val liveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startLive(result.resultCode, data)
        } else {
            viewModel.cancelLiveStart()
        }
    }
    val batterySaver = remember {
        context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    }

    val exportScope = rememberCoroutineScope()
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val file = viewModel.pendingExport
        viewModel.pendingExport = null
        if (uri != null && file != null) {
            exportScope.launch {
                val saved = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(file.json.toByteArray(Charsets.UTF_8))
                        } ?: error("No output stream for $uri")
                    }.isSuccess
                }
                if (!saved) Log.w("EnhancedBass", "Could not write vibration JSON to $uri")
                Toast.makeText(
                    context,
                    if (saved) "Vibration JSON saved" else "Could not save vibration JSON",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val jsonImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            exportScope.launch {
                val message = viewModel.importTimeline(uri)
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    var tabName by rememberSaveable { mutableStateOf(Tab.Library.name) }
    val tab = Tab.valueOf(tabName)
    val immersiveEditor = LocalConfiguration.current.orientation ==
        Configuration.ORIENTATION_LANDSCAPE && tab == Tab.Edit

    // Slow preview belongs to the editor; leaving the tab restores normal speed.
    LaunchedEffect(tab) {
        if (tab != Tab.Edit) viewModel.setSpeed(1f)
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.import(uri)
            tabName = Tab.Library.name
        }
    }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            viewModel.importFolder(uri)
            tabName = Tab.Library.name
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.startLiveMic()
        } else {
            viewModel.cancelLiveStart()
        }
    }

    LaunchedEffect(libraryMessage) {
        val text = libraryMessage ?: return@LaunchedEffect
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        viewModel.clearLibraryMessage()
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Scaffold(
        topBar = {
            if (!immersiveEditor) {
                CenterAlignedTopAppBar(
                    title = { Text("Haptic Bass", style = MaterialTheme.typography.titleLarge) },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            }
        },
        bottomBar = {
            if (!immersiveEditor) {
                NavigationBar {
                    // Live is parked under Settings > Experimental for now.
                    Tab.entries.filter { it != Tab.Live }.forEach { item ->
                        NavigationBarItem(
                            selected = tab == item,
                            onClick = { tabName = item.name },
                            icon = { Icon(item.icon, contentDescription = item.label) },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(Modifier.padding(innerPadding)) {
            when (tab) {
                Tab.Library -> LibraryScreen(
                    entries = entries,
                    deviceInfo = viewModel.deviceInfo,
                    batterySaver = batterySaver,
                    playerReady = playerState.connected,
                    updateVersion = (updateState as? com.enhancedbass.app.update.UpdateState.Available)
                        ?.version,
                    onInstallUpdate = viewModel::installUpdate,
                    onImport = { importLauncher.launch(arrayOf("audio/*")) },
                    onImportFolder = { folderLauncher.launch(null) },
                    onPlayAll = {
                        viewModel.playAll()
                        tabName = Tab.Player.name
                    },
                    onAddDemo = viewModel::addDemo,
                    onAddHoteiDemo = viewModel::addHoteiDemo,
                    onPlay = { track ->
                        viewModel.play(track)
                        tabName = Tab.Player.name
                    },
                    onDelete = viewModel::remove,
                )

                Tab.Player -> PlayerScreen(
                    state = playerState,
                    entry = entries.entryFor(playerState.mediaId),
                    hapticsEnabled = hapticsEnabled,
                    deviceInfo = viewModel.deviceInfo,
                    manualTapCount = playerState.mediaId?.let { manualTaps[it]?.size } ?: 0,
                    tapRecording = tapRecording,
                    tapLeadMs = tapLead,
                    onTogglePlayback = viewModel::togglePlayback,
                    onNext = viewModel::skipToNext,
                    onPrevious = viewModel::skipToPrevious,
                    onSeek = viewModel::seekTo,
                    onHapticsEnabledChange = viewModel::setHapticsEnabled,
                    onOpenLibrary = { tabName = Tab.Library.name },
                    onStartTapRecording = viewModel::startTapRecording,
                    onStopTapRecording = viewModel::stopTapRecording,
                    onTap = viewModel::recordManualTap,
                    onUndoManualTap = viewModel::undoManualTap,
                    onClearManualTaps = viewModel::clearManualTaps,
                    onTapLeadChange = viewModel::setTapLead,
                    onImport = {
                        jsonImportLauncher.launch(arrayOf("application/json", "text/plain"))
                    },
                    onExport = {
                        exportScope.launch {
                            val file = viewModel.buildExport() ?: return@launch
                            viewModel.pendingExport = file
                            exportLauncher.launch(file.name)
                        }
                    },
                )

                Tab.Live -> LiveScreen(
                    status = liveStatus,
                    level = liveLevel,
                    kicks = liveKicks,
                    message = liveMessage,
                    delayMs = liveDelay,
                    hasVibrator = viewModel.deviceInfo.hasVibrator,
                    enabled = hapticsEnabled,
                    mic = liveMic,
                    kickDetection = if (liveMic) micKicks else systemKicks,
                    sensitivity = liveSensitivity,
                    onMicChange = {
                        viewModel.setLiveMic(it)
                        viewModel.cancelLiveStart()
                    },
                    onKickDetectionChange = {
                        if (liveMic) viewModel.setMicKicks(it) else viewModel.setSystemKicks(it)
                    },
                    onSensitivityChange = viewModel::setLiveSensitivity,
                    onStart = {
                        if (liveMic) {
                            if (ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO,
                                ) == PackageManager.PERMISSION_GRANTED
                            ) {
                                viewModel.startLiveMic()
                            } else {
                                micPermission.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        } else {
                            projectionManager?.createScreenCaptureIntent()
                                ?.let(liveLauncher::launch)
                        }
                    },
                    onStop = viewModel::stopLive,
                    onDelayChange = viewModel::setLiveDelay,
                )

                Tab.Edit -> EditorScreen(
                    state = playerState,
                    entry = entries.entryFor(playerState.mediaId),
                    clips = playerState.mediaId?.let { projects[it]?.clips }.orEmpty(),
                    bpmOverride = playerState.mediaId?.let { projects[it]?.bpm },
                    autoKick = playerState.mediaId?.let { projects[it]?.autoKick } ?: true,
                    autoBass = playerState.mediaId?.let { projects[it]?.autoBass } ?: true,
                    loopStartMs = playerState.loopStartMs,
                    loopEndMs = playerState.loopEndMs,
                    looping = playerState.looping,
                    bassGain = bassGain,
                    kickGain = kickGain,
                    kicksOnly = kicksOnly,
                    tapLeadMs = tapLead,
                    kickLengthMs = kickLength,
                    kickDecayPercent = kickDecay,
                    onTogglePlayback = viewModel::togglePlayback,
                    onPause = viewModel::pausePlayback,
                    onSeek = viewModel::seekTo,
                    onAddClip = viewModel::addClip,
                    onSetLoopRange = viewModel::setLoopRange,
                    onSetLoopStart = viewModel::setLoopStart,
                    onSetLoopEnd = viewModel::setLoopEnd,
                    onSetLooping = viewModel::setLooping,
                    onUpdateClip = viewModel::updateClip,
                    onRemoveClip = viewModel::removeClip,
                    onClearProject = viewModel::clearProject,
                    onSetBpm = viewModel::setBpm,
                    onSetAutoKick = viewModel::setAutoKick,
                    onSetAutoBass = viewModel::setAutoBass,
                    onMakeAutoKicksEditable = viewModel::makeAutoKicksEditable,
                    onSetSpeed = viewModel::setSpeed,
                    onOpenLibrary = { tabName = Tab.Library.name },
                    loadWaveform = viewModel::loadWaveform,
                    loadBeatGrid = viewModel::loadBeatGrid,
                    loadVibrationEnvelope = viewModel::loadVibrationEnvelope,
                    loadAutoLanes = viewModel::loadAutoLanes,
                )

                Tab.Settings -> SettingsScreen(
                    enabled = hapticsEnabled,
                    bassGain = bassGain,
                    kickGain = kickGain,
                    kicksOnly = kicksOnly,
                    offsetMs = offset,
                    kickLengthMs = kickLength,
                    kickDecayPercent = kickDecay,
                    bassCutoffHz = bassCutoff,
                    kickLowHz = kickLow,
                    autoRecover = autoRecover,
                    drumAware = drumAware,
                    autoUpdate = autoUpdate,
                    updateState = updateState,
                    deviceInfo = viewModel.deviceInfo,
                    onEnabledChange = viewModel::setHapticsEnabled,
                    onBassGainChange = viewModel::setBassGain,
                    onKickGainChange = viewModel::setKickGain,
                    onKicksOnlyChange = viewModel::setKicksOnly,
                    onOffsetChange = viewModel::setTimingOffset,
                    onKickLengthChange = viewModel::setKickLength,
                    onKickDecayChange = viewModel::setKickDecay,
                    onBassCutoffChange = viewModel::setBassCutoff,
                    onKickLowChange = viewModel::setKickLow,
                    onAutoRecoverChange = viewModel::setAutoRecover,
                    onDrumAwareChange = viewModel::setDrumAware,
                    onAutoUpdateChange = viewModel::setAutoUpdate,
                    onReanalyze = viewModel::reanalyzeAll,
                    onCheckUpdates = viewModel::checkForUpdates,
                    onInstallUpdate = viewModel::installUpdate,
                    onOpenLive = { tabName = Tab.Live.name },
                )
            }
        }
    }
}
