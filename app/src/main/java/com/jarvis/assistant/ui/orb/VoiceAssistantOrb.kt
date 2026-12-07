package com.jarvis.assistant.ui.orb

import android.util.Log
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal class ParticleField(
    val n: Int,
    val sx: FloatArray,
    val sy: FloatArray,
    val sz: FloatArray,
    val rx: FloatArray,
    val ry: FloatArray,
    val rz: FloatArray,
    val radialJitter: FloatArray,
    val bucket0: FloatArray,
    val bucket1: FloatArray,
    val bucket2: FloatArray,
    val bucket0Low: FloatArray,
    val bucket1Low: FloatArray,
    val bucket2Low: FloatArray,
    val b0End: Int,
    val b1End: Int,
    val b2End: Int,
    val b0EndLow: Int,
    val b1EndLow: Int,
    val b2EndLow: Int
)

internal fun generateFibonacciSphereParticles(n: Int): ParticleField {
    val sx = FloatArray(n)
    val sy = FloatArray(n)
    val sz = FloatArray(n)
    val rx = FloatArray(n)
    val ry = FloatArray(n)
    val rz = FloatArray(n)
    val radialJitter = FloatArray(n)

    val angleIncrement = PI.toFloat() * (3f - sqrt(5f))
    val twoPi = (2.0 * PI).toFloat()

    for (i in 0 until n) {
        val y = 1f - (i / (n - 1f)) * 2f
        val r = sqrt((1f - y * y).coerceAtLeast(0f))
        val theta = angleIncrement * i
        sx[i] = cos(theta) * r
        sy[i] = y
        sz[i] = sin(theta) * r

        val ringTheta = twoPi * i / n.toFloat()
        val hashA = ((i * 2654435761L ushr 16) and 0xFFFFL) / 65535f
        val hashB = ((i * 2246822519L ushr 16) and 0xFFFFL) / 65535f
        val hashC = ((i * 3266489917L ushr 16) and 0xFFFFL) / 65535f

        val ringRadius = 1f + (hashA * 0.08f - 0.04f)
        rx[i] = cos(ringTheta) * ringRadius
        ry[i] = sin(ringTheta) * ringRadius
        rz[i] = hashB * 0.12f - 0.06f
        radialJitter[i] = 0.4f + hashC * 0.6f
    }

    val b0End = n / 3
    val b1End = (2 * n) / 3
    val b2End = n

    val lowCount = min(600, n)
    val b0EndLow = lowCount / 3
    val b1EndLow = (2 * lowCount) / 3
    val b2EndLow = lowCount

    return ParticleField(
        n = n,
        sx = sx,
        sy = sy,
        sz = sz,
        rx = rx,
        ry = ry,
        rz = rz,
        radialJitter = radialJitter,
        bucket0 = FloatArray(b0End * 2),
        bucket1 = FloatArray((b1End - b0End) * 2),
        bucket2 = FloatArray((b2End - b1End) * 2),
        bucket0Low = FloatArray(b0EndLow * 2),
        bucket1Low = FloatArray((b1EndLow - b0EndLow) * 2),
        bucket2Low = FloatArray((b2EndLow - b1EndLow) * 2),
        b0End = b0End,
        b1End = b1End,
        b2End = b2End,
        b0EndLow = b0EndLow,
        b1EndLow = b1EndLow,
        b2EndLow = b2EndLow
    )
}

@Composable
fun VoiceAssistantOrb(
    amplitude: Float,
    morphProgress: Float,
    scatterAmount: Float,
    touchPoint: Offset?,
    isDarkMode: Boolean,
    rotationSpeed: Float = 0.3f,
    pulseHz: Float = 0f,
    modifier: Modifier = Modifier
) {
    val field = remember { generateFibonacciSphereParticles(800) }
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val baseColor = if (isDarkMode) Color(0xFFF5A623) else Color(0xFFE8961B)
    val paint0 = remember(baseColor, density) {
        Paint().apply {
            color = baseColor.copy(alpha = 0.35f)
            strokeCap = StrokeCap.Round
            strokeWidth = with(density) { 2.0f * this.density }
        }
    }
    val paint1 = remember(baseColor, density) {
        Paint().apply {
            color = baseColor.copy(alpha = 0.65f)
            strokeCap = StrokeCap.Round
            strokeWidth = with(density) { 2.6f * this.density }
        }
    }
    val paint2 = remember(baseColor, density) {
        Paint().apply {
            color = baseColor.copy(alpha = 1.0f)
            strokeCap = StrokeCap.Round
            strokeWidth = with(density) { 3.2f * this.density }
        }
    }

    val currentAmplitude by rememberUpdatedState(amplitude)
    val currentMorph by rememberUpdatedState(morphProgress)
    val currentScatter by rememberUpdatedState(scatterAmount)
    val currentTouch by rememberUpdatedState(touchPoint)
    val currentRotationSpeed by rememberUpdatedState(rotationSpeed)
    val currentPulseHz by rememberUpdatedState(pulseHz)

    val frameTick = remember { mutableLongStateOf(0L) }
    val simState = remember { FloatArray(6) } // 0:smoothedAmp, 1:angle, 2:elapsed, 3:w, 4:h, 5:frameSumMs
    val perfCounters = remember { IntArray(2) } // 0:activeCount, 1:frameSampleCount
    if (perfCounters[0] == 0) {
        perfCounters[0] = 800
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (true) {
                withFrameNanos { now ->
                    val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceAtMost(0.05f)
                    last = now

                    val w = simState[3]
                    val h = simState[4]
                    if (w > 0f && h > 0f) {
                        val dtMs = dt * 1000f
                        simState[5] += dtMs
                        perfCounters[1] += 1
                        if (perfCounters[1] >= 120) {
                            val avgMs = simState[5] / 120f
                            simState[5] = 0f
                            perfCounters[1] = 0
                            if (avgMs > 20f && perfCounters[0] == 800) {
                                perfCounters[0] = 600
                                Log.i("JARVIS_PERF", "orb particles=600")
                            }
                        }

                        simState[2] += dt
                        val elapsed = simState[2]
                        val pHz = currentPulseHz
                        val pulseOffset = if (pHz > 0f) {
                            0.12f * (0.5f + 0.5f * sin((2.0 * PI * pHz * elapsed).toFloat()))
                        } else {
                            0f
                        }
                        val ampTarget = currentAmplitude + pulseOffset
                        val smoothing = 1f - exp((-dt * 12f).toDouble()).toFloat()
                        simState[0] += (ampTarget - simState[0]) * smoothing
                        val smoothedAmp = simState[0]

                        simState[1] += currentRotationSpeed * dt
                        val cosA = cos(simState[1])
                        val sinA = sin(simState[1])

                        val morph = currentMorph
                        val scatter = currentScatter
                        val touch = currentTouch
                        val hasTouch = touch != null && scatter > 0.001f
                        val touchX = touch?.x ?: 0f
                        val touchY = touch?.y ?: 0f

                        val minDim = if (w < h) w else h
                        val orbRadiusPx = minDim * 0.30f
                        val cx = w * 0.5f
                        val cy = h * 0.5f
                        val k = orbRadiusPx * 14f
                        val maxPush = 0.35f * orbRadiusPx

                        val activeCount = perfCounters[0]
                        val useLow = activeCount == 600
                        val b0End = if (useLow) field.b0EndLow else field.b0End
                        val b1End = if (useLow) field.b1EndLow else field.b1End
                        val b2End = if (useLow) field.b2EndLow else field.b2End
                        val buf0 = if (useLow) field.bucket0Low else field.bucket0
                        val buf1 = if (useLow) field.bucket1Low else field.bucket1
                        val buf2 = if (useLow) field.bucket2Low else field.bucket2

                        var i0 = 0
                        var i1 = 0
                        var i2 = 0

                        for (i in 0 until b2End) {
                            val px = field.sx[i] + (field.rx[i] - field.sx[i]) * morph
                            val py = field.sy[i] + (field.ry[i] - field.sy[i]) * morph
                            val pz = field.sz[i] + (field.rz[i] - field.sz[i]) * morph

                            val audioScale = 1f + smoothedAmp * 0.25f * field.radialJitter[i]
                            val ax = px * audioScale
                            val ay = py * audioScale
                            val az = pz * audioScale

                            val rx = ax * cosA + az * sinA
                            val rz = -ax * sinA + az * cosA

                            val persp = 1f / (1f - rz * 0.3f)
                            var screenX = cx + rx * orbRadiusPx * persp
                            var screenY = cy + ay * orbRadiusPx * persp

                            if (hasTouch) {
                                val dx = screenX - touchX
                                val dy = screenY - touchY
                                val distSq = dx * dx + dy * dy
                                val rawDist = sqrt(distSq)
                                val clampedDist = if (rawDist < 24f) 24f else rawDist
                                val rawPush = scatter * k / clampedDist
                                val push = if (rawPush > maxPush) maxPush else rawPush
                                if (rawDist > 0.001f) {
                                    screenX += (dx / rawDist) * push
                                    screenY += (dy / rawDist) * push
                                } else {
                                    screenX += push
                                }
                            }

                            if (i < b0End) {
                                buf0[i0] = screenX
                                buf0[i0 + 1] = screenY
                                i0 += 2
                            } else if (i < b1End) {
                                buf1[i1] = screenX
                                buf1[i1 + 1] = screenY
                                i1 += 2
                            } else {
                                buf2[i2] = screenX
                                buf2[i2 + 1] = screenY
                                i2 += 2
                            }
                        }
                    }
                    frameTick.longValue += 1L
                }
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                simState[3] = size.width.toFloat()
                simState[4] = size.height.toFloat()
            }
    ) {
        frameTick.longValue
        val useLow = perfCounters[0] == 600
        val buf0 = if (useLow) field.bucket0Low else field.bucket0
        val buf1 = if (useLow) field.bucket1Low else field.bucket1
        val buf2 = if (useLow) field.bucket2Low else field.bucket2

        drawContext.canvas.drawRawPoints(PointMode.Points, buf0, paint0)
        drawContext.canvas.drawRawPoints(PointMode.Points, buf1, paint1)
        drawContext.canvas.drawRawPoints(PointMode.Points, buf2, paint2)
    }
}
