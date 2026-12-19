package com.virtus.macroblue.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.virtus.macroblue.Hub
import com.virtus.macroblue.MainActivity
import com.virtus.macroblue.hid.HidState
import com.virtus.macroblue.hid.HidStatus
import com.virtus.macroblue.update.UpdateState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(hub: Hub, activity: MainActivity) {
    val saved by hub.store.state.collectAsStateWithLifecycle()
    val status by hub.keyboard.status.collectAsStateWithLifecycle()
    val runs by hub.engine.runs.collectAsStateWithLifecycle()
    val countdown by hub.engine.countdown.collectAsStateWithLifecycle()
    val update by hub.updater.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showSettings by remember { mutableStateOf(false) }
    val connected = status.state == HidState.CONNECTED
    val active = runs.isNotEmpty() || countdown > 0
    val layout = hub.layout

    fun toast(msg: String) = scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("MaCRoBLue", fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "Ayarlar") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = {
            val color by animateColorAsState(
                if (active) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, label = "fab",
            )
            ExtendedFloatingActionButton(
                onClick = {
                    if (!active && !connected) { toast("Önce bilgisayara bağlanın."); return@ExtendedFloatingActionButton }
                    if (!hub.toggleAll() && !active) toast("Başlatılacak etkin makro yok.")
                },
                containerColor = color,
                contentColor = if (active) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                icon = { Icon(if (active) Icons.Default.Stop else Icons.Default.PlayArrow, null) },
                text = {
                    Text(
                        when {
                            countdown > 0 -> "$countdown… (iptal)"
                            active -> "Tümünü durdur"
                            else -> "Tümünü başlat"
                        },
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp,
                bottom = pad.calculateBottomPadding() + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ConnectionCard(hub, activity, status) }
            item { UpdateBanner(hub, update) }
            items(saved.rows, key = { it.id }) { row ->
                MacroRowCard(
                    row = row,
                    run = runs[row.id],
                    layout = layout,
                    connected = connected,
                    store = hub.store,
                    onToggle = {
                        if (hub.engine.isRunning(row.id)) hub.engine.stop(row.id)
                        else if (!connected) toast("Önce bilgisayara bağlanın.")
                        else if (row.steps.isEmpty()) toast("Bu satırda tuş yok.")
                        else hub.engine.start(row.id)
                    },
                    onDelete = { hub.engine.stop(row.id); hub.store.removeRow(row.id) },
                )
            }
            item {
                OutlinedButton(onClick = { hub.store.addRow() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Makro satırı ekle")
                }
            }
        }
    }

    if (showSettings) SettingsSheet(hub, activity, onDismiss = { showSettings = false }, toast = { toast(it) })
}

@SuppressLint("MissingPermission")
@Composable
private fun ConnectionCard(hub: Hub, activity: MainActivity, status: HidStatus) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val (icon, tint, title) = when (status.state) {
        HidState.CONNECTED -> Triple(Icons.Default.BluetoothConnected, RunningGreen, "Bağlı: ${status.hostName ?: "bilgisayar"}")
        HidState.CONNECTING -> Triple(Icons.Default.BluetoothSearching, MaterialTheme.colorScheme.tertiary, "Bağlanıyor: ${status.hostName ?: ""}")
        HidState.READY -> Triple(Icons.Default.Bluetooth, MaterialTheme.colorScheme.primary, "Klavye hazır, bağlantı yok")
        HidState.STARTING -> Triple(Icons.Default.Bluetooth, MaterialTheme.colorScheme.outline, "Başlatılıyor…")
        HidState.BT_DISABLED -> Triple(Icons.Default.BluetoothDisabled, MaterialTheme.colorScheme.outline, "Bluetooth kapalı")
        HidState.NO_PERMISSION -> Triple(Icons.Default.BluetoothDisabled, MaterialTheme.colorScheme.error, "Bluetooth izni gerekli")
        HidState.OFF -> Triple(Icons.Default.BluetoothDisabled, MaterialTheme.colorScheme.outline, "Kapalı")
        HidState.ERROR -> Triple(Icons.Default.ErrorOutline, MaterialTheme.colorScheme.error, "Sorun var")
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, null, tint = tint) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val sub = status.message ?: when (status.state) {
                        HidState.CONNECTED -> "Telefon bu bilgisayarda klavye olarak görünüyor."
                        HidState.READY -> "Kayıtlı bir bilgisayar seçin ya da yeni eşleştirin."
                        else -> null
                    }
                    if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when (status.state) {
                    HidState.NO_PERMISSION -> Button(onClick = { activity.requestPermissions() }) { Text("İzin ver") }
                    HidState.BT_DISABLED -> Button(onClick = {
                        runCatching { ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                    }) { Text("Bluetooth'u aç") }
                    HidState.ERROR, HidState.OFF -> Button(onClick = { hub.keyboard.stop(); activity.requestPermissions() }) { Text("Yeniden dene") }
                    HidState.CONNECTED, HidState.CONNECTING ->
                        FilledTonalButton(onClick = { hub.keyboard.disconnect() }) { Text("Bağlantıyı kes") }
                    HidState.READY -> {
                        Box {
                            Button(onClick = { menu = true }) { Text("Bağlan") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                val hosts = hub.keyboard.bondedHosts()
                                if (hosts.isEmpty()) DropdownMenuItem(text = { Text("Eşleşmiş cihaz yok") }, onClick = { menu = false })
                                hosts.forEach { h ->
                                    DropdownMenuItem(
                                        text = { Text(h.name) },
                                        leadingIcon = { Icon(Icons.Default.Bluetooth, null) },
                                        onClick = { menu = false; hub.keyboard.connect(h.address) },
                                    )
                                }
                            }
                        }
                        OutlinedButton(onClick = {
                            hub.keyboard.allowNewHost()
                            runCatching {
                                ctx.startActivity(
                                    Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                                        .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120),
                                )
                            }
                        }) { Text("Yeni eşleştir") }
                    }
                    HidState.STARTING -> {}
                }
            }
            if (status.state == HidState.READY) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Yeni eşleştirme: \"Yeni eşleştir\"e basın, sonra bilgisayarda Bluetooth ayarlarından " +
                        "\"Cihaz ekle\" ile telefonunuzu seçin. Windows onu klavye olarak tanır. " +
                        "Telefon bu bilgisayarla daha önce eşleştiyse önce bilgisayardan kaldırın.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val servers by hub.commands.serverStatus.collectAsStateWithLifecycle()
            if (servers.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                servers.toSortedMap().forEach { (name, text) ->
                    Text("$name: $text", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun UpdateBanner(hub: Hub, state: UpdateState) {
    val scope = rememberCoroutineScope()
    AnimatedVisibility(state is UpdateState.Available || state is UpdateState.Downloading || state is UpdateState.Ready) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.SystemUpdate, null)
                    Spacer(Modifier.width(10.dp))
                    val v = when (state) {
                        is UpdateState.Available -> state.release.version
                        is UpdateState.Downloading -> state.release.version
                        is UpdateState.Ready -> state.release.version
                        else -> ""
                    }
                    Text("Yeni sürüm: $v", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
                if (state is UpdateState.Available && state.release.notes.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(state.release.notes.take(400), style = MaterialTheme.typography.bodySmall)
                }
                if (state is UpdateState.Downloading) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (state) {
                        is UpdateState.Available -> {
                            Button(onClick = { scope.launch { hub.updater.download(state.release) } }) { Text("İndir ve kur") }
                            TextButton(onClick = { hub.updater.dismiss() }) { Text("Sonra") }
                        }
                        is UpdateState.Ready -> Button(onClick = { hub.updater.install(state.file) }) { Text("Kur") }
                        else -> {}
                    }
                }
            }
        }
    }
}

