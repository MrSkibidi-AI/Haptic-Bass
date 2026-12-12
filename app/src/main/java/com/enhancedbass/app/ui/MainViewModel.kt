package com.enhancedbass.app.ui

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.enhancedbass.app.EnhancedBassApp
import com.enhancedbass.app.data.AnalysisStatus
import com.enhancedbass.app.data.HapticClip
import com.enhancedbass.app.data.HapticLane
import com.enhancedbass.app.data.LibraryEntry
import com.enhancedbass.app.data.Track
import com.enhancedbass.app.export.ExportFile
import com.enhancedbass.app.export.VibrationExporter
import com.enhancedbass.app.export.VibrationImporter
import com.enhancedbass.app.haptics.AutoLanes
import com.enhancedbass.app.haptics.BeatGrid
import com.enhancedbass.app.haptics.TimelineComposer
import com.enhancedbass.app.haptics.VibrationEnvelope
import com.enhancedbass.app.haptics.WaveformBuilder
import com.enhancedbass.app.live.LiveHapticsService
import com.enhancedbass.app.live.LiveStatus
import com.enhancedbass.app.playback.PlaybackService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.roundToLong

data class PlayerUiState(
    val connected: Boolean = false,
    val mediaId: String? = null,
    val title: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val ended: Boolean = false,
    val speed: Float = 1f,
    val loopStartMs: Long? = null,
    val loopEndMs: Long? = null,
    val looping: Boolean = false,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
)

data class DeviceInfo(
    val hasVibrator: Boolean,
    val hasAmplitudeControl: Boolean,
    val vibratorCount: Int,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as EnhancedBassApp).container

    val entries = container.library.entries
    val libraryMessage = container.library.message
    val hapticsEnabled = container.settings.enabled
    val bassGain = container.settings.bassGain
    val kickGain = container.settings.kickGain
    val kicksOnly = container.settings.kicksOnly
    val hapticsOffset = container.settings.timingOffsetMs
    val tapLead = container.settings.tapLeadMs
    val kickLength = container.settings.kickLengthMs
    val kickDecay = container.settings.kickDecayPercent
    val manualTaps = container.manualTaps.taps
    val tapRecording = container.manualTaps.recording
    val projects = container.projects.projects
    val liveStatus = container.live.status
    val liveLevel = container.live.level
    val liveKicks = container.live.kicks
    val liveMessage = container.live.message
    val liveDelay = container.settings.liveDelayMs
    val liveMic = container.settings.liveMic
    val micKicks = container.settings.micKicks
    val systemKicks = container.settings.systemKicks
    val liveSensitivity = container.settings.liveSensitivity
    val bassCutoff = container.settings.bassCutoffHz
    val kickLow = container.settings.kickLowHz
    val autoRecover = container.settings.autoRecover
    val drumAware = container.settings.drumAware
    val autoUpdate = container.settings.autoUpdate
    val updateState = container.updates.state

    val deviceInfo = DeviceInfo(
        hasVibrator = container.device.hasVibrator,
        hasAmplitudeControl = container.device.hasAmplitudeControl,
        vibratorCount = container.device.vibratorIds.size,
    )

    private val _player = MutableStateFlow(PlayerUiState())
    val player: StateFlow<PlayerUiState> = _player.asStateFlow()

    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var pollJob: Job? = null

    /** Handed to the JSON save picker; survives a rotation while it is open. */
    var pendingExport: ExportFile? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            // Tapping only makes sense while the track is actually running.
            if (!player.isPlaying) container.manualTaps.setRecording(false)
            updateSnapshot()
        }
    }

    init {
        connect()
        if (container.settings.autoUpdate.value) container.updates.check(silent = true)
    }

    fun import(uri: Uri) = container.library.import(uri)

    fun importFolder(uri: Uri) = container.library.importFolder(uri)

    fun clearLibraryMessage() = container.library.clearMessage()

    fun addDemo() = container.library.addDemo()

    fun addHoteiDemo() = container.library.addHoteiDemo()

    fun startLive(resultCode: Int, data: Intent) {
        prepareLive()
        LiveHapticsService.start(getApplication(), resultCode, data)
    }

    fun startLiveMic() {
        prepareLive()
        LiveHapticsService.startMic(getApplication())
    }

    private fun prepareLive() {
        // Two haptic sources would cancel each other on the single motor.
        val mediaController = controller
        if (mediaController?.isPlaying == true) mediaController.pause()
        container.manualTaps.setRecording(false)
        container.live.setStatus(LiveStatus.Starting)
    }

    fun stopLive() = LiveHapticsService.stop(getApplication())

    fun cancelLiveStart() = container.live.reset()

    fun setLiveDelay(value: Int) = container.settings.setLiveDelay(value)

    fun setLiveMic(value: Boolean) = container.settings.setLiveMic(value)

    fun setMicKicks(value: Boolean) = container.settings.setMicKicks(value)

    fun setSystemKicks(value: Boolean) = container.settings.setSystemKicks(value)

    fun setLiveSensitivity(value: Float) = container.settings.setLiveSensitivity(value)

    fun setBassCutoff(value: Int) = container.settings.setBassCutoff(value)

    fun setKickLow(value: Int) = container.settings.setKickLow(value)

    fun setAutoRecover(value: Boolean) = container.settings.setAutoRecover(value)

    fun setDrumAware(value: Boolean) = container.settings.setDrumAware(value)

    fun setAutoUpdate(value: Boolean) = container.settings.setAutoUpdate(value)

    fun reanalyzeAll() = container.library.reanalyzeAll()

    fun checkForUpdates() = container.updates.check()

    fun installUpdate() = container.updates.install()

    fun remove(track: Track) = container.library.remove(track)

    fun play(track: Track) {
        container.manualTaps.setRecording(false)
        val mediaController = controller ?: return
        val currentId = mediaController.currentMediaItem?.mediaId
        if (currentId == track.id) {
            if (mediaController.playbackState == Player.STATE_ENDED) mediaController.seekTo(0)
            mediaController.play()
            return
        }

        val library = entries.value
        val items = library.map { mediaItem(it.track) }
        val index = library.indexOfFirst { it.track.id == track.id }
        if (index >= 0 && items.size > 1) {
            mediaController.setMediaItems(items, index, 0L)
        } else {
            mediaController.setMediaItem(mediaItem(track))
        }
        mediaController.prepare()
        mediaController.play()
    }

    fun playAll() {
        val first = entries.value.firstOrNull {
            it.status == AnalysisStatus.Ready || it.status == AnalysisStatus.Failed
        } ?: entries.value.firstOrNull() ?: return
        play(first.track)
    }

    fun skipToNext() {
        val mediaController = controller ?: return
        if (mediaController.hasNextMediaItem()) mediaController.seekToNextMediaItem()
    }

    fun skipToPrevious() {
        val mediaController = controller ?: return
        if (mediaController.hasPreviousMediaItem()) {
            mediaController.seekToPreviousMediaItem()
        } else {
            mediaController.seekTo(0)
        }
    }

    private fun mediaItem(track: Track): MediaItem =
        MediaItem.Builder()
            .setUri(track.uri)
            .setMediaId(track.id)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).build())
            .build()

    fun togglePlayback() {
        val mediaController = controller ?: return
        if (mediaController.isPlaying) {
            mediaController.pause()
        } else {
            if (mediaController.playbackState == Player.STATE_ENDED) mediaController.seekTo(0)
            if (mediaController.currentMediaItem != null) mediaController.play()
        }
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs.coerceAtLeast(0))
        updateSnapshot()
    }

    fun setHapticsEnabled(value: Boolean) = container.settings.setEnabled(value)

    fun setBassGain(value: Float) = container.settings.setBassGain(value)

    fun setKickGain(value: Float) = container.settings.setKickGain(value)

    fun setKicksOnly(value: Boolean) = container.settings.setKicksOnly(value)

    fun setTimingOffset(value: Int) = container.settings.setTimingOffset(value)

    fun setTapLead(value: Int) = container.settings.setTapLead(value)

    fun setKickLength(value: Int) = container.settings.setKickLength(value)

    fun setKickDecay(value: Int) = container.settings.setKickDecay(value)

    fun startTapRecording() {
        val mediaController = controller ?: return
        if (!mediaController.isPlaying || mediaController.currentMediaItem == null) return
        container.manualTaps.setRecording(true)
    }

    fun stopTapRecording() = container.manualTaps.setRecording(false)

    fun recordManualTap() {
        val mediaController = controller ?: return
        if (!mediaController.isPlaying) return
        val id = mediaController.currentMediaItem?.mediaId ?: return
        val position = mediaController.currentPosition.coerceAtLeast(0)
        val duration = mediaController.duration
        val at = if (duration > 0) position.coerceAtMost(duration) else position
        container.manualTaps.add(id, at)
    }

    fun undoManualTap() {
        controller?.currentMediaItem?.mediaId?.let(container.manualTaps::undo)
    }

    fun clearManualTaps() {
        controller?.currentMediaItem?.mediaId?.let(container.manualTaps::clear)
    }

    fun addClip(lane: HapticLane, snapToGrid: Boolean = false, division: Int = 0) {
        val mediaController = controller ?: return
        val mediaId = mediaController.currentMediaItem?.mediaId ?: return
        val songDuration = mediaController.duration
        if (songDuration <= 0) return
        val pressedAt = mediaController.currentPosition
        viewModelScope.launch {
            // The button is touch-timed, so reuse the user's tap-lead
            // calibration; snap then removes whatever latency remains.
            val intended = (pressedAt - container.settings.tapLeadMs.value).coerceAtLeast(0)
            val grid = if (snapToGrid || division > 0) {
                withContext(Dispatchers.IO) {
                    container.cache.load(mediaId)
                        ?.beatGrid(container.projects.projectFor(mediaId).bpm)
                }
            } else {
                null
            }
            val start = (grid?.snap(intended) ?: intended)
                .coerceIn(0, (songDuration - MIN_CLIP_MS).coerceAtLeast(0))
            val duration = if (division > 0) {
                // A bar of repeating hits; drag the clip to make it longer.
                val barMs = grid?.sixteenthMs?.times(16)?.roundToLong() ?: SPAM_DEFAULT_MS
                minOf(barMs, songDuration - start)
            } else {
                val requested = if (lane == HapticLane.KICK) KICK_HIT_MS else DEFAULT_BASS_MS
                minOf(requested, songDuration - start)
            }
            if (duration < MIN_CLIP_MS) return@launch

            container.projects.add(
                mediaId,
                HapticClip(
                    id = UUID.randomUUID().toString(),
                    lane = lane,
                    startMs = start,
                    durationMs = duration,
                    intensity = 1f,
                    division = division,
                    fadeInMs = if (lane == HapticLane.BASS) 120L else 0L,
                    fadeOutMs = if (lane == HapticLane.BASS) 400L else 0L,
                ),
            )
        }
    }

    fun updateClip(clip: HapticClip) {
        controller?.currentMediaItem?.mediaId?.let { container.projects.update(it, clip) }
    }

    fun setBpm(bpm: Float?) {
        controller?.currentMediaItem?.mediaId?.let { container.projects.setBpm(it, bpm) }
    }

    fun setAutoKick(enabled: Boolean) {
        controller?.currentMediaItem?.mediaId?.let { container.projects.setAutoKick(it, enabled) }
    }

    fun setAutoBass(enabled: Boolean) {
        controller?.currentMediaItem?.mediaId?.let { container.projects.setAutoBass(it, enabled) }
    }

    /** Turns every analysed kick into a clip the editor can move or delete. */
    fun makeAutoKicksEditable() {
        val mediaId = controller?.currentMediaItem?.mediaId ?: return
        viewModelScope.launch {
            val clips = withContext(Dispatchers.IO) {
                val track = container.cache.load(mediaId) ?: return@withContext null
                val out = ArrayList<HapticClip>()
                var previous = 0
                for (i in track.kick.indices) {
                    val value = track.kick[i].toInt() and 0xFF
                    if (value > 0 && previous == 0) {
                        out.add(
                            HapticClip(
                                id = UUID.randomUUID().toString(),
                                lane = HapticLane.KICK,
                                startMs = i.toLong() * track.frameMs,
                                durationMs = KICK_HIT_MS,
                                intensity = 1f,
                            ),
                        )
                    }
                    previous = value
                }
                out
            } ?: return@launch
            if (clips.isNotEmpty()) container.projects.materializeAutoKicks(mediaId, clips)
        }
    }

    fun setSpeed(value: Float) {
        controller?.setPlaybackSpeed(value.coerceIn(0.25f, 1f))
        updateSnapshot()
    }

    fun setLoopStart() {
        val mediaController = controller ?: return
        val duration = mediaController.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: return
        val at = mediaController.currentPosition.coerceIn(0L, duration)
        val start = at.coerceAtMost((duration - MIN_LOOP_GAP_MS).coerceAtLeast(0L))
        val end = (_player.value.loopEndMs ?: (start + DEFAULT_LOOP_MS))
            .coerceAtLeast(start + MIN_LOOP_GAP_MS)
            .coerceAtMost(duration)
        if (end - start < MIN_LOOP_GAP_MS) return
        _player.value = _player.value.copy(loopStartMs = start, loopEndMs = end)
    }

    fun setLoopEnd() {
        val mediaController = controller ?: return
        val duration = mediaController.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: return
        val at = mediaController.currentPosition.coerceIn(0L, duration)
        val end = at.coerceAtLeast(MIN_LOOP_GAP_MS).coerceAtMost(duration)
        val start = (_player.value.loopStartMs ?: (end - DEFAULT_LOOP_MS))
            .coerceAtLeast(0L)
            .coerceAtMost(end - MIN_LOOP_GAP_MS)
        if (end - start < MIN_LOOP_GAP_MS) return
        _player.value = _player.value.copy(loopStartMs = start, loopEndMs = end)
    }

    /** FL-style ruler selection: both edges can be dragged freely. */
    fun setLoopRange(startMs: Long, endMs: Long) {
        val mediaController = controller ?: return
        val duration = mediaController.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: return
        val start = minOf(startMs, endMs).coerceIn(0L, duration)
        val end = maxOf(startMs, endMs).coerceIn(0L, duration)
        val fixedStart = start.coerceAtMost((end - MIN_LOOP_GAP_MS).coerceAtLeast(0L))
        val fixedEnd = end.coerceAtLeast(fixedStart + MIN_LOOP_GAP_MS).coerceAtMost(duration)
        if (fixedEnd - fixedStart < MIN_LOOP_GAP_MS) return
        _player.value = _player.value.copy(loopStartMs = fixedStart, loopEndMs = fixedEnd)
    }

    fun setLooping(enabled: Boolean) {
        val state = _player.value
        val mediaController = controller
        val duration = mediaController?.duration
            ?.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L
        var start = state.loopStartMs
        var end = state.loopEndMs
        if (enabled && (start == null || end == null)) {
            if (mediaController == null || duration < MIN_LOOP_GAP_MS) return
            val first = mediaController.currentPosition.coerceIn(0L, duration)
            start = first.coerceAtMost((duration - MIN_LOOP_GAP_MS).coerceAtLeast(0L))
            end = (start + DEFAULT_LOOP_MS).coerceAtMost(duration)
            if (end - start < MIN_LOOP_GAP_MS) {
                start = (end - DEFAULT_LOOP_MS).coerceAtLeast(0L)
            }
        }
        if (start == null || end == null || end <= start) return
        _player.value = state.copy(loopStartMs = start, loopEndMs = end, looping = enabled)
        if (!enabled) return
        val position = mediaController?.currentPosition ?: return
        if (position < start || position >= end) {
            mediaController.seekTo(start)
            updateSnapshot()
        }
    }

    suspend fun buildExport(): ExportFile? {
        val mediaController = controller ?: return null
        val item = mediaController.currentMediaItem ?: return null
        val mediaId = item.mediaId
        val title = item.mediaMetadata.title?.toString().orEmpty()
        return withContext(Dispatchers.IO) {
            val cached = container.cache.load(mediaId) ?: return@withContext null
            VibrationExporter.build(
                trackId = mediaId,
                title = title.ifBlank { "Audio track" },
                track = cached,
                project = container.projects.projectFor(mediaId),
                tapsMs = container.manualTaps.tapsFor(mediaId),
                bassGain = container.settings.bassGain.value,
                kickGain = container.settings.kickGain.value,
                kicksOnly = container.settings.kicksOnly.value,
                tapLeadMs = container.settings.tapLeadMs.value,
                timingOffsetMs = container.settings.timingOffsetMs.value,
                amplitudeControl = container.device.hasAmplitudeControl,
                kickLengthMs = container.settings.kickLengthMs.value,
                kickDecayPercent = container.settings.kickDecayPercent.value,
            )
        }
    }

    /**
     * Reads the editable inputs from an exported file and applies them to the
     * track that is currently loaded. Global gains are intentionally kept.
     */
    suspend fun importTimeline(uri: Uri): String {
        val mediaId = controller?.currentMediaItem?.mediaId
            ?: return "Open a track first"
        val text = withContext(Dispatchers.IO) {
            runCatching {
                getApplication<Application>().contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
            }.getOrNull()
        } ?: return "Could not read that file"
        val imported = VibrationImporter.parse(text)
            ?: return "Not a Haptic Bass vibration JSON"
        container.manualTaps.replace(mediaId, imported.tapsMs)
        container.projects.replace(mediaId, imported.project)
        return "Imported ${imported.tapsMs.size} taps and " +
            "${imported.project.clips.size} clips"
    }

    suspend fun loadBeatGrid(mediaId: String): BeatGrid? = withContext(Dispatchers.IO) {
        container.cache.load(mediaId)?.beatGrid(container.projects.projectFor(mediaId).bpm)
    }

    suspend fun loadVibrationEnvelope(mediaId: String): VibrationEnvelope? =
        withContext(Dispatchers.IO) {
            val cached = container.cache.load(mediaId) ?: return@withContext null
            val project = container.projects.projectFor(mediaId)
            val composed = TimelineComposer.compose(
                track = cached,
                project = project,
                tapsMs = container.manualTaps.tapsFor(mediaId),
                tapLeadMs = container.settings.tapLeadMs.value,
            )
            WaveformBuilder.envelope(
                track = cached,
                bassGain = if (container.settings.kicksOnly.value) {
                    0f
                } else {
                    container.settings.bassGain.value
                },
                kickGain = container.settings.kickGain.value,
                bassOverride = composed.bassOverride,
                kickOverride = composed.kickOverride,
                kickLengthMs = container.settings.kickLengthMs.value,
                kickDecayPercent = container.settings.kickDecayPercent.value,
            )
        }

    fun removeClip(clipId: String) {
        controller?.currentMediaItem?.mediaId?.let { container.projects.remove(it, clipId) }
    }

    fun clearProject() {
        controller?.currentMediaItem?.mediaId?.let(container.projects::clear)
    }

    fun pausePlayback() {
        controller?.pause()
    }

    suspend fun loadWaveform(mediaId: String): ByteArray? = withContext(Dispatchers.IO) {
        container.cache.load(mediaId)?.waveform
    }

    /** Raw analysed lanes for the editor ghosts, independent of gains and clips. */
    suspend fun loadAutoLanes(mediaId: String): AutoLanes? = withContext(Dispatchers.IO) {
        val cached = container.cache.load(mediaId) ?: return@withContext null
        val onsets = ArrayList<Int>()
        var previous = 0
        for (i in cached.kick.indices) {
            val value = cached.kick[i].toInt() and 0xFF
            if (value > 0 && previous == 0) onsets.add(i)
            previous = value
        }
        AutoLanes(cached.frameMs, cached.bass, onsets.toIntArray())
    }

    private fun connect() {
        if (controllerFuture != null) return
        val app = getApplication<Application>()
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val mediaController = future.get()
                    controller = mediaController
                    mediaController.addListener(listener)
                    updateSnapshot()
                    startPolling()
                } catch (t: Throwable) {
                    Log.w(TAG, "Could not connect to playback service", t)
                }
            },
            ContextCompat.getMainExecutor(app),
        )
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                val mediaController = controller
                if (mediaController != null) {
                    val state = _player.value
                    val start = state.loopStartMs
                    val end = state.loopEndMs
                    val loopReady = state.looping && start != null && end != null && end > start
                    if (mediaController.isPlaying) {
                        if (loopReady && mediaController.currentPosition >= end) {
                            if (container.manualTaps.recording.value) {
                                state.mediaId?.let {
                                    container.manualTaps.removeRange(
                                        it,
                                        start,
                                        mediaController.currentPosition,
                                    )
                                }
                            }
                            mediaController.seekTo(start)
                        }
                        updateSnapshot()
                    } else if (loopReady &&
                        mediaController.playbackState == Player.STATE_ENDED &&
                        mediaController.currentPosition >= end
                    ) {
                        mediaController.seekTo(start)
                        mediaController.play()
                    }
                }
                val polling = _player.value.looping && controller?.isPlaying == true
                delay(if (polling) LOOP_POLL_MS else POLL_MS)
            }
        }
    }

    private fun updateSnapshot() {
        val mediaController = controller ?: return
        val item = mediaController.currentMediaItem
        val duration = mediaController.duration
            .takeIf { it > 0 && it != C.TIME_UNSET }
            ?: 0L
        val previous = _player.value
        val sameItem = item?.mediaId == previous.mediaId
        _player.value = PlayerUiState(
            connected = true,
            mediaId = item?.mediaId,
            title = item?.mediaMetadata?.title?.toString().orEmpty(),
            isPlaying = mediaController.isPlaying,
            positionMs = mediaController.currentPosition.coerceAtLeast(0),
            durationMs = duration,
            ended = mediaController.playbackState == Player.STATE_ENDED,
            speed = mediaController.playbackParameters.speed,
            loopStartMs = if (sameItem) previous.loopStartMs else null,
            loopEndMs = if (sameItem) previous.loopEndMs else null,
            looping = sameItem && previous.looping,
            hasNext = mediaController.hasNextMediaItem(),
            hasPrevious = mediaController.hasPreviousMediaItem(),
        )
    }

    override fun onCleared() {
        pollJob?.cancel()
        val mediaController = controller
        if (mediaController != null) {
            mediaController.removeListener(listener)
            mediaController.release()
        } else {
            controllerFuture?.let { MediaController.releaseFuture(it) }
        }
        controller = null
        controllerFuture = null
        super.onCleared()
    }

    private companion object {
        const val TAG = "EnhancedBass"
        const val KICK_HIT_MS = 150L
        const val DEFAULT_BASS_MS = 4_000L

        /** Fallback bar length when the track has no usable tempo grid. */
        const val SPAM_DEFAULT_MS = 2_000L
        const val MIN_CLIP_MS = 150L
        const val MIN_LOOP_GAP_MS = 1_000L
        const val DEFAULT_LOOP_MS = 8_000L
        const val POLL_MS = 100L
        const val LOOP_POLL_MS = 40L
    }
}

fun List<LibraryEntry>.entryFor(mediaId: String?): LibraryEntry? =
    if (mediaId == null) null else firstOrNull { it.track.id == mediaId }
