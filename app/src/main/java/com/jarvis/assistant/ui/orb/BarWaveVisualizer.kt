package com.jarvis.assistant.ui.orb

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jarvis.assistant.session.SessionState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

object BarWaveMath {
    const val BAR_COUNT = 34
    const val NOISE_FLOOR_GATE = 0.02f

    /**
     * Pure bar-height calculation in [0f, 1f] for unit & UI testing.
     * Guarantees exact 0f (flat line) when idle or when gated amplitude is 0f.
     */
    fun computeBarHeights(
        state: SessionState,
        smoothedAmplitude: Float,
        phaseSec: Float,
        out: FloatArray = FloatArray(BAR_COUNT)
    ): FloatArray {
        val count = out.size
        val mid = (count - 1) / 2f

        when (state) {
            is SessionState.Idle,
            is SessionState.Error -> {
                out.fill(0f)
                return out
            }
            SessionState.Listening,
            SessionState.Speaking -> {
                val gated = if (smoothedAmplitude <= NOISE_FLOOR_GATE) 0f else smoothedAmplitude.coerceIn(0f, 1f)
                if (gated == 0f) {
                    out.fill(0f)
                    return out
                }
                for (i in 0 until count) {
                    val dist = abs(i - mid) / mid
                    val envelope = (1f - dist * 0.72f).coerceIn(0.18f, 1f)
                    val organic = 0.72f + 0.28f * sin(phaseSec * 7.5f + i * 0.55f)
                    out[i] = (gated * envelope * organic).coerceIn(0f, 1f)
                }
            }
            SessionState.Thinking,
            SessionState.Transcribing -> {
                for (i in 0 until count) {
                    val wave = 0.5f + 0.5f * sin(phaseSec * 5.0f - i * 0.45f)
                    val dist = abs(i - mid) / mid
                    val envelope = 1f - dist * 0.5f
                    out[i] = (0.28f * wave * envelope).coerceIn(0f, 1f)
                }
            }
            SessionState.Acting,
            SessionState.Confirming -> {
                val sweepPos = ((phaseSec * 1.4f) % 1f) * count
                for (i in 0 until count) {
                    val d = abs(i - sweepPos)
                    val pulse = exp((-d * d / 18f).toDouble()).toFloat()
                    out[i] = (0.55f * pulse).coerceIn(0f, 1f)
                }
            }
        }
        return out
    }
}

@Composable
fun BarWaveVisualizer(
    state: SessionState,
    amplitude: Float,
    isDarkMode: Boolean,
    reducedMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentState by rememberUpdatedState(state)
    val currentAmp by rememberUpdatedState(amplitude)

    val bars = remember { FloatArray(BarWaveMath.BAR_COUNT) }
    val frameTick = remember { mutableLongStateOf(0L) }
    val animState = remember { FloatArray(2) } // 0: smoothedAmp, 1: phaseSec

    val isActive = state !is SessionState.Idle && state !is SessionState.Error && !reducedMotion

    LaunchedEffect(isActive, lifecycleOwner) {
        if (!isActive) {
            animState[0] = 0f
            bars.fill(0f)
            frameTick.longValue += 1L
            return@LaunchedEffect
        }
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastNs = 0L
            while (true) {
                withFrameNanos { now ->
                    val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1e9f).coerceAtMost(0.05f)
                    // Cap effectively at ~60fps
                    if (lastNs != 0L && (now - lastNs) < 15_500_000L) {
                        return@withFrameNanos
                    }
                    lastNs = now

                    val target = if (currentAmp <= BarWaveMath.NOISE_FLOOR_GATE) 0f else currentAmp.coerceIn(0f, 1f)
                    // Fast-attack, slow-decay smoothing
                    val rate = if (target > animState[0]) 22f else 7f
                    val alpha = 1f - exp((-dt * rate).toDouble()).toFloat()
                    animState[0] += (target - animState[0]) * alpha
                    if (target == 0f && animState[0] < 0.005f) {
                        animState[0] = 0f
                    }
                    animState[1] = (animState[1] + dt) % (2f * PI.toFloat() * 10f)

                    BarWaveMath.computeBarHeights(
                        state = currentState,
                        smoothedAmplitude = animState[0],
                        phaseSec = animState[1],
                        out = bars
                    )
                    frameTick.longValue += 1L
                }
            }
        }
    }

    val primary = if (isDarkMode) Color(0xFFF5A623) else Color(0xFFD9860D)
    val secondary = if (isDarkMode) Color(0xFFFFCA64) else Color(0xFFF5A623)
    val errorColor = Color(0xFFE5484D)

    Canvas(modifier = modifier.fillMaxSize()) {
        frameTick.longValue
        val count = BarWaveMath.BAR_COUNT
        val totalW = size.width * 0.84f
        val startX = (size.width - totalW) * 0.5f
        val centerY = size.height * 0.5f
        val slotW = totalW / count
        val barW = (slotW * 0.56f).coerceAtLeast(3f)
        val maxHalfH = (size.height * 0.36f).coerceAtLeast(16f)
        val baseHalfH = 2.5f

        val brush = if (state is SessionState.Error) {
            Brush.verticalGradient(listOf(errorColor, errorColor.copy(alpha = 0.6f)))
        } else {
            Brush.verticalGradient(listOf(secondary, primary))
        }

        for (i in 0 until count) {
            val hNorm = bars[i]
            val halfH = baseHalfH + hNorm * maxHalfH
            val x = startX + i * slotW + (slotW - barW) * 0.5f
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, centerY - halfH),
                size = Size(barW, halfH * 2f),
                cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
            )
        }
    }
}
