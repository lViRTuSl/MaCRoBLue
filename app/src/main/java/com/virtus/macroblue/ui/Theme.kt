package com.virtus.macroblue.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Marka renkleri: koyu lacivert zemin, mavi → mor degrade vurgu, camgöbeği ikincil. */
object Brand {
    val Blue = Color(0xFF5B8CFF)
    val Violet = Color(0xFF9B5CFF)
    val Cyan = Color(0xFF22D3EE)
    val Bg = Color(0xFF090C12)
    val Glass = Color(0xFF151B27)
    val GlassHigh = Color(0xFF1C2433)
    val Stroke = Color(0x33FFFFFF)
    val gradient = Brush.linearGradient(listOf(Blue, Violet))
    val soft = Brush.linearGradient(listOf(Blue.copy(alpha = 0.22f), Violet.copy(alpha = 0.22f)))
    val stroke = Brush.linearGradient(listOf(Color(0x40FFFFFF), Color(0x10FFFFFF)))
}

private val Scheme = darkColorScheme(
    primary = Brand.Blue, onPrimary = Color.White,
    primaryContainer = Color(0xFF223566), onPrimaryContainer = Color(0xFFDDE5FF),
    secondary = Brand.Violet, onSecondary = Color.White,
    secondaryContainer = Color(0xFF36245E), onSecondaryContainer = Color(0xFFEBDDFF),
    tertiary = Brand.Cyan,
    background = Brand.Bg, onBackground = Color(0xFFE8ECF5),
    surface = Brand.Bg, onSurface = Color(0xFFE8ECF5),
    surfaceVariant = Color(0xFF1C2433), onSurfaceVariant = Color(0xFF98A2B8),
    surfaceContainerLowest = Color(0xFF07090E), surfaceContainerLow = Color(0xFF0E131C),
    surfaceContainer = Color(0xFF121824), surfaceContainerHigh = Brand.Glass, surfaceContainerHighest = Brand.GlassHigh,
    outline = Color(0xFF3A4458), outlineVariant = Color(0xFF262E3E),
    error = Color(0xFFFF5C7A), onError = Color.White,
    errorContainer = Color(0xFF4A1623), onErrorContainer = Color(0xFFFFD9DF),
)

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp), large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(36.dp),
)

private val Base = Typography()
private val AppType = Base.copy(
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = Base.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp),
)

/** Kumanda uygulamaları için her zaman koyu, kendi renkli tema. */
@Composable
fun MacroBlueTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, shapes = AppShapes, typography = AppType, content = content)
}

val RunningGreen = Color(0xFF34D399)
