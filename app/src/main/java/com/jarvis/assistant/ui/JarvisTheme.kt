package com.jarvis.assistant.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkAmberColorScheme = darkColorScheme(
    primary = Color(0xFFF5A623),
    onPrimary = Color(0xFF1A1200),
    primaryContainer = Color(0xFF422C00),
    onPrimaryContainer = Color(0xFFFFDEA8),
    background = Color(0xFF0E0E10),
    onBackground = Color(0xFFF2F2F2),
    surface = Color(0xFF17171A),
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF232327),
    onSurfaceVariant = Color(0xFFB8B8BE),
    outline = Color(0xFF3A3A40)
)

private val LightAmberColorScheme = lightColorScheme(
    primary = Color(0xFFE8961B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE4BA),
    onPrimaryContainer = Color(0xFF2B1900),
    background = Color(0xFFFAF8F5),
    onBackground = Color(0xFF1A1A1C),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1A1A1C),
    surfaceVariant = Color(0xFFF0EDE6),
    onSurfaceVariant = Color(0xFF55555C),
    outline = Color(0xFFD6D2C9)
)

@Composable
fun JarvisTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkAmberColorScheme else LightAmberColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
