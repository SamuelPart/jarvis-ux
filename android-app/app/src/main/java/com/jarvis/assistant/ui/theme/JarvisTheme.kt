package com.jarvis.assistant.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Spatial Glass & Anodized Titanium Palette — Strictly Zero Neon.
 * Inspired by Apple visionOS, Braun, Polestar, and Her.
 */
object JarvisPalette {
    val ObsidianBase = Color(0xFF0B0C0E)
    val GraphiteSurface = Color(0xFF14161A)
    val FrostedGlass = Color(0x0AFFFFFF)          // rgba(255, 255, 255, 0.04)
    val FrostedGlassElevated = Color(0x12FFFFFF)  // rgba(255, 255, 255, 0.07)
    val TitaniumHairline = Color(0x1AFFFFFF)      // rgba(255, 255, 255, 0.10)
    val AlabasterPrimary = Color(0xFFF5F5F7)
    val TitaniumSecondary = Color(0xFF8E929B)
    val LuminousSilver = Color(0xFFD8DEE9)
    val PolestarAmber = Color(0xFFE06D3B)
    val PolestarAmberSoft = Color(0x29E06D3B)
}

private val JarvisColorScheme = darkColorScheme(
    primary = JarvisPalette.AlabasterPrimary,
    onPrimary = JarvisPalette.ObsidianBase,
    secondary = JarvisPalette.LuminousSilver,
    tertiary = JarvisPalette.PolestarAmber,
    background = JarvisPalette.ObsidianBase,
    surface = JarvisPalette.GraphiteSurface,
    onBackground = JarvisPalette.AlabasterPrimary,
    onSurface = JarvisPalette.AlabasterPrimary,
    onSurfaceVariant = JarvisPalette.TitaniumSecondary,
    outline = JarvisPalette.TitaniumHairline
)

val JarvisTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.1.sp
    )
)

@Composable
fun JarvisSpatialTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = JarvisColorScheme,
        typography = JarvisTypography,
        content = content
    )
}
