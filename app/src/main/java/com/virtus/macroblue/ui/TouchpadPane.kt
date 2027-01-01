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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
    val isTv by hub.keyboard.tvSelected.collectAsStateWithLifecycle()
    // Dokunma noktaları ve sürükleme durumu: parmakların altında halka çizilir.
    var touches by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var dragMode by remember { mutableStateOf(false) }
    val ring = MaterialTheme.colorScheme.primary
    var air by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    if (typing) QuickTypeSheet(hub) { typing = false }
    val ctx = LocalContext.current
    // Hava faresi: telefonu sağa sola / yukarı aşağı çevirerek imleci yürütür (jiroskop).
    DisposableEffect(air) {
        val sm = ctx.getSystemService(SensorManager::class.java)
        val gyro = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        var lastT = 0L
        var ax = 0f; var ay = 0f
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                if (lastT == 0L) { lastT = e.timestamp; return }
                val dt = (e.timestamp - lastT) / 1e9f
                lastT = e.timestamp
                val k = 700f * s.touchSpeed / 1.6f * dt
                val gx = e.values[0].let { if (abs(it) < 0.03f) 0f else it }
                val gz = e.values[2].let { if (abs(it) < 0.03f) 0f else it }
                ax += -gz * k; ay += -gx * k
                val x = ax.roundToInt(); val y = ay.roundToInt()
                if (x != 0 || y != 0) { kb.mouseMove(x, y); ax -= x; ay -= y }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (air && !isTv && gyro != null) sm.registerListener(l, gyro, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm?.unregisterListener(l) }
    }

    fun click(mask: Int) {
        hub.scope.launch {
            kb.mouseButton(mask, true); delay(25); kb.mouseButton(mask, false)
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(32.dp))
                    .background(Brush.linearGradient(listOf(Brand.GlassHigh, Brand.Glass, Brand.Bg)))
                    .border(1.5.dp, Brush.linearGradient(listOf(Brand.Blue.copy(alpha = 0.6f), Brand.Violet.copy(alpha = 0.4f))), RoundedCornerShape(32.dp))
                    .drawBehind {
                        // Hafif ızgara ve parmak halkaları
                        // Nokta ızgarası ve parmak altında parlayan halka
                        val step = 28.dp.toPx()
                        val dot = Color.White.copy(alpha = 0.07f)
                        var x = step; while (x < size.width) {
                            var y = step; while (y < size.height) { drawCircle(dot, 1.4.dp.toPx(), Offset(x, y)); y += step }
                            x += step
                        }
                        touches.forEach { p ->
                            val r = 70.dp.toPx()
                            drawCircle(Brush.radialGradient(listOf((if (dragMode) Brand.Violet else Brand.Blue).copy(alpha = 0.55f), Color.Transparent), p, r), r, p)
                            drawCircle(Color.White.copy(alpha = 0.8f), 26.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                        }
                    }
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
                                    dragging = true; dragMode = true
                                    kb.mouseButton(1, true)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                var got: PointerEvent? = null
                                if (!dragging && maxPointers == 1 && travel < 12f * dens && waitMs > 0) {
                                    got = withTimeoutOrNull(waitMs) { awaitPointerEvent() }
                                    if (got == null) {
                                        dragging = true; dragMode = true
                                        kb.mouseButton(1, true)
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                }
                                val ev: PointerEvent = got ?: awaitPointerEvent()
                                ev.changes.firstOrNull()?.let { lastT = it.uptimeMillis }
                                val pressed = ev.changes.filter { it.pressed }
                                touches = pressed.map { it.position }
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
                            touches = emptyList(); dragMode = false
                            if (dragging) kb.mouseButton(1, false)
                            else if (travel < 12f * dens) {
                                if (maxPointers >= 3) click(4) else if (maxPointers == 2) click(2) else click(1)
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (touches.isEmpty()) Text(
                    if (isTv) "Kaydır: yön\nDokun: Tamam · İki parmak dokun: geri\nÜç parmak dokun: ana ekran" else "Kaydır: imleç\nDokun: tık · İki parmak dokun: sağ tık\nİki parmak kaydır: kaydırma\nBasılı tut ve kaydır: sürükle",
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                )
            }
            // Dikey kaydırma şeridi
            Box(
                Modifier.width(48.dp).fillMaxSize().glass(RoundedCornerShape(24.dp))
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
            ) { Icon(Icons.Default.UnfoldMore, "Kaydır", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!isTv) FilterChip(selected = air, onClick = { air = !air }, label = { Text("Hava faresi") },
                leadingIcon = { Icon(Icons.Default.ScreenRotation, null) })
            AssistChip(onClick = { typing = true }, label = { Text("Yaz") }, leadingIcon = { Icon(Icons.Default.Keyboard, null) })
        }
        // Dizüstü touchpad'i gibi birleşik tuş çubuğu
        Row(Modifier.fillMaxWidth().height(64.dp).glass(RoundedCornerShape(24.dp))) {
            HoldKey(Modifier.weight(2f).fillMaxSize(), if (isTv) "TAMAM" else "SOL", null, RoundedCornerShape(0.dp), container = Color.Transparent, bordered = false,
                onDown = { kb.mouseButton(1, true) }, onUp = { kb.mouseButton(1, false) })
            Box(Modifier.width(1.dp).fillMaxSize().padding(vertical = 14.dp).background(Brand.Stroke))
            HoldKey(Modifier.weight(1f).fillMaxSize(), null, if (isTv) Icons.Default.Home else Icons.Default.Mouse, RoundedCornerShape(0.dp), container = Color.Transparent, bordered = false,
                onDown = { kb.mouseButton(4, true) }, onUp = { kb.mouseButton(4, false) })
            Box(Modifier.width(1.dp).fillMaxSize().padding(vertical = 14.dp).background(Brand.Stroke))
            HoldKey(Modifier.weight(2f).fillMaxSize(), if (isTv) "GERİ" else "SAĞ", null, RoundedCornerShape(0.dp), container = Color.Transparent, bordered = false,
                onDown = { kb.mouseButton(2, true) }, onUp = { kb.mouseButton(2, false) })
        }
    }
}
