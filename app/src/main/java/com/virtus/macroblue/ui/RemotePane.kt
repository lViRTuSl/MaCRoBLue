package com.virtus.macroblue.ui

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

/** Uzaktan kumanda: yön tuşları, Tamam, geri, ana sayfa, ses, kanal ve medya tuşları. */
@Composable
fun RemotePane(hub: Hub) {
    val kb = hub.keyboard

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            M(kb, "Güç", Icons.Default.PowerSettingsNew, Media.POWER)
            M(kb, "Ana sayfa", Icons.Default.Home, Media.HOME)
            M(kb, "Geri", Icons.Default.ArrowBack, Media.BACK)
            M(kb, "Menü", Icons.Default.Menu, Media.MENU)
        }
        // Yön tuşları ve Tamam
        Box(Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f).padding(4.dp)) {
            val c = MaterialTheme.colorScheme
            K(kb, Modifier.align(Alignment.TopCenter).size(84.dp), null, Icons.Default.KeyboardArrowUp, 0x52)
            K(kb, Modifier.align(Alignment.BottomCenter).size(84.dp), null, Icons.Default.KeyboardArrowDown, 0x51)
            K(kb, Modifier.align(Alignment.CenterStart).size(84.dp), null, Icons.Default.KeyboardArrowLeft, 0x50)
            K(kb, Modifier.align(Alignment.CenterEnd).size(84.dp), null, Icons.Default.KeyboardArrowRight, 0x4F)
            HoldKey(
                Modifier.align(Alignment.Center).size(104.dp), "Tamam", null, CircleShape,
                container = c.primary, content = c.onPrimary,
                onDown = { kb.press(0x28, 0) }, onUp = { kb.release(0x28, 0) },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            M(kb, "Ses −", Icons.Default.VolumeDown, Media.VOL_DOWN)
            M(kb, "Sessiz", Icons.Default.VolumeOff, Media.MUTE)
            M(kb, "Ses +", Icons.Default.VolumeUp, Media.VOL_UP)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            M(kb, "Kanal −", Icons.Default.ExpandMore, Media.CH_DOWN)
            M(kb, "Oynat / Duraklat", Icons.Default.PlayArrow, Media.PLAY_PAUSE)
            M(kb, "Kanal +", Icons.Default.ExpandLess, Media.CH_UP)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            M(kb, "Geri sar", Icons.Default.FastRewind, Media.REWIND)
            M(kb, "Önceki", Icons.Default.SkipPrevious, Media.PREV)
            M(kb, "Durdur", Icons.Default.Stop, Media.STOP)
            M(kb, "Sonraki", Icons.Default.SkipNext, Media.NEXT)
            M(kb, "İleri sar", Icons.Default.FastForward, Media.FFWD)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            K(kb, Modifier.weight(1f).height(56.dp), "Esc", null, 0x29)
            K(kb, Modifier.weight(1f).height(56.dp), "Tab", null, 0x2B)
            M(kb, "Ara", Icons.Default.Search, Media.SEARCH)
            M(kb, "Parlaklık −", Icons.Default.BrightnessLow, Media.BRIGHT_DOWN)
            M(kb, "Parlaklık +", Icons.Default.BrightnessHigh, Media.BRIGHT_UP)
        }
    }
}

@Composable
private fun RowScope.M(kb: HidKeyboard, label: String, icon: ImageVector?, usage: Int) =
    HoldKey(Modifier.weight(1f).height(64.dp), label, icon, onDown = { kb.consumer(usage, true) }, onUp = { kb.consumer(usage, false) })

@Composable
private fun K(kb: HidKeyboard, modifier: Modifier, label: String?, icon: ImageVector?, usage: Int) =
    HoldKey(modifier, label, icon, onDown = { kb.press(usage, 0) }, onUp = { kb.release(usage, 0) })
