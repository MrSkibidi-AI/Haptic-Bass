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

    private val _micKicks = MutableStateFlow(prefs.getBoolean(KEY_MIC_KICKS, false))
    val micKicks: StateFlow<Boolean> = _micKicks.asStateFlow()

    private val _systemKicks = MutableStateFlow(prefs.getBoolean(KEY_SYSTEM_KICKS, false))
    val systemKicks: StateFlow<Boolean> = _systemKicks.asStateFlow()

    private val _liveSensitivity = MutableStateFlow(
        prefs.getFloat(KEY_LIVE_SENSITIVITY, 0.5f).coerceIn(0f, 1f),
    )
    val liveSensitivity: StateFlow<Float> = _liveSensitivity.asStateFlow()

    private val _bassCutoffHz = MutableStateFlow(
        prefs.getInt(KEY_BASS_CUTOFF, 120).coerceIn(60, 160),
    )
    val bassCutoffHz: StateFlow<Int> = _bassCutoffHz.asStateFlow()

    private val _kickLowHz = MutableStateFlow(
        prefs.getInt(KEY_KICK_LOW, 90).coerceIn(60, 150),
    )
    val kickLowHz: StateFlow<Int> = _kickLowHz.asStateFlow()

    private val _autoRecover = MutableStateFlow(prefs.getBoolean(KEY_AUTO_RECOVER, true))
    val autoRecover: StateFlow<Boolean> = _autoRecover.asStateFlow()

    private val _drumAware = MutableStateFlow(prefs.getBoolean(KEY_DRUM_AWARE, false))
    val drumAware: StateFlow<Boolean> = _drumAware.asStateFlow()

    private val _autoUpdate = MutableStateFlow(prefs.getBoolean(KEY_AUTO_UPDATE, true))
    val autoUpdate: StateFlow<Boolean> = _autoUpdate.asStateFlow()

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

    fun setMicKicks(value: Boolean) {
        _micKicks.value = value
        prefs.edit().putBoolean(KEY_MIC_KICKS, value).apply()
    }

    fun setSystemKicks(value: Boolean) {
        _systemKicks.value = value
        prefs.edit().putBoolean(KEY_SYSTEM_KICKS, value).apply()
    }

    fun setLiveSensitivity(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        _liveSensitivity.value = clamped
        prefs.edit().putFloat(KEY_LIVE_SENSITIVITY, clamped).apply()
    }

    fun setBassCutoff(value: Int) {
        val clamped = value.coerceIn(60, 160)
        _bassCutoffHz.value = clamped
        prefs.edit().putInt(KEY_BASS_CUTOFF, clamped).apply()
    }

    fun setKickLow(value: Int) {
        val clamped = value.coerceIn(60, 150)
        _kickLowHz.value = clamped
        prefs.edit().putInt(KEY_KICK_LOW, clamped).apply()
    }

    fun setAutoRecover(value: Boolean) {
        _autoRecover.value = value
        prefs.edit().putBoolean(KEY_AUTO_RECOVER, value).apply()
    }

    fun setDrumAware(value: Boolean) {
        _drumAware.value = value
        prefs.edit().putBoolean(KEY_DRUM_AWARE, value).apply()
    }

    fun setAutoUpdate(value: Boolean) {
        _autoUpdate.value = value
        prefs.edit().putBoolean(KEY_AUTO_UPDATE, value).apply()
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
        const val KEY_MIC_KICKS = "mic_kicks"
        const val KEY_SYSTEM_KICKS = "system_kicks"
        const val KEY_LIVE_SENSITIVITY = "live_sensitivity"
        const val KEY_BASS_CUTOFF = "bass_cutoff_hz"
        const val KEY_KICK_LOW = "kick_low_hz"
        const val KEY_AUTO_RECOVER = "auto_recover"
        const val KEY_DRUM_AWARE = "drum_aware"
        const val KEY_AUTO_UPDATE = "auto_update"
    }
}
