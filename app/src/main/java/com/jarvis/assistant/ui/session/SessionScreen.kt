package com.jarvis.assistant.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.session.SessionState
import com.jarvis.assistant.ui.orb.VoiceAssistantOrb
import kotlinx.coroutines.launch
import kotlin.math.min

@Composable
fun SessionScreen(
    state: SessionState,
    amplitude: Float,
    onCancel: () -> Unit,
    isDarkMode: Boolean = isSystemInDarkTheme(),
    modifier: Modifier = Modifier
) {
    BackHandler { onCancel() }

    val morphTarget = if (state is SessionState.Error) 0f else 1f
    val morphProgress by animateFloatAsState(
        targetValue = morphTarget,
        animationSpec = tween(durationMillis = 300),
        label = "orb_morph"
    )

    val rotationSpeed = when (state) {
        SessionState.Transcribing -> 0.1f
        SessionState.Thinking -> 0.4f
        SessionState.Acting -> 1.1f
        SessionState.Listening -> 0.2f
        SessionState.Speaking -> 0.25f
        SessionState.Confirming -> 0.2f
        is SessionState.Error,
        SessionState.Idle -> 0.0f
    }

    val pulseHz = if (state is SessionState.Confirming) 1.0f else 0f

    val actingPulse = remember { Animatable(0f) }
    LaunchedEffect(state) {
        if (state is SessionState.Acting) {
            actingPulse.snapTo(0.6f)
            actingPulse.animateTo(0f, animationSpec = tween(durationMillis = 250))
        } else {
            actingPulse.snapTo(0f)
        }
    }

    val errorRingAlpha = remember { Animatable(0f) }
    LaunchedEffect(state) {
        if (state is SessionState.Error) {
            errorRingAlpha.snapTo(0.9f)
            errorRingAlpha.animateTo(0f, animationSpec = tween(durationMillis = 500))
        } else {
            errorRingAlpha.snapTo(0f)
        }
    }

    val effectiveAmplitude = when (state) {
        SessionState.Listening,
        SessionState.Speaking,
        is SessionState.Error -> amplitude
        SessionState.Acting -> actingPulse.value
        SessionState.Transcribing,
        SessionState.Thinking,
        SessionState.Confirming,
        SessionState.Idle -> 0f
    }

    var touchPoint by remember { mutableStateOf<Offset?>(null) }
    val scatterAnim = remember { Animatable(0f) }
    val coroutineScope = rememberCoroutineScope()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        when (event.type) {
                            PointerEventType.Press,
                            PointerEventType.Move -> {
                                val first = event.changes.firstOrNull()
                                if (first != null && first.pressed) {
                                    touchPoint = first.position
                                    coroutineScope.launch {
                                        scatterAnim.animateTo(1f, spring())
                                    }
                                }
                            }
                            PointerEventType.Release -> {
                                touchPoint = null
                                coroutineScope.launch {
                                    scatterAnim.animateTo(0f, tween(durationMillis = 600))
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (errorRingAlpha.value > 0f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = 0.30f * min(size.width, size.height)
                drawCircle(
                    color = Color(0xFFE5484D).copy(alpha = errorRingAlpha.value),
                    radius = radius,
                    style = Stroke(width = 3.dp.toPx())
                )
            }
        }

        VoiceAssistantOrb(
            amplitude = effectiveAmplitude,
            morphProgress = morphProgress,
            scatterAmount = scatterAnim.value,
            touchPoint = touchPoint,
            isDarkMode = isDarkMode,
            rotationSpeed = rotationSpeed,
            pulseHz = pulseHz,
            modifier = Modifier.fillMaxSize()
        )

        Button(
            onClick = onCancel,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurface
            ),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 28.dp)
        ) {
            Text("Stop")
        }
    }
}
