package com.virtus.macroblue.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Cam görünümlü, basılı tutulabilen tuş: dokununca [onDown], parmak kalkınca [onUp].
 * Basınca küçülür, parlar ve titreşir. Bağlı cihaz tuş basılıyken kendisi tekrarlar.
 */
@Composable
fun HoldKey(
    modifier: Modifier = Modifier,
    label: String? = null,
    icon: ImageVector? = null,
    shape: Shape = RoundedCornerShape(20.dp),
    container: Color = Brand.Glass,
    content: Color = MaterialTheme.colorScheme.onSurface,
    brush: Brush? = null,
    bordered: Boolean = true,
    iconSize: Int = 24,
    onDown: () -> Unit,
    onUp: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.5f, stiffness = 900f), label = "k")
    Box(
        modifier
            .scale(scale)
            .clip(shape)
            .background(brush ?: SolidColor(container))
            .then(if (bordered) Modifier.border(1.dp, Brand.stroke, shape) else Modifier)
            .then(if (pressed) Modifier.background(Brand.soft) else Modifier)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    pressed = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    down()
                    try { tryAwaitRelease() } finally { up(); pressed = false }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(4.dp)) {
            if (icon != null) Icon(icon, label, tint = content, modifier = Modifier.size(iconSize.dp))
            if (icon != null && label != null) Spacer(Modifier.height(3.dp))
            if (label != null) Text(label, color = content.copy(alpha = if (icon != null) 0.75f else 1f),
                fontSize = if (icon != null) 11.sp else 15.sp, fontWeight = if (icon != null) FontWeight.Medium else FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 2, lineHeight = 13.sp)
        }
    }
}

/** Bölüm başlığı: küçük, aralıklı büyük harf. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(java.util.Locale("tr")), style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp))

/** Cam kart zemini. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(28.dp)) =
    this.clip(shape).background(Brand.Glass).border(1.dp, Brand.stroke, shape)
