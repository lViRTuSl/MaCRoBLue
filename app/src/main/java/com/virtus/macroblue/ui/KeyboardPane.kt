package com.virtus.macroblue.ui

import android.content.ClipboardManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.virtus.macroblue.Hub
import com.virtus.macroblue.hid.KeyNames
import com.virtus.macroblue.hid.Mod

/** Klavye: yazılan metin anında gönderilir; özel tuşlar, değiştiriciler ve hazır kısayollar. */
@Composable
fun KeyboardPane(hub: Hub) {
    val kb = hub.keyboard
    val typer = hub.typer
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var mods by remember { mutableIntStateOf(0) }

    /** Değiştirici seçiliyse tuşa onunla basar ve değiştiricileri bırakır. */
    fun tap(usage: Int, extra: Int = 0) { typer.key(usage, mods or extra); mods = 0 }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { new ->
                if (mods != 0 && new.length == text.length + 1 && new.startsWith(text)) {
                    // Değiştirici seçiliyken tek harf: kısayol olarak gönder (ör. Ctrl + C).
                    KeyNames.charStroke(new.last().lowercaseChar(), hub.layout)?.let { tap(it.usage, it.mods) }
                    return@OutlinedTextField
                }
                val p = text.commonPrefixWith(new).length
                val del = text.length - p
                if (del > 0) typer.backspace(del)
                if (new.length > p) typer.type(new.substring(p))
                text = new
            },
            label = { Text("Buraya yazın, anında gönderilir") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { tap(0x28); text = "" }),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Mod.LCTRL to "Ctrl", Mod.LSHIFT to "Shift", Mod.LALT to "Alt", Mod.LGUI to "Win").forEach { (m, l) ->
                FilterChip(selected = mods and m != 0, onClick = { mods = mods xor m }, label = { Text(l) })
            }
            AssistChip(onClick = { text = "" }, label = { Text("Temizle") })
        }
        KeyRow {
            Key("Esc") { tap(0x29) }; Key("Tab") { tap(0x2B) }
            Key(null, Icons.Default.Backspace) { tap(0x2A) }; Key("Del") { tap(0x4C) }
            Key(null, Icons.Default.KeyboardReturn) { tap(0x28) }
        }
        KeyRow {
            Key("Home") { tap(0x4A) }; Key(null, Icons.Default.KeyboardArrowUp) { tap(0x52) }; Key("End") { tap(0x4D) }
            Key("PgUp") { tap(0x4B) }
        }
        KeyRow {
            Key(null, Icons.Default.KeyboardArrowLeft) { tap(0x50) }; Key(null, Icons.Default.KeyboardArrowDown) { tap(0x51) }
            Key(null, Icons.Default.KeyboardArrowRight) { tap(0x4F) }; Key("PgDn") { tap(0x4E) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..12).forEach { n -> AssistChip(onClick = { tap(0x39 + n) }, label = { Text("F$n") }) }
            AssistChip(onClick = { tap(0x46) }, label = { Text("PrtSc") })
            AssistChip(onClick = { tap(0x49) }, label = { Text("Insert") })
        }
        Text("Kısayollar", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "Kopyala" to (0x06 to Mod.LCTRL), "Yapıştır" to (0x19 to Mod.LCTRL), "Kes" to (0x1B to Mod.LCTRL),
                "Geri al" to (0x1D to Mod.LCTRL), "Tümünü seç" to (0x04 to Mod.LCTRL), "Kaydet" to (0x16 to Mod.LCTRL),
                "Alt+Tab" to (0x2B to Mod.LALT), "Pencereyi kapat" to (0x3D to Mod.LALT), "Masaüstü" to (0x07 to Mod.LGUI),
                "Başlat" to (0 to Mod.LGUI), "Görev yöneticisi" to (0x29 to (Mod.LCTRL or Mod.LSHIFT)),
                "Kilitle" to (0x0F to Mod.LGUI),
            ).forEach { (l, k) -> AssistChip(onClick = { typer.key(k.first, k.second) }, label = { Text(l) }) }
        }
        AssistChip(
            onClick = {
                val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip
                    ?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                if (clip.isNotEmpty()) typer.type(clip)
            },
            leadingIcon = { Icon(Icons.Default.ContentPaste, null) },
            label = { Text("Telefon panosundaki metni yaz") },
        )
    }
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun RowScope.Key(label: String?, icon: ImageVector? = null, onTap: () -> Unit) =
    HoldKey(Modifier.weight(1f).fillMaxSize(), label, icon, onDown = onTap, onUp = {})
