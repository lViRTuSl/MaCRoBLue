package com.virtus.macroblue.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val Dark = darkColorScheme(
    primary = Color(0xFF7CB8FF), onPrimary = Color(0xFF00315C),
    primaryContainer = Color(0xFF0B4A86), onPrimaryContainer = Color(0xFFD3E4FF),
    secondary = Color(0xFF6FE3D0), tertiary = Color(0xFFFFB86B),
    background = Color(0xFF0E1116), surface = Color(0xFF0E1116),
    surfaceContainer = Color(0xFF171B22), surfaceContainerHigh = Color(0xFF1E232C),
)
private val Light = lightColorScheme(
    primary = Color(0xFF0B61B8), secondary = Color(0xFF00897B), tertiary = Color(0xFFB86200),
)

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(26.dp),
)

@Composable
fun MacroBlueTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, shapes = AppShapes, content = content)
}

val RunningGreen = Color(0xFF34C759)
