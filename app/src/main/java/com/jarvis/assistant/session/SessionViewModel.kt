package com.jarvis.assistant.session

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.jarvis.assistant.JarvisApp
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

class SessionViewModel(app: Application) : AndroidViewModel(app) {
    private val orchestrator: SessionOrchestrator =
        (app as JarvisApp).graph.orchestrator

    val state: StateFlow<SessionState> = orchestrator.state
    val liveTranscript: StateFlow<String> = orchestrator.liveTranscript
    val lastReply: StateFlow<String> = orchestrator.lastReply
    val amplitude: StateFlow<Float> = orchestrator.amplitude
    val chatBubbles: StateFlow<List<SessionChatBubble>> = orchestrator.chatBubbles
    val timeline: StateFlow<List<TimelineStep>> = orchestrator.timeline
    val effects: SharedFlow<SessionEffect> = orchestrator.effects

    fun onPushToTalk() {
        if (state.value is SessionState.Idle) {
            orchestrator.startSession(SessionTrigger.PushToTalk)
        } else {
            orchestrator.endSession()
        }
    }

    fun onCancel() {
        orchestrator.endSession()
    }

    override fun onCleared() {
        if (orchestrator.lastTrigger == SessionTrigger.PushToTalk) {
            orchestrator.endSession()
        }
    }
}
