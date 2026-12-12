package com.enhancedbass.app.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.enhancedbass.app.data.HapticCache
import com.enhancedbass.app.data.HapticProjectStore
import com.enhancedbass.app.data.ManualTapStore
import com.enhancedbass.app.haptics.HapticDevice
import com.enhancedbass.app.haptics.TimelineComposer
import com.enhancedbass.app.haptics.WaveformBuilder
import com.enhancedbass.app.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

class HapticsController(
    private val context: Context,
    private val player: Player,
    private val cache: HapticCache,
    private val manualTaps: ManualTapStore,
    private val projects: HapticProjectStore,
    private val device: HapticDevice,
    private val settings: SettingsRepository,
    private val visibility: PlaybackVisibility,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    private var enabled = settings.enabled.value
    private var bassGain = settings.bassGain.value
    private var kickGain = settings.kickGain.value
    private var kicksOnly = settings.kicksOnly.value
    private var offsetMs = settings.timingOffsetMs.value
    private var tapLeadMs = settings.tapLeadMs.value
    private var kickLengthMs = settings.kickLengthMs.value
    private var kickDecayPercent = settings.kickDecayPercent.value
    private var autoRecover = settings.autoRecover.value
    private var appVisible = visibility.visible.value
    private var syncJob: Job? = null

    // Predict the build cost; the first build has no measured history.
    private var lastBuildMs = 10L
    private var lastResubmitAt = 0L
    private var lastResyncAt = 0L

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) resync(START_SETTLE_MS) else stopHaptics()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            resync(START_SETTLE_MS)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            resync(SEEK_SETTLE_MS)
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            resync(SPEED_SETTLE_MS)
        }
    }

    private val cancelReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF,
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT,
                -> resync(SCREEN_SETTLE_MS)

                VOLUME_CHANGED_ACTION -> {
                    // The volume panel's own tick is a TOUCH vibration and the
                    // vibrator is single-client, so it kills ours. Re-send it
                    // once the panel's haptics have settled.
                    resync(VOLUME_SETTLE_MS)
                }
            }
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            resync(ROUTE_SETTLE_MS)
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            resync(ROUTE_SETTLE_MS)
        }
    }

    init {
        player.addListener(playerListener)
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(VOLUME_CHANGED_ACTION)
        }
        appContext.registerReceiver(
            cancelReceiver,
            filter,
            Context.RECEIVER_NOT_EXPORTED,
        )
        audioManager?.registerAudioDeviceCallback(deviceCallback, null)

        scope.launch {
            settings.enabled.collect { value ->
                enabled = value
                if (!value) stopHaptics() else resync(SETTINGS_SETTLE_MS)
            }
        }
        scope.launch {
            settings.bassGain.drop(1).collect { value ->
                bassGain = value
                resync(SETTINGS_SETTLE_MS)
            }
        }
        scope.launch {
            settings.kickGain.drop(1).collect { value ->
                kickGain = value
                resync(SETTINGS_SETTLE_MS)
            }
        }
        scope.launch {
            settings.kicksOnly.drop(1).collect { value ->
                kicksOnly = value
                resync(SETTINGS_SETTLE_MS)
            }
        }
        scope.launch {
            settings.timingOffsetMs.drop(1).collect { value ->
                offsetMs = value
                resync(SETTINGS_SETTLE_MS)
            }
        }
        scope.launch {
            settings.tapLeadMs.drop(1).collect { value ->
                tapLeadMs = value
                resync(SETTINGS_SETTLE_MS)
            }
        }
        scope.launch {
            settings.kickLengthMs.drop(1).collect { value ->
                kickLengthMs = value
                resync(SETTINGS_SETTLE_MS)
            }
        }
        scope.launch {
            settings.kickDecayPercent.drop(1).collect { value ->
                kickDecayPercent = value
                resync(SETTINGS_SETTLE_MS)
            }
        }
        scope.launch {
            settings.autoRecover.drop(1).collect { autoRecover = it }
        }
        scope.launch {
            visibility.visible.collect { visible ->
                appVisible = visible
                if (!visible) {
                    stopHaptics()
                } else if (enabled && player.isPlaying) {
                    resync(APP_RETURN_SETTLE_MS)
                }
            }
        }
        scope.launch {
            // A touch tick from the system or an OEM overlay cancels the
            // single-client motor. Put our waveform back as soon as the touch
            // settles instead of leaving the rest of the song silent.
            device.interactions.collect {
                if (enabled &&
                    appVisible &&
                    player.isPlaying &&
                    !manualTaps.recording.value &&
                    SystemClock.elapsedRealtime() - lastResyncAt >= TOUCH_RESYNC_GAP_MS
                ) {
                    resync(TOUCH_SETTLE_MS)
                }
            }
        }
        scope.launch {
            // Some OEMs silently stop a long waveform (battery saver, another
            // app's haptic, a privacy toggle). Re-send it from the playhead.
            while (true) {
                delay(RECOVER_MS)
                if (autoRecover &&
                    enabled &&
                    appVisible &&
                    device.hasVibrator &&
                    player.isPlaying &&
                    !manualTaps.recording.value &&
                    SystemClock.elapsedRealtime() - lastResubmitAt >= RECOVER_MS
                ) {
                    resync(0)
                }
            }
        }
        scope.launch {
            manualTaps.version.drop(1).collect {
                // While the user is tapping, keep the current waveform running.
                if (!manualTaps.recording.value) resync(SETTINGS_SETTLE_MS)
            }
        }
        scope.launch {
            projects.version.drop(1).collect {
                resync(SETTINGS_SETTLE_MS)
            }
        }
    }

    private fun stopHaptics() {
        syncJob?.cancel()
        device.cancel()
    }

    /**
     * Cancels the running waveform and re-sends it from the playhead after
     * [delayMs]. The audio pipeline restarts on play, seek, route and volume
     * changes; submitting immediately would start the haptics earlier than the
     * sound and leave that offset for the rest of the track.
     */
    private fun resync(delayMs: Long) {
        stopHaptics()
        lastResyncAt = SystemClock.elapsedRealtime()
        syncJob = scope.launch {
            delay(delayMs)
            resubmit()
        }
    }

    private fun resubmit() {
        device.cancel()
        if (!enabled || !appVisible || !device.hasVibrator || !player.isPlaying) return

        val mediaId = player.currentMediaItem?.mediaId ?: return
        val cached = cache.load(mediaId) ?: return
        val recordedTaps = if (manualTaps.recording.value) {
            LongArray(0)
        } else {
            manualTaps.tapsFor(mediaId)
        }
        val project = projects.projectFor(mediaId)
        val clips = project.clips
        val speed = player.playbackParameters.speed
        val composed = TimelineComposer.compose(cached, project, recordedTaps, tapLeadMs)
        // currentPosition is the AudioTrack presentation clock, already the
        // sound at the speaker. Advance by the vibrator start delay and the
        // build time; subtracting the mixer latency would double-count it.
        // Both delays are real time, so scale them into media time.
        val positionMs = player.currentPosition
        val leadMs = ((VIBRATOR_START_MS + lastBuildMs) * speed).roundToLong()
        val fromMs = positionMs + offsetMs + leadMs
        val startedAt = SystemClock.elapsedRealtime()
        lastResubmitAt = startedAt
        val built = WaveformBuilder.build(
            track = cached,
            fromMs = fromMs,
            bassGain = if (kicksOnly) 0f else bassGain,
            kickGain = kickGain,
            hasAmplitudeControl = device.hasAmplitudeControl,
            bassOverride = composed.bassOverride,
            kickOverride = composed.kickOverride,
            speed = speed,
            kickLengthMs = kickLengthMs,
            kickDecayPercent = kickDecayPercent,
        ) ?: return
        lastBuildMs = SystemClock.elapsedRealtime() - startedAt

        device.vibrate(built.effect)
        Log.i(
            TAG,
            "Haptics media=$mediaId pos=${positionMs}ms from=${fromMs}ms lead=${leadMs}ms " +
                "build=${lastBuildMs}ms duration=${built.durationMs}ms " +
                "segments=${built.segmentCount} " +
                "bass=${if (kicksOnly) 0f else bassGain} kick=$kickGain kicksOnly=$kicksOnly " +
                "kickLen=$kickLengthMs kickDecay=$kickDecayPercent " +
                "speed=$speed autoKick=${project.autoKick} autoBass=${project.autoBass} " +
                "manual=${recordedTaps.size} clips=${clips.size}",
        )
    }

    fun release() {
        player.removeListener(playerListener)
        try {
            appContext.unregisterReceiver(cancelReceiver)
        } catch (_: Throwable) {
        }
        try {
            audioManager?.unregisterAudioDeviceCallback(deviceCallback)
        } catch (_: Throwable) {
        }
        stopHaptics()
        scope.cancel()
    }

    private companion object {
        const val TAG = "EnhancedBass"

        /** Request -> driver start, median from dumpsys vibrator_manager (1-3 ms). */
        const val VIBRATOR_START_MS = 2L

        /** Volume changes are broadcast with this hidden system action. */
        const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"

        const val START_SETTLE_MS = 150L
        const val SEEK_SETTLE_MS = 150L
        const val SCREEN_SETTLE_MS = 200L
        const val VOLUME_SETTLE_MS = 250L
        const val ROUTE_SETTLE_MS = 300L
        const val SPEED_SETTLE_MS = 100L
        const val SETTINGS_SETTLE_MS = 150L
        const val TOUCH_SETTLE_MS = 60L
        const val TOUCH_RESYNC_GAP_MS = 250L
        const val APP_RETURN_SETTLE_MS = 150L
        const val RECOVER_MS = 20_000L
    }
}
