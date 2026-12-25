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
import androidx.compose.runtime.derivedStateOf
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
    val chip: @Composable (SavedDevice) -> Unit = { d ->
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
                        when { connected -> "Bağlı"; connecting -> "Bağlanıyor…"; else -> "Dokun: bağlan" },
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

/** Cihaz ekleme: eşleşmiş cihazlar ve yakında bulunan cihazlar; dokununca eşleşir ve bağlanır. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDeviceSheet(hub: Hub, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val nearby by hub.discovery.devices.collectAsStateWithLifecycle()
    val scanning by hub.discovery.scanning.collectAsStateWithLifecycle()
    val pairing by hub.discovery.pairing.collectAsStateWithLifecycle()
    val status by hub.keyboard.status.collectAsStateWithLifecycle()
    val bonded = remember { hub.keyboard.bondedHosts() }

    val pairAs by remember { derivedStateOf { hub.store.state.value.settings.pairAsMacroblue } }
    // Her şey uygulamanın içinden: klavye hizmetini hazırla ve telefonu 2 dakika görünür yap
    // (sistem bir kez "izin ver" sorar), sonra yakındaki cihazları tara.
    LaunchedEffect(Unit) {
        hub.keyboard.start()
        runCatching {
            ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
        }
    }
    DisposableEffect(pairAs) {
        hub.keyboard.allowNewHost()
        hub.pairingName(true)
        hub.discovery.start()
        onDispose { hub.discovery.stop(); hub.pairingName(false) }
    }
    // Yeni bir cihaza bağlanılınca pencereyi kapat.
    val startAddr = remember { status.hostAddress.takeIf { status.state == HidState.CONNECTED } }
    LaunchedEffect(status.state, status.hostAddress) {
        if (status.state == HidState.CONNECTED && status.hostAddress != startAddr) onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Cihaz ekle", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Telefonun Bluetooth ayarlarına girmen gerekmez. Bilgisayarın Bluetooth'u açık olsun; listeden bilgisayara dokun, " +
                    "çıkan eşleşme isteğini telefonda ve bilgisayarda bir kez onayla. Bağlantı kendiliğinden kurulur.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (status.state == HidState.CONNECTING || (status.message != null && status.state == HidState.READY)) {
                Text(
                    if (status.state == HidState.CONNECTING) "Bağlanıyor: ${status.hostName ?: ""}…" else status.message.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.state == HidState.CONNECTING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
            val pairErr by hub.discovery.error.collectAsStateWithLifecycle()
            pairErr?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            if (pairing != null) Text("Eşleşiyor… Telefonda ve bilgisayarda çıkan eşleşme isteğini onaylayın.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Yakındaki cihazlar", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                if (scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else TextButton(onClick = { hub.discovery.start() }) { Text("Yeniden tara") }
            }
            val fresh = nearby.filterNot { n -> bonded.any { it.address == n.address } }
            if (fresh.isEmpty()) Text(if (scanning) "Aranıyor…" else "Görünür cihaz bulunamadı.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            fresh.forEach { n ->
                DeviceRow(kindIcon(n.kind.name), n.name, if (pairing == n.address) "Eşleşiyor…" else n.kind.title) {
                    hub.discovery.pairAndConnect(n.address)
                }
            }
            HorizontalDivider()
            Text("Eşleşmiş cihazlar", style = MaterialTheme.typography.labelLarge)
            if (bonded.isEmpty()) Text("Yok.", style = MaterialTheme.typography.bodySmall)
            bonded.forEach { b ->
                DeviceRow(kindIcon(b.kind.name), b.name, b.kind.title) { hub.keyboard.connect(b.address) }
            }
            HorizontalDivider()
            val saved by hub.store.state.collectAsStateWithLifecycle()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bilgisayarda \"$PAIR_NAME\" adıyla görün", style = MaterialTheme.typography.bodyMedium)
                    Text("Bu pencere açıkken telefonun Bluetooth adı geçici olarak değişir, kapanınca eski ad geri gelir.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.Switch(checked = saved.settings.pairAsMacroblue,
                    onCheckedChange = { v -> hub.store.updateSettings { it.copy(pairAsMacroblue = v) } })
            }
            Text(
                "Cihaz telefonu kendisi arıyorsa (bazı TV'ler böyle eşleşir) telefonu görünür yapın ve cihazın Bluetooth menüsünden \"MaCRoBLue\"yu seçin.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = {
                runCatching {
                    ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
                }
            }) { Icon(Icons.Default.Visibility, null); Spacer(Modifier.width(8.dp)); Text("Telefonu 2 dakika görünür yap") }
            OutlinedButton(onClick = {
                runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }
            }) { Icon(Icons.Default.Settings, null); Spacer(Modifier.width(8.dp)); Text("Telefonun Bluetooth ayarları (eşleşmeyi kaldır)") }
            Spacer(Modifier.height(16.dp))
        }
    }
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
