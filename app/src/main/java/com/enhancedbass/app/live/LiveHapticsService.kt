package com.enhancedbass.app.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.enhancedbass.app.EnhancedBassApp
import com.enhancedbass.app.MainActivity
import com.enhancedbass.app.R
import com.enhancedbass.app.analysis.Biquad
import com.enhancedbass.app.haptics.HapticDevice
import com.enhancedbass.app.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Captures the phone's playback mix (browsers, YouTube, ...) with
 * MediaProjection, or the microphone for apps that block playback capture
 * (SoundCloud), and turns it into haptics in real time.
 *
 * Android has no API to read another app's stream ahead of playback, so this is
 * a live follower: the rolling level reference survives pauses and track
 * changes, which keeps the next song calibrated instead of re-learning from
 * silence.
 */
class LiveHapticsService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var settings: SettingsRepository
    private lateinit var device: HapticDevice
    private lateinit var holder: LiveStateHolder

    private var projection: MediaProjection? = null
    private var captureJob: Job? = null

    @Volatile
    private var stopping = false

    private var audioRecord: AudioRecord? = null

    @Volatile
    private var lastAmp = 0
    private val delayRing = IntArray(MAX_DELAY_BLOCKS + 1)
    private var delayWrite = 0
    private var delayCount = 0

    override fun onCreate() {
        super.onCreate()
        val container = (application as EnhancedBassApp).container
        settings = container.settings
        device = container.device
        holder = container.live
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopLive()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                if (captureJob?.isActive == true) return START_NOT_STICKY
                startLive(intent)
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startLive(intent: Intent) {
        val mic = intent.getStringExtra(EXTRA_SOURCE) == SOURCE_MIC
        if (mic &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            fail("Microphone permission is required")
            return
        }
        holder.reset()
        holder.setStatus(LiveStatus.Starting)
        // Allow a new session in a service instance that has not been destroyed
        // yet, and drop any delayed chunks from the previous one.
        stopping = false
        delayRing.fill(0)
        delayWrite = 0
        delayCount = 0
        lastAmp = 0
        startForeground(
            NOTIF_ID,
            buildNotification(
                if (mic) "Listening through the microphone" else "Listening to other apps",
            ),
            if (mic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            },
        )

        val kickDetection = if (mic) {
            settings.micKicks.value
        } else {
            settings.systemKicks.value
        }
        if (mic) {
            captureJob = scope.launch(Dispatchers.IO) { captureLoop(null, kickDetection) }
            return
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data = if (android.os.Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (data == null) {
            fail("Capture permission was not returned")
            return
        }

        val manager = getSystemService(MediaProjectionManager::class.java)
        val mediaProjection = try {
            manager.getMediaProjection(resultCode, data)
        } catch (t: Throwable) {
            fail("Could not start capture: ${t.message ?: "permission expired"}")
            return
        }
        if (mediaProjection == null) {
            fail("Could not start capture")
            return
        }
        projection = mediaProjection
        mediaProjection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    // Ignore a callback from a session that was already replaced.
                    if (projection === mediaProjection) stopLive()
                }
            },
            Handler(Looper.getMainLooper()),
        )

        captureJob = scope.launch(Dispatchers.IO) {
            captureLoop(mediaProjection, kickDetection)
        }
    }

    private suspend fun captureLoop(
        mediaProjection: MediaProjection?,
        kickDetection: Boolean,
    ) {
        val record = try {
            openRecord(mediaProjection)
        } catch (t: Throwable) {
            fail(
                if (mediaProjection == null) {
                    "Microphone is not available: ${t.message ?: "blocked"}"
                } else {
                    "Playback capture is not available: ${t.message ?: "blocked"}"
                },
            )
            return
        }
        if (record == null) {
            fail("Could not create the audio capture")
            return
        }
        audioRecord = record

        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                fail("Audio capture did not start")
                return
            }
            holder.setStatus(LiveStatus.Waiting)

            val bassCutoff = settings.bassCutoffHz.value.toDouble()
            val kickLow = settings.kickLowHz.value.toDouble()
            val lowA = Biquad.lowPass(SAMPLE_RATE, bassCutoff)
            val lowB = Biquad.lowPass(SAMPLE_RATE, bassCutoff)
            val bandHigh = Biquad.highPass(SAMPLE_RATE, kickLow)
            val bandLow = Biquad.lowPass(
                SAMPLE_RATE,
                (kickLow * 2.8).coerceAtMost(500.0),
            )
            val analyzer = LiveAnalyzer(
                frameMs = FRAME_MS,
                sensitivity = settings.liveSensitivity.value,
                kickDetection = kickDetection,
            )
            val samplesPerFrame = SAMPLE_RATE * FRAME_MS / 1_000
            val buffer = ShortArray(SAMPLE_RATE * READ_MS / 1_000 * 2)

            var frameSamples = 0
            var framePeak = 0.0
            var bandPeak = 0.0
            var blockFrames = 0
            var blockAmp = 0
            var audibleAt = SystemClock.elapsedRealtime()
            var statusAt = SystemClock.elapsedRealtime()

            while (!stopping && currentCoroutineContext().isActive) {
                val shorts = record.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                if (shorts < 0) {
                    if (!stopping) fail("Audio capture stopped ($shorts)")
                    return
                }
                var i = 0
                while (i + 1 < shorts) {
                    val mono = (buffer[i] + buffer[i + 1]) / 65_536.0
                    i += 2

                    val low = lowB.process(lowA.process(mono))
                    val lowPeak = abs(low)
                    if (lowPeak > framePeak) framePeak = lowPeak

                    val band = bandLow.process(bandHigh.process(mono))
                    val bandValue = abs(band)
                    if (bandValue > bandPeak) bandPeak = bandValue

                    frameSamples++
                    if (frameSamples < samplesPerFrame) continue
                    frameSamples = 0

                    val frame = analyzer.push(
                        framePeak.toFloat(),
                        bandPeak.toFloat(),
                        settings.kickLengthMs.value,
                        settings.kickDecayPercent.value,
                    )
                    framePeak = 0.0
                    bandPeak = 0.0
                    if (frame == null) continue

                    if (frame.onset) holder.addKick()
                    val bassGain = if (settings.kicksOnly.value) 0f else settings.bassGain.value
                    val amp = quantize(
                        (max(frame.bass * bassGain, frame.kick * settings.kickGain.value) * 255f)
                            .roundToInt(),
                    )
                    if (amp > blockAmp) blockAmp = amp
                    blockFrames++
                    if (blockFrames < 2) continue
                    blockFrames = 0
                    emitBlock(blockAmp)
                    if (blockAmp > 8) audibleAt = SystemClock.elapsedRealtime()
                    blockAmp = 0

                    val now = SystemClock.elapsedRealtime()
                    if (now - statusAt >= LEVEL_MS) {
                        statusAt = now
                        holder.setLevel(lastAmp * 100 / 255)
                        if (now - audibleAt > SILENCE_MS) {
                            holder.setStatus(LiveStatus.Waiting)
                        } else {
                            holder.setStatus(LiveStatus.Running)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            if (!stopping) fail("Capture stopped: ${t.message ?: "audio error"}")
        } finally {
            if (audioRecord === record) audioRecord = null
            runCatching { record.stop() }
            record.release()
        }
    }

    private fun openRecord(mediaProjection: MediaProjection?): AudioRecord? {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()
        val minBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBytes <= 0) return null
        val bufferBytes = max(minBytes, SAMPLE_RATE / 5 * 2 * 2)
        if (mediaProjection != null) {
            val config = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val record = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setAudioPlaybackCaptureConfig(config)
                .build()
            if (record.state == AudioRecord.STATE_INITIALIZED) return record
            record.release()
            return null
        }

        // UNPROCESSED avoids the OEM voice-processing chain that can pause
        // other media on some phones; fall back to the plain microphone.
        for (source in MIC_SOURCES) {
            val record = try {
                AudioRecord.Builder()
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(bufferBytes)
                    .setAudioSource(source)
                    .build()
            } catch (t: Throwable) {
                Log.w(TAG, "Microphone source $source unavailable", t)
                null
            }
            if (record != null && record.state == AudioRecord.STATE_INITIALIZED) return record
            record?.release()
        }
        return null
    }

    /** One 20 ms step, with the user's live sync delay applied. */
    private fun emitBlock(amp: Int) {
        // Advance the delay line even while haptics are off, so re-enabling does
        // not replay a chunk captured before the switch was flipped.
        delayRing[delayWrite] = amp
        delayWrite = (delayWrite + 1) % delayRing.size
        delayCount = (delayCount + 1).coerceAtMost(delayRing.size)
        val blocks = (settings.liveDelayMs.value / BLOCK_MS.toFloat())
            .roundToInt()
            .coerceIn(0, MAX_DELAY_BLOCKS)
        if (delayCount <= blocks) return
        val delayed = delayRing[(delayWrite - blocks - 1 + delayRing.size) % delayRing.size]

        if (!settings.enabled.value) {
            if (lastAmp != 0) {
                device.cancel()
                lastAmp = 0
            }
            return
        }
        if (delayed <= 0) {
            if (lastAmp != 0) {
                device.cancel()
                lastAmp = 0
            }
            return
        }

        val effect = if (device.hasAmplitudeControl) {
            VibrationEffect.createWaveform(longArrayOf(EFFECT_MS), intArrayOf(delayed), -1)
        } else if (delayed >= 32) {
            VibrationEffect.createOneShot(EFFECT_MS, VibrationEffect.DEFAULT_AMPLITUDE)
        } else {
            null
        }
        // Resubmitting replaces the previous step; the extra 4 ms hides the
        // binder/start cost so the motor does not pulse at 50 Hz.
        device.cancel()
        if (effect != null) {
            device.vibrate(effect)
            lastAmp = delayed
        } else {
            lastAmp = 0
        }
    }

    private fun quantize(amplitude: Int): Int = when {
        amplitude <= 0 -> 0
        amplitude < 8 -> 8
        else -> (amplitude / 8) * 8
    }

    private fun stopLive() {
        if (stopping) return
        stopping = true
        captureJob?.cancel()
        runCatching { audioRecord?.stop() }
        val mediaProjection = projection
        projection = null
        runCatching { mediaProjection?.stop() }
        device.cancel()
        lastAmp = 0
        holder.reset()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun fail(message: String) {
        Log.w(TAG, message)
        holder.fail(message)
        stopping = true
        captureJob?.cancel()
        runCatching { audioRecord?.stop() }
        val mediaProjection = projection
        projection = null
        runCatching { mediaProjection?.stop() }
        device.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopLive()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Live haptics",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Haptics for audio played in other apps"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, LiveHapticsService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_live)
            .setContentTitle("Haptic Bass live")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val TAG = "HapticBass"
        private const val CHANNEL_ID = "live_haptics"
        private const val NOTIF_ID = 2
        private const val ACTION_START = "com.enhancedbass.app.action.LIVE_START"
        private const val ACTION_STOP = "com.enhancedbass.app.action.LIVE_STOP"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"
        private const val EXTRA_SOURCE = "source"
        private const val SOURCE_MIC = "mic"

        private val MIC_SOURCES = intArrayOf(
            MediaRecorder.AudioSource.UNPROCESSED,
            MediaRecorder.AudioSource.MIC,
        )

        private const val SAMPLE_RATE = 48_000
        private const val FRAME_MS = 10
        private const val READ_MS = 20
        private const val BLOCK_MS = 20L
        private const val EFFECT_MS = 24L
        private const val LEVEL_MS = 100L
        private const val SILENCE_MS = 3_000L
        private const val MAX_DELAY_BLOCKS = 10

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, LiveHapticsService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }

        fun startMic(context: Context) {
            val intent = Intent(context, LiveHapticsService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_SOURCE, SOURCE_MIC)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, LiveHapticsService::class.java).setAction(ACTION_STOP),
            )
        }
    }
}
