package com.jarvis.assistant.session

sealed interface SessionState {
    data object Idle : SessionState
    data object Listening : SessionState
    data object Transcribing : SessionState
    data object Thinking : SessionState
    data object Confirming : SessionState
    data object Acting : SessionState
    data object Speaking : SessionState
    data class Error(val message: String) : SessionState
}

enum class SessionTrigger {
    PushToTalk,
    WakeWord
}

sealed interface SessionEffect {
    data object MoveAppToBack : SessionEffect
    data object FinishLaunchedUi : SessionEffect
}

data class SessionTimeouts(
    val noSpeechMs: Long = 5000,
    val followUpMs: Long = 5000,
    val trailingSilenceMs: Long = 1200,
    val maxUtteranceMs: Long = 15000,
    val transcribeMs: Long = 6000,
    val thinkMs: Long = 30000,
    val confirmMs: Long = 4000,
    val actMs: Long = 8000
)
