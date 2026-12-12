package com.enhancedbass.app.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether haptics should follow playback right now. The activity keeps this
 * true while the screen is off, but clears it when the user leaves the app.
 */
class PlaybackVisibility {
    private val _visible = MutableStateFlow(true)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    fun setVisible(value: Boolean) {
        _visible.value = value
    }
}
