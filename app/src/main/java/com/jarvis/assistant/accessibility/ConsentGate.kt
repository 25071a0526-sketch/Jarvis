package com.jarvis.assistant.accessibility

import com.jarvis.assistant.audio.AudioInput
import com.jarvis.assistant.audio.RecordResult
import com.jarvis.assistant.engine.TtsEngine
import com.jarvis.assistant.engine.WhisperEngine
import com.jarvis.assistant.session.SessionTimeouts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

enum class ConsentDecision {
    Allow,
    Deny,
    Unresolved
}

object ConsentParser {
    private val DENY_SINGLE = setOf(
        "no", "nope", "don't", "dont", "decline", "cancel", "stop", "deny", "never", "negative"
    )
    private val DENY_PHRASES = listOf(
        listOf("do", "not")
    )

    private val ALLOW_SINGLE = setOf(
        "allow", "yes", "yeah", "yep", "sure", "okay", "ok", "proceed", "confirm"
    )
    private val ALLOW_PHRASES = listOf(
        listOf("go", "ahead"),
        listOf("do", "it")
    )

    fun parse(transcript: String): ConsentDecision {
        val tokens = Regex("[a-z']+")
            .findAll(transcript.lowercase(Locale.US))
            .map { it.value }
            .toList()
        if (tokens.isEmpty()) return ConsentDecision.Unresolved

        val hasDeny = tokens.any { it in DENY_SINGLE } || containsPhrase(tokens, DENY_PHRASES)
        if (hasDeny) return ConsentDecision.Deny

        val hasAllow = tokens.any { it in ALLOW_SINGLE } || containsPhrase(tokens, ALLOW_PHRASES)
        if (hasAllow) return ConsentDecision.Allow

        return ConsentDecision.Unresolved
    }

    private fun containsPhrase(tokens: List<String>, phrases: List<List<String>>): Boolean {
        for (phrase in phrases) {
            if (tokens.size < phrase.size) continue
            for (i in 0..(tokens.size - phrase.size)) {
                var matched = true
                for (k in phrase.indices) {
                    if (tokens[i + k] != phrase[k]) {
                        matched = false
                        break
                    }
                }
                if (matched) return true
            }
        }
        return false
    }
}

interface ConsentGate {
    suspend fun requestConsent(appLabel: String): Boolean
}

class VoiceConsentGate(
    private val gateway: AccessibilityGateway,
    private val recorder: AudioInput,
    private val whisper: WhisperEngine,
    private val tts: TtsEngine,
    private val timeouts: SessionTimeouts
) : ConsentGate {

    override suspend fun requestConsent(appLabel: String): Boolean = coroutineScope {
        val overlayDecision = CompletableDeferred<Boolean>()
        val overlayShown = gateway.showConsentOverlay(
            appLabel = appLabel,
            timeoutMs = timeouts.confirmMs,
            onAllow = { overlayDecision.complete(true) },
            onDecline = { overlayDecision.complete(false) }
        )

        val prompt = if (overlayShown) {
            "Confirm: $appLabel?"
        } else {
            "Say allow to $appLabel."
        }

        try {
            tts.load()
            tts.speak(prompt)
            delay(150L)

            val voiceDecision = CompletableDeferred<Boolean>()
            val recordJob = launch(Dispatchers.Default) {
                val res = recorder.recordUtterance(
                    noSpeechTimeoutMs = timeouts.confirmMs,
                    trailingSilenceMs = 800L,
                    maxMs = timeouts.confirmMs,
                    onAmplitude = {}
                )
                if (res is RecordResult.Speech) {
                    val text = withTimeoutOrNull(3000L) {
                        whisper.transcribe(res.pcm)
                    } ?: ""
                    when (ConsentParser.parse(text)) {
                        ConsentDecision.Allow -> voiceDecision.complete(true)
                        ConsentDecision.Deny,
                        ConsentDecision.Unresolved -> voiceDecision.complete(false)
                    }
                } else {
                    voiceDecision.complete(false)
                }
            }

            val deadlineJob = launch(Dispatchers.Default) {
                delay(timeouts.confirmMs)
                voiceDecision.complete(false)
            }

            try {
                select<Boolean> {
                    overlayDecision.onAwait { it }
                    voiceDecision.onAwait { it }
                }
            } finally {
                recordJob.cancel()
                deadlineJob.cancel()
            }
        } finally {
            gateway.hideConsentOverlay()
        }
    }
}
