package com.jarvis.assistant.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object JarvisTokens {
    val AccentPrimary = Color(0xFFF5A623)
    val AccentSecondary = Color(0xFFFFCA64)
    val AccentGradient = Brush.linearGradient(listOf(AccentPrimary, AccentSecondary))

    val StatusGreen = Color(0xFF34C759)
    val StatusAmber = Color(0xFFF5A623)
    val StatusRed = Color(0xFFE5484D)

    val GlassDarkSurface = Color(0xCC16161B)
    val GlassDarkBorder = Color(0x33FFFFFF)
    val GlassLightSurface = Color(0xE6FFFFFF)
    val GlassLightBorder = Color(0x22000000)

    val SpacingXs = 4.dp
    val SpacingSm = 8.dp
    val SpacingMd = 16.dp
    val SpacingLg = 24.dp
}

private val DarkAmberColorScheme = darkColorScheme(
    primary = Color(0xFFF5A623),
    onPrimary = Color(0xFF1A1200),
    primaryContainer = Color(0xFF3B2800),
    onPrimaryContainer = Color(0xFFFFDEA8),
    background = Color(0xFF0A0A0D),
    onBackground = Color(0xFFF4F4F6),
    surface = Color(0xFF141418),
    onSurface = Color(0xFFF4F4F6),
    surfaceVariant = Color(0xFF1F1F26),
    onSurfaceVariant = Color(0xFFA8A8B3),
    outline = Color(0xFF2E2E38)
)

private val LightAmberColorScheme = lightColorScheme(
    primary = Color(0xFFD9860D),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFE4BA),
    onPrimaryContainer = Color(0xFF2B1900),
    background = Color(0xFFF7F5F0),
    onBackground = Color(0xFF16161A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF16161A),
    surfaceVariant = Color(0xFFECE8DF),
    onSurfaceVariant = Color(0xFF55555E),
    outline = Color(0xFFD4CFC4)
)

private val JarvisTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

private val JarvisShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun JarvisTheme(
    themeMode: String = "dark",
    darkTheme: Boolean = when (themeMode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    },
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkAmberColorScheme else LightAmberColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = JarvisTypography,
        shapes = JarvisShapes,
        content = content
    )
}
