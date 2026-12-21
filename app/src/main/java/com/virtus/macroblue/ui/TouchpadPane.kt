package com.virtus.macroblue.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.virtus.macroblue.Hub
import com.virtus.macroblue.macro.AppSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Touchpad: tek parmak imleç, dokunma sol tık, iki parmakla dokunma sağ tık, iki parmak kaydırma,
 * basılı tutup kaydırma sürükleme. Sağdaki şerit dikey kaydırma içindir.
 */
@Composable
fun TouchpadPane(hub: Hub, settings: AppSettings) {
    val kb = hub.keyboard
    val haptic = LocalHapticFeedback.current
    val s by rememberUpdatedState(settings)

    fun click(mask: Int) {
        hub.scope.launch {
            kb.mouseButton(mask, true); delay(25); kb.mouseButton(mask, false)
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .pointerInput(Unit) {
                        val dens = density
                        awaitEachGesture {
                            val first = awaitFirstDown(requireUnconsumed = false)
                            val t0 = first.uptimeMillis
                            var maxPointers = 1
                            var travel = 0f
                            var dragging = false
                            var ax = 0f; var ay = 0f; var aw = 0f; var ap = 0f
                            var lastT = t0
                            while (true) {
                                // Hareket etmeden 450 ms basılı tutulursa sürükleme modu (sol tuş basılı).
                                val waitMs = 450L - (lastT - t0)
                                if (!dragging && maxPointers == 1 && travel < 12f * dens && waitMs <= 0) {
                                    dragging = true
                                    kb.mouseButton(1, true)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                var got: PointerEvent? = null
                                if (!dragging && maxPointers == 1 && travel < 12f * dens && waitMs > 0) {
                                    got = withTimeoutOrNull(waitMs) { awaitPointerEvent() }
                                    if (got == null) {
                                        dragging = true
                                        kb.mouseButton(1, true)
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                }
                                val ev: PointerEvent = got ?: awaitPointerEvent()
                                ev.changes.firstOrNull()?.let { lastT = it.uptimeMillis }
                                val pressed = ev.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                maxPointers = max(maxPointers, pressed.size)
                                var dx = 0f; var dy = 0f
                                pressed.forEach { c -> val d = c.position - c.previousPosition; dx += d.x; dy += d.y }
                                dx /= pressed.size; dy /= pressed.size
                                travel += abs(dx) + abs(dy)
                                if (pressed.size >= 2) {
                                    // İki parmak: kaydırma (40 dp başına bir tık, hıza göre).
                                    val k = s.scrollSpeed / (40f * dens) * (if (s.naturalScroll) 1f else -1f)
                                    aw += dy * k; ap += -dx * k
                                    val w = aw.toInt(); val p = ap.toInt()
                                    if (w != 0 || p != 0) { kb.mouseMove(0, 0, -w, -p); aw -= w; ap -= p }
                                } else if (maxPointers == 1) {
                                    // İvmeli imleç: yavaş hareket hassas, hızlı hareket uzağa.
                                    val v = hypot(dx, dy) / dens
                                    val gain = s.touchSpeed * (0.6f + min(v / 6f, 2.4f))
                                    ax += dx / dens * gain; ay += dy / dens * gain
                                    val x = ax.roundToInt(); val y = ay.roundToInt()
                                    if (x != 0 || y != 0) { kb.mouseMove(x, y); ax -= x; ay -= y }
                                }
                                ev.changes.forEach { it.consume() }
                            }
                            if (dragging) kb.mouseButton(1, false)
                            else if (travel < 12f * dens) {
                                if (maxPointers >= 3) click(4) else if (maxPointers == 2) click(2) else click(1)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Kaydır: imleç\nDokun: tık · İki parmak dokun: sağ tık\nİki parmak kaydır: kaydırma\nBasılı tut ve kaydır: sürükle",
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                )
            }
            // Dikey kaydırma şeridi
            Box(
                Modifier.width(44.dp).fillMaxSize().clip(RoundedCornerShape(22.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .pointerInput(Unit) {
                        val dens = density
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var aw = 0f
                            while (true) {
                                val ev = awaitPointerEvent()
                                val c = ev.changes.firstOrNull { it.pressed } ?: break
                                val dy = (c.position - c.previousPosition).y
                                aw += dy * s.scrollSpeed / (30f * dens) * (if (s.naturalScroll) 1f else -1f)
                                val w = aw.toInt()
                                if (w != 0) { kb.mouseMove(0, 0, -w); aw -= w }
                                c.consume()
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Text("⇕", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HoldKey(Modifier.weight(2f).fillMaxSize(), "Sol", null, onDown = { kb.mouseButton(1, true) }, onUp = { kb.mouseButton(1, false) })
            HoldKey(Modifier.weight(1f).fillMaxSize(), "Orta", null, onDown = { kb.mouseButton(4, true) }, onUp = { kb.mouseButton(4, false) })
            HoldKey(Modifier.weight(2f).fillMaxSize(), "Sağ", null, onDown = { kb.mouseButton(2, true) }, onUp = { kb.mouseButton(2, false) })
        }
    }
}
