package com.enhancedbass.app.haptics

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class HapticDevice(context: Context) {
    private val manager = context.getSystemService(VibratorManager::class.java)
    private val vibrator: Vibrator? =
        manager?.defaultVibrator ?: context.getSystemService(Vibrator::class.java)

    val hasVibrator: Boolean = vibrator?.hasVibrator() == true
    val hasAmplitudeControl: Boolean = vibrator?.hasAmplitudeControl() == true
    val vibratorIds: IntArray = manager?.vibratorIds ?: intArrayOf()

    private val _interactions = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    /** Every in-app touch: a system touch tick can cancel the media waveform. */
    val interactions: SharedFlow<Unit> = _interactions.asSharedFlow()

    init {
        Log.i(
            TAG,
            "vibrators=${vibratorIds.contentToString()} amplitude=$hasAmplitudeControl api=${Build.VERSION.SDK_INT}",
        )
    }

    fun vibrate(effect: VibrationEffect) {
        val v = vibrator ?: return
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(
                    effect,
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build(),
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "vibrate failed", t)
        }
    }

    fun cancel() {
        try {
            vibrator?.cancel()
        } catch (_: Throwable) {
        }
    }

    fun notifyInteraction() {
        _interactions.tryEmit(Unit)
    }

    fun testPulse() {
        val effect = if (hasAmplitudeControl) {
            VibrationEffect.createWaveform(
                longArrayOf(0, 70, 90, 70, 90, 70, 250),
                intArrayOf(0, 220, 0, 255, 0, 180, 0),
                -1,
            )
        } else {
            VibrationEffect.createWaveform(
                longArrayOf(0, 70, 90, 70, 90, 70, 250),
                -1,
            )
        }
        vibrate(effect)
    }

    companion object {
        const val TAG = "EnhancedBass"
    }
}
