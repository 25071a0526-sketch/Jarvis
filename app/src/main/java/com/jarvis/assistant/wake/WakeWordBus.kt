package com.jarvis.assistant.wake

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class WakeEvent(val name: String)

enum class WakeStatus {
    Stopped,
    Active,
    Paused,
    KilledBySystem,
    Error
}

object WakeWordBus {
    private val _events = MutableSharedFlow<WakeEvent>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<WakeEvent> = _events.asSharedFlow()

    private val _status = MutableStateFlow(WakeStatus.Stopped)
    val status: StateFlow<WakeStatus> = _status.asStateFlow()

    private val _statusReason = MutableStateFlow("Tap switch to enable")
    val statusReason: StateFlow<String> = _statusReason.asStateFlow()

    fun emit(event: WakeEvent) {
        _events.tryEmit(event)
    }

    fun setStatus(status: WakeStatus, reason: String? = null) {
        _status.value = status
        _statusReason.value = reason ?: when (status) {
            WakeStatus.Active -> "Listening in background"
            WakeStatus.Paused -> "Paused during active session"
            WakeStatus.Stopped -> "Wake listener off"
            WakeStatus.KilledBySystem -> "Killed by system — allow background activity & lock in Recents"
            WakeStatus.Error -> "Wake engine unavailable"
        }
    }
}
