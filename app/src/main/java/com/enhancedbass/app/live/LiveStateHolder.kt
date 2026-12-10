package com.enhancedbass.app.live

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LiveStatus { Stopped, Starting, Waiting, Running, Error }

/**
 * Shared between [LiveHapticsService] and the UI. The service writes from its
 * audio thread; StateFlow handles the cross-thread visibility.
 */
class LiveStateHolder {
    private val _status = MutableStateFlow(LiveStatus.Stopped)
    val status: StateFlow<LiveStatus> = _status.asStateFlow()

    private val _level = MutableStateFlow(0)
    val level: StateFlow<Int> = _level.asStateFlow()

    private val _kicks = MutableStateFlow(0)
    val kicks: StateFlow<Int> = _kicks.asStateFlow()

    private val _message = MutableStateFlow("")
    val message: StateFlow<String> = _message.asStateFlow()

    fun setStatus(status: LiveStatus) {
        _status.value = status
    }

    fun setLevel(value: Int) {
        _level.value = value.coerceIn(0, 100)
    }

    fun addKick() {
        _kicks.value = _kicks.value + 1
    }

    fun fail(message: String) {
        _message.value = message
        _status.value = LiveStatus.Error
    }

    fun reset() {
        _status.value = LiveStatus.Stopped
        _level.value = 0
        _kicks.value = 0
        _message.value = ""
    }
}
