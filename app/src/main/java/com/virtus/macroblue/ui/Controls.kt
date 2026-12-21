package com.virtus.macroblue.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Basılı tutulabilen tuş: dokununca [onDown], parmak kalkınca [onUp].
 * Bağlı cihaz tuş basılıyken kendisi tekrarlar (ses, yön tuşları gibi).
 */
@Composable
fun HoldKey(
    modifier: Modifier = Modifier,
    label: String? = null,
    icon: ImageVector? = null,
    shape: Shape = RoundedCornerShape(18.dp),
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    content: Color = MaterialTheme.colorScheme.onSurface,
    onDown: () -> Unit,
    onUp: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    Box(
        modifier
            .clip(shape)
            .background(if (pressed) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else container)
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
            if (icon != null) Icon(icon, label, tint = content)
            if (icon != null && label != null) Spacer(Modifier.height(2.dp))
            if (label != null) Text(label, color = content, fontSize = if (icon != null) 11.sp else 14.sp,
                textAlign = TextAlign.Center, maxLines = 2, lineHeight = 13.sp)
        }
    }
}
