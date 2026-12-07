package com.jarvis.assistant.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.sqrt

sealed interface RecordResult {
    data class Speech(val pcm: ShortArray) : RecordResult
    data object NoSpeech : RecordResult
    data object PermissionDenied : RecordResult
    data class Failure(val reason: String) : RecordResult
}

interface AudioInput {
    suspend fun recordUtterance(
        noSpeechTimeoutMs: Long,
        trailingSilenceMs: Long,
        maxMs: Long,
        onAmplitude: (Float) -> Unit
    ): RecordResult
}

class AudioRecorder(
    context: Context,
    private val audioFocusHelper: AudioFocusHelper = AudioFocusHelper(context)
) : AudioInput {
    private val appContext = context.applicationContext

    @SuppressLint("MissingPermission")
    override suspend fun recordUtterance(
        noSpeechTimeoutMs: Long,
        trailingSilenceMs: Long,
        maxMs: Long,
        onAmplitude: (Float) -> Unit
    ): RecordResult = withContext(Dispatchers.Default) {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext RecordResult.PermissionDenied
        }

        val minBufBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufBytes <= 0) {
            return@withContext RecordResult.Failure("AudioRecord minBufferSize invalid")
        }

        val bufferBytes = max(minBufBytes * 2, FRAME_SAMPLES * 2 * 4)
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferBytes
        )

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return@withContext RecordResult.Failure("AudioRecord failed to initialize")
        }

        audioFocusHelper.findPreferredInputDevice()?.let { device ->
            try {
                record.setPreferredDevice(device)
            } catch (_: Throwable) {
            }
        }

        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                return@withContext RecordResult.Failure("AudioRecord failed to start recording")
            }

            val frame = ShortArray(FRAME_SAMPLES)
            val preRoll = ArrayDeque<ShortArray>(PRE_ROLL_FRAMES + 1)
            val captured = ArrayList<Short>(SAMPLE_RATE * 4)

            var calibrationSum = 0f
            var calibrationCount = 0
            var noiseFloor = 0f
            var speechThreshold = MIN_SPEECH_THRESHOLD

            var consecutiveAbove = 0
            var speechStarted = false
            var smoothedAmp = 0f
            var silenceMs = 0L
            var elapsedMs = 0L

            while (elapsedMs < maxMs) {
                coroutineContext.ensureActive()

                val read = record.read(frame, 0, FRAME_SAMPLES)
                if (read < 0) {
                    return@withContext RecordResult.Failure("AudioRecord read error: $read")
                }
                if (read == 0) {
                    continue
                }

                elapsedMs += FRAME_MS
                val rms = computeRms(frame, read)
                smoothedAmp = 0.6f * smoothedAmp + 0.4f * rms
                onAmplitude(smoothedAmp.coerceIn(0f, 1f))

                if (calibrationCount < CALIBRATION_FRAMES) {
                    calibrationSum += rms
                    calibrationCount++
                    if (calibrationCount == CALIBRATION_FRAMES) {
                        noiseFloor = calibrationSum / CALIBRATION_FRAMES
                        speechThreshold = max(noiseFloor * 3f, MIN_SPEECH_THRESHOLD)
                    }
                    appendPreRoll(preRoll, frame.copyOf(read))
                    continue
                }

                if (!speechStarted) {
                    appendPreRoll(preRoll, frame.copyOf(read))
                    if (rms >= speechThreshold) {
                        consecutiveAbove++
                        if (consecutiveAbove >= TRIGGER_CONSECUTIVE_FRAMES) {
                            speechStarted = true
                            silenceMs = 0L
                            for (preFrame in preRoll) {
                                for (s in preFrame) {
                                    captured.add(s)
                                }
                            }
                            preRoll.clear()
                        }
                    } else {
                        consecutiveAbove = 0
                    }

                    if (!speechStarted && elapsedMs >= noSpeechTimeoutMs) {
                        return@withContext RecordResult.NoSpeech
                    }
                } else {
                    for (i in 0 until read) {
                        captured.add(frame[i])
                    }
                    if (rms < speechThreshold) {
                        silenceMs += FRAME_MS
                        if (silenceMs >= trailingSilenceMs) {
                            break
                        }
                    } else {
                        silenceMs = 0L
                    }
                }
            }

            if (!speechStarted || captured.isEmpty()) {
                return@withContext RecordResult.NoSpeech
            }

            val out = ShortArray(captured.size)
            for (i in captured.indices) {
                out[i] = captured[i]
            }
            return@withContext RecordResult.Speech(out)
        } finally {
            try {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            } catch (_: IllegalStateException) {
            }
            record.release()
            onAmplitude(0f)
        }
    }

    private fun computeRms(samples: ShortArray, count: Int): Float {
        if (count <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until count) {
            val norm = samples[i] / 32768.0
            sumSq += norm * norm
        }
        return sqrt(sumSq / count).toFloat()
    }

    private fun appendPreRoll(preRoll: ArrayDeque<ShortArray>, frame: ShortArray) {
        if (preRoll.size >= PRE_ROLL_FRAMES) {
            preRoll.removeFirst()
        }
        preRoll.addLast(frame)
    }

    companion object {
        private const val SAMPLE_RATE = 16000
        private const val FRAME_MS = 20L
        private const val FRAME_SAMPLES = 320
        private const val CALIBRATION_FRAMES = 15 // 300 ms
        private const val PRE_ROLL_FRAMES = 15 // 300 ms
        private const val TRIGGER_CONSECUTIVE_FRAMES = 3
        private const val MIN_SPEECH_THRESHOLD = 0.012f
    }
}
