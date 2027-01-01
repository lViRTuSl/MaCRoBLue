package com.virtus.macroblue.ui

import android.content.ClipboardManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.TextButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeyboardPane(hub: Hub) {
    val kb = hub.keyboard
    val typer = hub.typer
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var mods by remember { mutableIntStateOf(0) }
    var allKeys by remember { mutableStateOf(false) }

    /** Değiştirici seçiliyse tuşa onunla basar ve değiştiricileri bırakır. */
    fun tap(usage: Int, extra: Int = 0) { typer.key(usage, mods or extra); mods = 0 }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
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
            keyboardActions = KeyboardActions(onSend = { if (mods != 0) tap(0x28) else typer.key(0x28, fromText = true); text = "" }),
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Mod.LCTRL to "Ctrl", Mod.LSHIFT to "Shift", Mod.LALT to "Alt", Mod.LGUI to "Win").forEach { (m, l) ->
                Tile(l, selected = mods and m != 0) { mods = mods xor m }
            }
            Tile("Temizle") { text = "" }
        }
        KeyRow {
            Key("Esc") { tap(0x29) }; Key("Tab") { tap(0x2B) }
            Key(null, Icons.Default.Backspace) { tap(0x2A) }; Key("Del") { tap(0x4C) }
            Key(null, Icons.Default.KeyboardReturn) { if (mods != 0) tap(0x28) else typer.key(0x28, fromText = true) }
        }
        KeyRow {
            Key("Home") { tap(0x4A) }; Key(null, Icons.Default.KeyboardArrowUp) { tap(0x52) }; Key("End") { tap(0x4D) }
            Key("PgUp") { tap(0x4B) }
        }
        KeyRow {
            Key(null, Icons.Default.KeyboardArrowLeft) { tap(0x50) }; Key(null, Icons.Default.KeyboardArrowDown) { tap(0x51) }
            Key(null, Icons.Default.KeyboardArrowRight) { tap(0x4F) }; Key("PgDn") { tap(0x4E) }
        }
        Spacer(Modifier.weight(1f))
        // Sık kullanılanlar; tümü "Tüm kısayollar" panelinde
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("Kopyala") { typer.key(0x06, Mod.LCTRL) }
            Tile("Yapıştır") { typer.key(0x19, Mod.LCTRL) }
            Tile("Geri al") { typer.key(0x1D, Mod.LCTRL) }
            Tile("Alt+Tab") { typer.key(0x2B, Mod.LALT) }
            Tile("Masaüstü") { typer.key(0x07, Mod.LGUI) }
        }
        Tile("Tüm kısayollar, F tuşları, sayı tuşları", Icons.Default.Apps, selected = true) { allKeys = true }
    }
    if (allKeys) ModalBottomSheet(onDismissRequest = { allKeys = false }, containerColor = Brand.Glass) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SectionTitle("F tuşları")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..12).forEach { n -> Tile("F$n") { tap(0x39 + n) } }
                Tile("PrtSc") { tap(0x46) }
                Tile("Insert") { tap(0x49) }
            }
            var numpad by remember { mutableStateOf(false) }
            var confirmOff by remember { mutableStateOf(false) }
            ShortcutGroup("Düzenleme", listOf(
                "Kopyala" to (0x06 to Mod.LCTRL), "Yapıştır" to (0x19 to Mod.LCTRL), "Kes" to (0x1B to Mod.LCTRL),
                "Geri al" to (0x1D to Mod.LCTRL), "Yinele" to (0x1C to Mod.LCTRL), "Tümünü seç" to (0x04 to Mod.LCTRL),
                "Kaydet" to (0x16 to Mod.LCTRL), "Bul" to (0x09 to Mod.LCTRL),
            ), typer)
            ShortcutGroup("Tarayıcı", listOf(
                "Geri" to (0x50 to Mod.LALT), "İleri" to (0x4F to Mod.LALT), "Yenile" to (0x3E to 0),
                "Yeni sekme" to (0x17 to Mod.LCTRL), "Sekmeyi kapat" to (0x1A to Mod.LCTRL),
                "Sonraki sekme" to (0x2B to Mod.LCTRL), "Tam ekran" to (0x44 to 0), "Yakınlaştır" to (0x2E to Mod.LCTRL),
                "Uzaklaştır" to (0x2D to Mod.LCTRL),
            ), typer)
            ShortcutGroup("Sunum", listOf(
                "Başlat" to (0x3E to 0), "Sonraki" to (0x4E to 0), "Önceki" to (0x4B to 0),
                "Siyah ekran" to (0x05 to 0), "Bitir" to (0x29 to 0),
            ), typer)
            ShortcutGroup("Pencere", listOf(
                "Alt+Tab" to (0x2B to Mod.LALT), "Masaüstü" to (0x07 to Mod.LGUI), "Görev görünümü" to (0x2B to Mod.LGUI),
                "Pencereyi kapat" to (0x3D to Mod.LALT), "Sola yasla" to (0x50 to Mod.LGUI), "Sağa yasla" to (0x4F to Mod.LGUI),
                "Büyüt" to (0x52 to Mod.LGUI), "Başlat menüsü" to (0 to Mod.LGUI), "Dosya gezgini" to (0x08 to Mod.LGUI),
                "Görev yöneticisi" to (0x29 to (Mod.LCTRL or Mod.LSHIFT)),
            ), typer)
            SectionTitle("Bilgisayar")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile("Kilitle", Icons.Default.Lock) { typer.key(0x0F, Mod.LGUI) }
                Tile("Uyku", Icons.Default.Bedtime) { hub.scope.launch { kb.system(1, true); delay(60); kb.system(1, false) } }
                Tile("Kapat", Icons.Default.PowerSettingsNew) { confirmOff = true }
                Tile("Sayı tuşları", Icons.Default.Dialpad, selected = numpad) { numpad = !numpad }
            }
            if (numpad) {
                listOf(listOf("7" to 0x5F, "8" to 0x60, "9" to 0x61, "/" to 0x54), listOf("4" to 0x5C, "5" to 0x5D, "6" to 0x5E, "*" to 0x55),
                    listOf("1" to 0x59, "2" to 0x5A, "3" to 0x5B, "-" to 0x56), listOf("0" to 0x62, "," to 0x63, "Enter" to 0x58, "+" to 0x57),
                ).forEach { row -> KeyRow { row.forEach { (l, u) -> Key(l) { tap(u) } } } }
            }
            if (confirmOff) AlertDialog(
                onDismissRequest = { confirmOff = false },
                title = { Text("Bilgisayar kapatılsın mı?") },
                text = { Text("Bağlı bilgisayara kapatma tuşu gönderilir; ne yapacağı bilgisayarın güç ayarına bağlıdır.") },
                confirmButton = { TextButton(onClick = {
                    confirmOff = false
                    hub.scope.launch { kb.system(0, true); delay(60); kb.system(0, false) }
                }) { Text("Kapat") } },
                dismissButton = { TextButton(onClick = { confirmOff = false }) { Text("Vazgeç") } },
            )
            Tile("Telefon panosundaki metni yaz", Icons.Default.ContentPaste) {
                val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip
                    ?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                if (clip.isNotEmpty()) typer.type(clip)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(58.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

@Composable
private fun RowScope.Key(label: String?, icon: ImageVector? = null, onTap: () -> Unit) =
    HoldKey(Modifier.weight(1f).fillMaxSize(), label, icon, onDown = onTap, onUp = {})

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutGroup(title: String, items: List<Pair<String, Pair<Int, Int>>>, typer: com.virtus.macroblue.hid.Typer) {
    SectionTitle(title)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (l, k) -> Tile(l) { typer.key(k.first, k.second) } }
    }
}

/** Cam görünümlü kısayol kutucuğu. */
@Composable
fun Tile(label: String, icon: ImageVector? = null, selected: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.clip(shape).then(if (selected) Modifier.background(Brand.gradient) else Modifier.background(Brand.Glass))
            .border(1.dp, Brand.stroke, shape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, modifier = Modifier.size(18.dp), tint = if (selected) Color.White else Brand.Blue); Spacer(Modifier.width(6.dp)) }
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface)
    }
}
