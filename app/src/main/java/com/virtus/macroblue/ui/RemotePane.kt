package com.virtus.macroblue.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.abs
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.virtus.macroblue.Hub
import com.virtus.macroblue.hid.HidKeyboard

/** Medya / kumanda (Consumer Control) kullanım kodları. */
object Media {
    const val POWER = 0x30
    const val MENU = 0x40
    const val BRIGHT_UP = 0x6F
    const val BRIGHT_DOWN = 0x70
    const val CH_UP = 0x9C
    const val CH_DOWN = 0x9D
    const val FFWD = 0xB3
    const val REWIND = 0xB4
    const val NEXT = 0xB5
    const val PREV = 0xB6
    const val STOP = 0xB7
    const val PLAY_PAUSE = 0xCD
    const val MUTE = 0xE2
    const val VOL_UP = 0xE9
    const val VOL_DOWN = 0xEA
    const val SEARCH = 0x221
    const val HOME = 0x223
    const val BACK = 0x224
    const val FORWARD = 0x225
}

/** Uzaktan kumanda: üstte sistem tuşları, ortada yön halkası, altında ses/kanal rocker'ları ve medya tuşları. */
@Composable
fun RemotePane(hub: Hub, swipeMode: Boolean) {
    val kb = hub.keyboard
    val c = MaterialTheme.colorScheme
    var typing by remember { mutableStateOf(false) }
    if (typing) QuickTypeSheet(hub) { typing = false }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HoldKey(Modifier.weight(1f).height(60.dp), "Güç", Icons.Default.PowerSettingsNew,
                    container = c.errorContainer, content = c.onErrorContainer,
                    onDown = { kb.consumer(Media.POWER, true) }, onUp = { kb.consumer(Media.POWER, false) })
                M(kb, "Ana sayfa", Icons.Default.Home, Media.HOME)
                M(kb, "Geri", Icons.Default.ArrowBack, Media.BACK)
                M(kb, "Menü", Icons.Default.Menu, Media.MENU)
            }

            // Yön: tuş halkası ya da kaydırma alanı (TV kumandalarındaki gibi)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !swipeMode, onClick = { hub.store.updateSettings { it.copy(swipeRemote = false) } },
                    label = { Text("Yön tuşları") }, leadingIcon = { Icon(Icons.Default.Gamepad, null) })
                FilterChip(selected = swipeMode, onClick = { hub.store.updateSettings { it.copy(swipeRemote = true) } },
                    label = { Text("Kaydırma") }, leadingIcon = { Icon(Icons.Default.Swipe, null) })
                Spacer(Modifier.weight(1f))
                AssistChip(onClick = { typing = true }, label = { Text("Yaz") }, leadingIcon = { Icon(Icons.Default.Keyboard, null) })
            }
            if (swipeMode) SwipePad(hub, Modifier.align(Alignment.CenterHorizontally).widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f))
            else Box(
                Modifier.align(Alignment.CenterHorizontally).widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f)
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Brand.GlassHigh, Brand.Glass, Brand.Bg)))
                    .border(1.dp, Brand.stroke, CircleShape),
            ) {
                val arrow = Modifier.size(88.dp)
                K(kb, Modifier.align(Alignment.TopCenter).then(arrow), null, Icons.Default.KeyboardArrowUp, 0x52, CircleShape)
                K(kb, Modifier.align(Alignment.BottomCenter).then(arrow), null, Icons.Default.KeyboardArrowDown, 0x51, CircleShape)
                K(kb, Modifier.align(Alignment.CenterStart).then(arrow), null, Icons.Default.KeyboardArrowLeft, 0x50, CircleShape)
                K(kb, Modifier.align(Alignment.CenterEnd).then(arrow), null, Icons.Default.KeyboardArrowRight, 0x4F, CircleShape)
                HoldKey(
                    Modifier.align(Alignment.Center).size(112.dp), "TAMAM", null, CircleShape,
                    brush = Brand.gradient, content = Color.White,
                    onDown = { kb.press(0x28, 0) }, onUp = { kb.release(0x28, 0) },
                )
            }

            // Ses ve kanal: kumandadaki gibi dikey rocker'lar, ortada oynat/duraklat
            Row(Modifier.fillMaxWidth().height(196.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Rocker(kb, Modifier.weight(1f), "SES", Media.VOL_UP, Icons.Default.Add, Media.VOL_DOWN, Icons.Default.Remove)
                Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HoldKey(Modifier.weight(1.3f).fillMaxWidth(), "Oynat / Duraklat", Icons.Default.PlayArrow,
                        brush = Brand.gradient, content = Color.White, iconSize = 34,
                        onDown = { kb.consumer(Media.PLAY_PAUSE, true) }, onUp = { kb.consumer(Media.PLAY_PAUSE, false) })
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        M(kb, "Sessiz", Icons.Default.VolumeOff, Media.MUTE, Modifier.fillMaxHeight())
                        M(kb, "Durdur", Icons.Default.Stop, Media.STOP, Modifier.fillMaxHeight())
                    }
                }
                Rocker(kb, Modifier.weight(1f), "KANAL", Media.CH_UP, Icons.Default.KeyboardArrowUp, Media.CH_DOWN, Icons.Default.KeyboardArrowDown)
            }

            Section("Medya")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                M(kb, "Geri sar", Icons.Default.FastRewind, Media.REWIND)
                M(kb, "Önceki", Icons.Default.SkipPrevious, Media.PREV)
                M(kb, "Sonraki", Icons.Default.SkipNext, Media.NEXT)
                M(kb, "İleri sar", Icons.Default.FastForward, Media.FFWD)
            }
            Section("Diğer")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                K(kb, Modifier.weight(1f).height(56.dp), "Esc", null, 0x29)
                K(kb, Modifier.weight(1f).height(56.dp), "Tab", null, 0x2B)
                M(kb, "Ara", Icons.Default.Search, Media.SEARCH, Modifier.height(56.dp))
                M(kb, "Işık −", Icons.Default.BrightnessLow, Media.BRIGHT_DOWN, Modifier.height(56.dp))
                M(kb, "Işık +", Icons.Default.BrightnessHigh, Media.BRIGHT_UP, Modifier.height(56.dp))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Section(title: String) = SectionTitle(title)

/** Dikey çift tuş (üst/alt), ortada etiket: ses ve kanal için. */
@Composable
private fun Rocker(kb: HidKeyboard, modifier: Modifier, title: String, up: Int, upIcon: ImageVector, down: Int, downIcon: ImageVector) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxHeight().glass(RoundedCornerShape(28.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HoldKey(Modifier.weight(1f).fillMaxWidth(), null, upIcon, RoundedCornerShape(28.dp), container = Color.Transparent, bordered = false, iconSize = 30,
            onDown = { kb.consumer(up, true) }, onUp = { kb.consumer(up, false) })
        Text(title, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        HoldKey(Modifier.weight(1f).fillMaxWidth(), null, downIcon, RoundedCornerShape(28.dp), container = Color.Transparent, bordered = false, iconSize = 30,
            onDown = { kb.consumer(down, true) }, onUp = { kb.consumer(down, false) })
    }
}

@Composable
private fun RowScope.M(kb: HidKeyboard, label: String, icon: ImageVector?, usage: Int, extra: Modifier = Modifier.height(64.dp)) =
    HoldKey(Modifier.weight(1f).then(extra), label, icon, onDown = { kb.consumer(usage, true) }, onUp = { kb.consumer(usage, false) })

@Composable
private fun K(kb: HidKeyboard, modifier: Modifier, label: String?, icon: ImageVector?, usage: Int,
              shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(18.dp)) =
    HoldKey(modifier, label, icon, shape, container = if (shape == CircleShape) Color.Transparent else Brand.Glass, bordered = shape != CircleShape,
        iconSize = if (shape == CircleShape) 40 else 24,
        onDown = { kb.press(usage, 0) }, onUp = { kb.release(usage, 0) })

/** Kaydırma alanı: kaydırma yönünde yön tuşu (uzun kaydırmada tekrar), dokunma Tamam. */
@Composable
private fun SwipePad(hub: Hub, modifier: Modifier) {
    val haptic = LocalHapticFeedback.current
    val c = MaterialTheme.colorScheme
    var last by remember { mutableStateOf<ImageVector?>(null) }
    Box(
        modifier.glass(RoundedCornerShape(36.dp)).background(Brush.radialGradient(listOf(Brand.Blue.copy(alpha = 0.12f), Color.Transparent)))
            .pointerInput(Unit) {
                val step = 56.dp.toPx()
                val slop = 12.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var acc = Offset.Zero
                    var moved = false
                    var sent = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        acc += ch.position - ch.previousPosition
                        if (acc.getDistance() > slop) moved = true
                        if (abs(acc.x) >= step || abs(acc.y) >= step) {
                            val horiz = abs(acc.x) > abs(acc.y)
                            val (u, icon) = when {
                                horiz && acc.x > 0 -> 0x4F to Icons.Default.KeyboardArrowRight
                                horiz -> 0x50 to Icons.Default.KeyboardArrowLeft
                                acc.y > 0 -> 0x51 to Icons.Default.KeyboardArrowDown
                                else -> 0x52 to Icons.Default.KeyboardArrowUp
                            }
                            hub.typer.key(u)
                            last = icon
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            acc = Offset.Zero
                            sent = true
                        }
                        ch.consume()
                    }
                    if (!moved && !sent) {
                        hub.typer.key(0x28)
                        last = Icons.Default.RadioButtonChecked
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            last?.let { Icon(it, null, tint = c.primary, modifier = Modifier.size(56.dp)) }
            Text("Kaydır: yön · Dokun: Tamam", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
    }
}
