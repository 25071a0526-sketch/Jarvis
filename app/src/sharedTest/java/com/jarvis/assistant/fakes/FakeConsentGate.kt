package com.jarvis.assistant.fakes

import com.jarvis.assistant.accessibility.ConsentGate
import kotlinx.coroutines.delay

class FakeConsentGate(
    var answer: Boolean = true,
    var delayMs: Long = 0L
) : ConsentGate {
    var invocations: Int = 0

    override suspend fun requestConsent(appLabel: String): Boolean {
        invocations++
        if (delayMs > 0L) {
            delay(delayMs)
        }
        return answer
    }
}
