package com.virtus.macroblue.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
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

/**
 * Uzaktan kumanda: kaydırma gerektirmeden tek ekrana sığar, gerçek bir kumanda gibi dizilir.
 * Üstte sistem tuşları, ortada (kalan alanı dolduran) yön halkası, altında ses/kanal ve medya.
 * Ek tuşlar "Daha fazla" panelinde.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RemotePane(hub: Hub, swipeMode: Boolean) {
    val kb = hub.keyboard
    val c = MaterialTheme.colorScheme
    var typing by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    if (typing) QuickTypeSheet(hub) { typing = false }

    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp), contentAlignment = Alignment.TopCenter) {
        val compact = maxHeight < 560.dp
        val gap = if (compact) 8.dp else 12.dp
        Column(Modifier.widthIn(max = 480.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
            // Sistem tuşları
            Row(Modifier.fillMaxWidth().height(52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HoldKey(Modifier.weight(1f).fillMaxHeight(), null, Icons.Default.PowerSettingsNew, CircleShape,
                    container = c.errorContainer, content = c.onErrorContainer,
                    onDown = { kb.consumer(Media.POWER, true) }, onUp = { kb.consumer(Media.POWER, false) })
                M(kb, null, Icons.Default.Home, Media.HOME, Modifier.fillMaxHeight(), CircleShape)
                M(kb, null, Icons.Default.ArrowBack, Media.BACK, Modifier.fillMaxHeight(), CircleShape)
                M(kb, null, Icons.Default.Menu, Media.MENU, Modifier.fillMaxHeight(), CircleShape)
                HoldKey(Modifier.weight(1f).fillMaxHeight(), null, Icons.Default.MoreHoriz, CircleShape,
                    brush = Brand.soft, onDown = { more = true }, onUp = {})
            }

            // Yön: kalan yüksekliği doldurur, kare kalır
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val pad = Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true)
                if (swipeMode) SwipePad(hub, pad)
                else Box(
                    pad.clip(CircleShape)
                        .background(Brush.radialGradient(listOf(Brand.GlassHigh, Brand.Glass, Brand.Bg)))
                        .border(1.dp, Brand.stroke, CircleShape),
                ) {
                    val arrow = Modifier.fillMaxSize(0.3f)
                    K(kb, Modifier.align(Alignment.TopCenter).then(arrow), null, Icons.Default.KeyboardArrowUp, 0x52, CircleShape)
                    K(kb, Modifier.align(Alignment.BottomCenter).then(arrow), null, Icons.Default.KeyboardArrowDown, 0x51, CircleShape)
                    K(kb, Modifier.align(Alignment.CenterStart).then(arrow), null, Icons.Default.KeyboardArrowLeft, 0x50, CircleShape)
                    K(kb, Modifier.align(Alignment.CenterEnd).then(arrow), null, Icons.Default.KeyboardArrowRight, 0x4F, CircleShape)
                    HoldKey(
                        Modifier.align(Alignment.Center).fillMaxSize(0.38f), "OK", null, CircleShape,
                        brush = Brand.gradient, content = Color.White,
                        onDown = { kb.press(0x28, 0) }, onUp = { kb.release(0x28, 0) },
                    )
                }
            }

            // Ses ve kanal rocker'ları, ortada oynat/duraklat ve sessiz
            Row(Modifier.fillMaxWidth().height(if (compact) 128.dp else 156.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Rocker(kb, Modifier.weight(1f), "SES", Media.VOL_UP, Icons.Default.Add, Media.VOL_DOWN, Icons.Default.Remove)
                Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HoldKey(Modifier.weight(1.4f).fillMaxWidth(), null, Icons.Default.PlayArrow,
                        brush = Brand.gradient, content = Color.White, iconSize = 36,
                        onDown = { kb.consumer(Media.PLAY_PAUSE, true) }, onUp = { kb.consumer(Media.PLAY_PAUSE, false) })
                    HoldKey(Modifier.weight(1f).fillMaxWidth(), null, Icons.Default.VolumeOff,
                        onDown = { kb.consumer(Media.MUTE, true) }, onUp = { kb.consumer(Media.MUTE, false) })
                }
                Rocker(kb, Modifier.weight(1f), "KANAL", Media.CH_UP, Icons.Default.KeyboardArrowUp, Media.CH_DOWN, Icons.Default.KeyboardArrowDown)
            }

            // Medya
            Row(Modifier.fillMaxWidth().height(52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                M(kb, null, Icons.Default.FastRewind, Media.REWIND, Modifier.fillMaxHeight())
                M(kb, null, Icons.Default.SkipPrevious, Media.PREV, Modifier.fillMaxHeight())
                M(kb, null, Icons.Default.SkipNext, Media.NEXT, Modifier.fillMaxHeight())
                M(kb, null, Icons.Default.FastForward, Media.FFWD, Modifier.fillMaxHeight())
            }
        }
    }

    if (more) ModalBottomSheet(onDismissRequest = { more = false }, containerColor = Brand.Glass) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionTitle("Yön alanı")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile("Yön tuşları", Icons.Default.Gamepad, selected = !swipeMode) { hub.store.updateSettings { it.copy(swipeRemote = false) } }
                Tile("Kaydırma", Icons.Default.Swipe, selected = swipeMode) { hub.store.updateSettings { it.copy(swipeRemote = true) } }
                Tile("Yaz", Icons.Default.Keyboard) { more = false; typing = true }
            }
            SectionTitle("Ek tuşlar")
            Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                K(kb, Modifier.weight(1f).fillMaxHeight(), "Esc", null, 0x29)
                K(kb, Modifier.weight(1f).fillMaxHeight(), "Tab", null, 0x2B)
                M(kb, "Ara", Icons.Default.Search, Media.SEARCH, Modifier.fillMaxHeight())
                M(kb, "Durdur", Icons.Default.Stop, Media.STOP, Modifier.fillMaxHeight())
            }
            Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                M(kb, "Işık −", Icons.Default.BrightnessLow, Media.BRIGHT_DOWN, Modifier.fillMaxHeight())
                M(kb, "Işık +", Icons.Default.BrightnessHigh, Media.BRIGHT_UP, Modifier.fillMaxHeight())
                M(kb, "İleri", Icons.Default.ArrowForward, Media.FORWARD, Modifier.fillMaxHeight())
                K(kb, Modifier.weight(1f).fillMaxHeight(), "Boşluk", null, 0x2C)
            }
            Spacer(Modifier.height(12.dp))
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
private fun RowScope.M(kb: HidKeyboard, label: String?, icon: ImageVector?, usage: Int, extra: Modifier = Modifier.height(64.dp),
                       shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(20.dp)) =
    HoldKey(Modifier.weight(1f).then(extra), label, icon, shape, onDown = { kb.consumer(usage, true) }, onUp = { kb.consumer(usage, false) })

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
