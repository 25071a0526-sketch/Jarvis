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

    fun emit(event: WakeEvent) {
        _events.tryEmit(event)
    }

    fun setStatus(status: WakeStatus) {
        _status.value = status
    }
}
