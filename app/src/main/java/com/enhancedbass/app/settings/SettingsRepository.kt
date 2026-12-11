package com.enhancedbass.app.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("enhanced_bass_settings", Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _bassGain = MutableStateFlow(prefs.getFloat(KEY_BASS_GAIN, 0.35f).coerceIn(0f, 1f))
    val bassGain: StateFlow<Float> = _bassGain.asStateFlow()

    private val _kickGain = MutableStateFlow(prefs.getFloat(KEY_KICK_GAIN, 1f).coerceIn(0f, 1f))
    val kickGain: StateFlow<Float> = _kickGain.asStateFlow()

    private val _kicksOnly = MutableStateFlow(prefs.getBoolean(KEY_KICKS_ONLY, false))
    val kicksOnly: StateFlow<Boolean> = _kicksOnly.asStateFlow()

    private val _timingOffsetMs = MutableStateFlow(prefs.getInt(KEY_OFFSET, 0).coerceIn(-300, 300))
    val timingOffsetMs: StateFlow<Int> = _timingOffsetMs.asStateFlow()

    private val _tapLeadMs = MutableStateFlow(prefs.getInt(KEY_TAP_LEAD, 60).coerceIn(0, 250))
    val tapLeadMs: StateFlow<Int> = _tapLeadMs.asStateFlow()

    private val _kickLengthMs = MutableStateFlow(
        prefs.getInt(KEY_KICK_LENGTH, 20).coerceIn(20, 80),
    )
    val kickLengthMs: StateFlow<Int> = _kickLengthMs.asStateFlow()

    private val _kickDecayPercent = MutableStateFlow(
        prefs.getInt(KEY_KICK_DECAY, 60).coerceIn(0, 100),
    )
    val kickDecayPercent: StateFlow<Int> = _kickDecayPercent.asStateFlow()

    private val _liveDelayMs = MutableStateFlow(
        prefs.getInt(KEY_LIVE_DELAY, 0).coerceIn(0, 200),
    )
    val liveDelayMs: StateFlow<Int> = _liveDelayMs.asStateFlow()

    private val _liveMic = MutableStateFlow(prefs.getBoolean(KEY_LIVE_MIC, false))
    val liveMic: StateFlow<Boolean> = _liveMic.asStateFlow()

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
    }

    fun setBassGain(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        _bassGain.value = clamped
        prefs.edit().putFloat(KEY_BASS_GAIN, clamped).apply()
    }

    fun setKickGain(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        _kickGain.value = clamped
        prefs.edit().putFloat(KEY_KICK_GAIN, clamped).apply()
    }

    fun setKicksOnly(value: Boolean) {
        _kicksOnly.value = value
        prefs.edit().putBoolean(KEY_KICKS_ONLY, value).apply()
    }

    fun setTimingOffset(value: Int) {
        val clamped = value.coerceIn(-300, 300)
        _timingOffsetMs.value = clamped
        prefs.edit().putInt(KEY_OFFSET, clamped).apply()
    }

    fun setTapLead(value: Int) {
        val clamped = value.coerceIn(0, 250)
        _tapLeadMs.value = clamped
        prefs.edit().putInt(KEY_TAP_LEAD, clamped).apply()
    }

    fun setKickLength(value: Int) {
        val clamped = value.coerceIn(20, 80)
        _kickLengthMs.value = clamped
        prefs.edit().putInt(KEY_KICK_LENGTH, clamped).apply()
    }

    fun setKickDecay(value: Int) {
        val clamped = value.coerceIn(0, 100)
        _kickDecayPercent.value = clamped
        prefs.edit().putInt(KEY_KICK_DECAY, clamped).apply()
    }

    fun setLiveDelay(value: Int) {
        val clamped = value.coerceIn(0, 200)
        _liveDelayMs.value = clamped
        prefs.edit().putInt(KEY_LIVE_DELAY, clamped).apply()
    }

    fun setLiveMic(value: Boolean) {
        _liveMic.value = value
        prefs.edit().putBoolean(KEY_LIVE_MIC, value).apply()
    }

    private companion object {
        const val KEY_ENABLED = "haptics_enabled"
        const val KEY_BASS_GAIN = "haptics_bass_gain"
        const val KEY_KICK_GAIN = "haptics_kick_gain"
        const val KEY_KICKS_ONLY = "haptics_kicks_only"
        const val KEY_OFFSET = "timing_offset_ms"
        const val KEY_TAP_LEAD = "tap_lead_ms"
        const val KEY_KICK_LENGTH = "kick_length_ms"
        const val KEY_KICK_DECAY = "kick_decay_percent"
        const val KEY_LIVE_DELAY = "live_delay_ms"
        const val KEY_LIVE_MIC = "live_mic"
    }
}
