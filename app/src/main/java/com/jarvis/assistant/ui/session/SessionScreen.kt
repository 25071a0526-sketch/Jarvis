package com.jarvis.assistant.ui.session

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jarvis.assistant.session.SessionChatBubble
import com.jarvis.assistant.session.SessionState
import com.jarvis.assistant.session.TimelineStatus
import com.jarvis.assistant.session.TimelineStep
import com.jarvis.assistant.ui.JarvisTokens
import com.jarvis.assistant.ui.orb.BarWaveVisualizer

@Composable
fun SessionScreen(
    state: SessionState,
    amplitude: Float,
    chatBubbles: List<SessionChatBubble> = emptyList(),
    timeline: List<TimelineStep> = emptyList(),
    hapticsEnabled: Boolean = true,
    reducedMotion: Boolean = false,
    onCancel: () -> Unit,
    isDarkMode: Boolean = isSystemInDarkTheme(),
    modifier: Modifier = Modifier
) {
    BackHandler { onCancel() }
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // State pill
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Text(
                text = when (state) {
                    SessionState.Idle -> "Idle"
                    SessionState.Listening -> "Listening…"
                    SessionState.Transcribing -> "Transcribing…"
                    SessionState.Thinking -> "Thinking…"
                    SessionState.Confirming -> "Waiting for confirmation…"
                    SessionState.Acting -> "Acting…"
                    SessionState.Speaking -> "Speaking…"
                    is SessionState.Error -> state.message
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (state is SessionState.Error) JarvisTokens.StatusRed else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Chat-style bubbles (in-RAM only)
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(chatBubbles) { bubble ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (bubble.isUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (bubble.isUser) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.widthIn(max = 280.dp)
                    ) {
                        Text(
                            text = bubble.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (bubble.isUser) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        // Live action timeline
        if (timeline.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (step in timeline.takeLast(4)) {
                        val icon = when (step.status) {
                            TimelineStatus.DONE -> "✓"
                            TimelineStatus.ACTIVE -> "…"
                            TimelineStatus.FAILED -> "✕"
                        }
                        val color = when (step.status) {
                            TimelineStatus.DONE -> JarvisTokens.StatusGreen
                            TimelineStatus.ACTIVE -> MaterialTheme.colorScheme.primary
                            TimelineStatus.FAILED -> JarvisTokens.StatusRed
                        }
                        Text(
                            text = "$icon ${step.label}",
                            style = MaterialTheme.typography.bodySmall,
                            color = color
                        )
                    }
                }
            }
        }

        // Symmetric Bar-Wave Visualizer
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
            contentAlignment = Alignment.Center
        ) {
            BarWaveVisualizer(
                state = state,
                amplitude = amplitude,
                isDarkMode = isDarkMode,
                reducedMotion = reducedMotion,
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Prominent Stop button (>=48dp target)
        Button(
            onClick = {
                if (hapticsEnabled) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                onCancel()
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = JarvisTokens.StatusRed,
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .heightIn(min = 52.dp)
                .widthIn(min = 160.dp)
                .semantics { contentDescription = "Stop JARVIS" }
        ) {
            Text(
                text = "Stop JARVIS",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
