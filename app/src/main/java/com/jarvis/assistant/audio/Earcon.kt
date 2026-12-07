package com.jarvis.assistant.audio

import android.media.AudioManager
import android.media.ToneGenerator
import kotlinx.coroutines.delay

object Earcon {
    suspend fun play() {
        var tone: ToneGenerator? = null
        try {
            tone = ToneGenerator(AudioManager.STREAM_MUSIC, 60)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
            delay(130L)
        } catch (_: Throwable) {
        } finally {
            try {
                tone?.release()
            } catch (_: Throwable) {
            }
        }
    }
}
