package com.virtus.macroblue.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.virtus.macroblue.Hub
import com.virtus.macroblue.PAIR_NAME
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.virtus.macroblue.tv.TV_PREFIX
import com.virtus.macroblue.tv.TvFound
import com.virtus.macroblue.tv.TvPair
import com.virtus.macroblue.hid.DeviceKind
import com.virtus.macroblue.hid.HidState
import com.virtus.macroblue.hid.HidStatus
import com.virtus.macroblue.macro.SavedDevice

fun kindIcon(kind: String): ImageVector = when (kind) {
    DeviceKind.COMPUTER.name -> Icons.Default.Computer
    DeviceKind.TV.name -> Icons.Default.Tv
    DeviceKind.PHONE.name -> Icons.Default.PhoneAndroid
    else -> Icons.Default.DevicesOther
}

/**
 * Üstteki cihaz şeridi: kayıtlı cihaz profilleri. Dokununca o cihaza geçer, basılı tutunca adını değiştir / unut.
 * Sondaki "+" yeni cihaz ekleme penceresini açar.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeviceStrip(hub: Hub, devices: List<SavedDevice>, status: HidStatus, vertical: Boolean = false, onAdd: () -> Unit) {
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renameFor by remember { mutableStateOf<SavedDevice?>(null) }
    val btSt by hub.keyboard.bt.status.collectAsStateWithLifecycle()
    val tvSt by hub.keyboard.tv.status.collectAsStateWithLifecycle()
    val chip: @Composable (SavedDevice) -> Unit = { d ->
        // Seçili değil ama bağlantısı açık: dokununca beklemeden geçilir.
        val warm = listOf(btSt, tvSt).any { it.state == HidState.CONNECTED && it.hostAddress == d.address }
        val active = status.hostAddress == d.address
        val connected = active && status.state == HidState.CONNECTED
        val connecting = active && status.state == HidState.CONNECTING
        val c = MaterialTheme.colorScheme
        Box {
            Row(
                Modifier.then(if (vertical) Modifier.fillMaxWidth() else Modifier.widthIn(min = 96.dp, max = 180.dp))
                    .clip(RoundedCornerShape(22.dp))
                    .then(if (connected) Modifier.background(Brand.gradient) else Modifier.background(Brand.Glass))
                    .border(1.dp, Brand.stroke, RoundedCornerShape(22.dp))
                    .combinedClickable(
                        onClick = { if (!connected) hub.keyboard.connect(d.address) },
                        onLongClick = { menuFor = d.address },
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(if (connected) Color.White.copy(alpha = 0.2f) else Brand.GlassHigh),
                    contentAlignment = Alignment.Center) {
                    Icon(kindIcon(d.kind), null, tint = if (connected) Color.White else c.primary, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text(d.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodyMedium, color = if (connected) Color.White else c.onSurface)
                    Text(
                        (if (d.address.startsWith(TV_PREFIX)) "Wi\u2011Fi · " else "") + when { connected -> "Bağlı"; connecting -> "Bağlanıyor…"; warm -> "Hazır"; else -> "Dokun: bağlan" },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (connected) Color.White.copy(alpha = 0.85f) else c.onSurfaceVariant,
                    )
                }
                if (connecting) { Spacer(Modifier.width(6.dp)); CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp) }
            }
            DropdownMenu(expanded = menuFor == d.address, onDismissRequest = { menuFor = null }) {
                if (connected) DropdownMenuItem(text = { Text("Bağlantıyı kes") }, onClick = { menuFor = null; hub.keyboard.disconnect() })
                DropdownMenuItem(text = { Text("Adını değiştir") }, onClick = { menuFor = null; renameFor = d })
                DropdownMenuItem(text = { Text("Listeden kaldır") }, onClick = { menuFor = null; hub.forgetDevice(d.address) })
            }
        }
    }
    val add: @Composable () -> Unit = {
        Row(
            Modifier.then(if (vertical) Modifier.fillMaxWidth() else Modifier)
                .clip(RoundedCornerShape(22.dp)).background(Brand.Glass)
                .border(1.dp, Brand.Blue.copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                .combinedClickable(onClick = onAdd).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Add, null, tint = Brand.Blue, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(6.dp))
            Column {
                Text(if (devices.isEmpty()) "Cihaz ekle" else "Ekle", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                Text("Eşleştir / bağlan", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (vertical) {
        LazyColumn(
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.width(200.dp).fillMaxHeight(),
        ) {
            item { Text("Cihazlar", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(4.dp)) }
            items(devices, key = { it.address }) { chip(it) }
            item { add() }
        }
    } else {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        ) {
            items(devices, key = { it.address }) { chip(it) }
            item { add() }
        }
    }
    renameFor?.let { d ->
        var name by remember(d.address) { mutableStateOf(d.name) }
        AlertDialog(
            onDismissRequest = { renameFor = null },
            title = { Text("Cihaz adı") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it.take(30) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { hub.renameDevice(d.address, name); renameFor = null }) { Text("Kaydet") } },
            dismissButton = { TextButton(onClick = { renameFor = null }) { Text("Vazgeç") } },
        )
    }
}

/** Ekleme penceresinin adımı: önce tür seçilir, sonra o türe göre en az adımlı yol gösterilir. */
enum class AddMode { PICK, TV, PC, TABLET, OTHER }

/** Cihaz ekleme: cihaz türüne göre Wi-Fi (Android TV) ya da Bluetooth (bilgisayar, tablet, diğer) ile eşleştirir. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDeviceSheet(hub: Hub, start: AddMode, onDismiss: () -> Unit) {
    var mode by remember { mutableStateOf(start) }
    val status by hub.keyboard.status.collectAsStateWithLifecycle()
    // Yeni bir cihaza bağlanılınca pencereyi kapat (açılırken bağlı olan sayılmaz).
    var before by remember { mutableStateOf(status.hostAddress.takeIf { status.state == HidState.CONNECTED }) }
    LaunchedEffect(status.state, status.hostAddress) {
        if (status.state != HidState.CONNECTED) before = null
        else if (status.hostAddress != before) onDismiss()
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(when (mode) { AddMode.PICK -> "Neyi yöneteceksin?"; AddMode.TV -> "Android TV / Google TV"; AddMode.PC -> "Bilgisayar"; AddMode.TABLET -> "Tablet / telefon"; AddMode.OTHER -> "Diğer cihaz" },
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (mode != AddMode.PICK) TextButton(onClick = { mode = AddMode.PICK }) { Text("Geri") }
            }
            when (mode) {
                AddMode.PICK -> {
                    DeviceRow(Icons.Default.Tv, "Android TV / Google TV", "Wi\u2011Fi ile; TV'de çıkan kodu bir kez yazarsın") { mode = AddMode.TV }
                    DeviceRow(Icons.Default.Computer, "Bilgisayar", "Windows, Mac, Linux · Bluetooth") { mode = AddMode.PC }
                    DeviceRow(Icons.Default.PhoneAndroid, "Tablet / telefon", "Android, iPad · Bluetooth") { mode = AddMode.TABLET }
                    DeviceRow(Icons.Default.DevicesOther, "Diğer", "Başka TV'ler, kutular, konsollar · Bluetooth") { mode = AddMode.OTHER }
                }
                AddMode.TV -> TvAdd(hub)
                else -> androidx.compose.runtime.key(mode) { BluetoothAdd(hub, mode) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Ağdaki Android TV'leri listeler; dokununca TV'de kod çıkar, kod yazılınca bağlanır. */
@Composable
private fun TvAdd(hub: Hub) {
    val tv = hub.keyboard.tv
    val found by tv.found.collectAsStateWithLifecycle()
    val pair by tv.pairing.collectAsStateWithLifecycle()
    DisposableEffect(Unit) { tv.search(); onDispose { tv.stopSearch(); tv.cancelPairing() } }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (val p = pair) {
        is TvPair.NeedCode -> {
            var code by remember { mutableStateOf("") }
            Text("${p.tv.name} ekranında çıkan 6 haneli kodu yaz.", style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(
                value = code,
                onValueChange = { n ->
                    code = n.uppercase(java.util.Locale.ROOT).filter { it in '0'..'9' || it in 'A'..'F' }.take(6)
                    if (code.length == 6) tv.sendCode(code)
                },
                label = { Text("TV'deki kod") }, singleLine = true, isError = p.error != null,
                textStyle = MaterialTheme.typography.headlineMedium,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            p.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
        is TvPair.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
            Text("${p.tv.name} ile konuşuluyor…")
        }
        else -> {
            Text("TV açık ve telefonla aynı Wi\u2011Fi'de olsun. Listeden TV'ne dokun.", style = MaterialTheme.typography.bodySmall, color = muted)
            (p as? TvPair.Failed)?.let { Text(it.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (found.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
                Text("TV aranıyor…", style = MaterialTheme.typography.bodySmall, color = muted)
            }
            found.forEach { t -> DeviceRow(Icons.Default.Tv, t.name, "Bağlanmak için dokun") { tv.startPairing(t) } }
            var ip by remember { mutableStateOf("") }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(value = ip, onValueChange = { ip = it.trim().take(40) }, singleLine = true, modifier = Modifier.weight(1f),
                    label = { Text("Listede yoksa TV'nin IP adresi") },
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                TextButton(enabled = ip.count { it == '.' } == 3, onClick = { tv.startPairing(TvFound("Android TV", ip)) }) { Text("Bağlan") }
            }
        }
    }
}

/** Bluetooth ile ekleme: telefon klavye-mouse olarak görünür, eşleşmeyi karşı cihaz başlatır; bağlantıyı da o kurar. */
@Composable
private fun BluetoothAdd(hub: Hub, mode: AddMode) {
    val ctx = LocalContext.current
    val bt = hub.keyboard.bt
    val nearby by hub.discovery.devices.collectAsStateWithLifecycle()
    val scanning by hub.discovery.scanning.collectAsStateWithLifecycle()
    val pairing by hub.discovery.pairing.collectAsStateWithLifecycle()
    val pairErr by hub.discovery.error.collectAsStateWithLifecycle()
    val status by bt.status.collectAsStateWithLifecycle()
    val ready by bt.ready.collectAsStateWithLifecycle()
    var bonded by remember { mutableStateOf(bt.bondedHosts()) }
    var list by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val visible = {
        runCatching { ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180)) }
        Unit
    }
    DisposableEffect(Unit) {
        hub.keyboard.prepareBluetoothPairing()
        bt.start()
        hub.discovery.error.value = null
        onDispose { hub.discovery.stop(); hub.pairingName(false); hub.keyboard.endBluetoothPairing() }
    }
    // Klavye hizmeti açılmadan eşleşen cihaz telefonu klavye değil "telefon" olarak kaydeder; bu yüzden önce hizmet, sonra eşleşme.
    LaunchedEffect(ready) { if (ready) { hub.pairingName(true); visible() } }
    if (!ready) {
        if (status.state == HidState.ERROR || status.state == HidState.BT_DISABLED || status.state == HidState.NO_PERMISSION) {
            Text(status.message.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { bt.start() }) { Text("Yeniden dene") }
                OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) } }) { Text("Bluetooth ayarları") }
            }
        } else Busy("Klavye hizmeti hazırlanıyor… Eşleştirme birazdan açılacak.")
        return
    }
    val steps = when (mode) {
        AddMode.PC -> listOf("Telefonda çıkan \"görünür olsun\" isteğine izin ver.",
            "Bilgisayarda: Ayarlar > Bluetooth ve cihazlar > Cihaz ekle > Bluetooth.",
            "Listeden \"$PAIR_NAME\"u seç, iki ekranda da onayla.")
        AddMode.TABLET -> listOf("Telefonda çıkan \"görünür olsun\" isteğine izin ver.",
            "Tablette: Ayarlar > Bluetooth > Yeni cihaz eşle.",
            "Listeden \"$PAIR_NAME\"u seç, iki ekranda da onayla.")
        else -> listOf("Telefonda çıkan \"görünür olsun\" isteğine izin ver.",
            "Cihazın Bluetooth menüsünde yeni klavye ya da aksesuar ekle.",
            "Listeden \"$PAIR_NAME\"u seç. Cihaz telefonu göstermiyorsa aşağıdan onu sen seç.")
    }
    steps.forEachIndexed { i, t -> Text("${i + 1}. $t", style = MaterialTheme.typography.bodyMedium) }
    Text("Daha önce eşleştirdiysen önce o cihazda telefonu kaldır, sonra aşağıda \"Telefondan seç\" ile buradaki eşleşmeyi de sil.", style = MaterialTheme.typography.bodySmall, color = muted)
    when {
        pairing != null -> Busy("Eşleşiyor… iki ekranda da onayla.")
        status.state == HidState.CONNECTING -> Busy("${status.hostName ?: "Cihaz"}: ${status.message ?: "bağlanıyor…"}")
        status.state == HidState.READY && status.message == null -> Busy("Hazır, cihaz bekleniyor…")
        status.message != null -> Text(status.message.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    pairErr?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = visible) { Text("Yeniden görünür yap") }
        if (!list) OutlinedButton(onClick = { list = true; hub.discovery.start() }) { Text("Telefondan seç") }
    }
    if (list) {
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Yakındaki cihazlar", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else TextButton(onClick = { hub.discovery.start() }) { Text("Yeniden tara") }
        }
        nearby.filterNot { n -> bonded.any { it.address == n.address } }.forEach { n ->
            DeviceRow(kindIcon(n.kind.name), n.name, if (pairing == n.address) "Eşleşiyor…" else n.kind.title) { hub.discovery.pairAndConnect(n.address) }
        }
        if (bonded.isNotEmpty()) Text("Eşleşmiş cihazlar", style = MaterialTheme.typography.labelLarge)
        bonded.forEach { b ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { DeviceRow(kindIcon(b.kind.name), b.name, "Bağlanmak için dokun") { hub.keyboard.connect(b.address) } }
                TextButton(onClick = {
                    if (hub.discovery.unpair(b.address)) bonded = bonded.filterNot { it.address == b.address }
                    else runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }
                }) { Text("Eşleşmeyi sil") }
            }
        }
    }
}

@Composable
private fun Busy(text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp))
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun DeviceRow(icon: ImageVector, name: String, sub: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(sub) },
        leadingContent = {
            Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
                Icon(icon, null)
            }
        },
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).combinedClickableCompat(onClick),
    )
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)
