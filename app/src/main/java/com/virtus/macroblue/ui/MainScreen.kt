package com.virtus.macroblue.ui

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.virtus.macroblue.Hub
import com.virtus.macroblue.MainActivity
import com.virtus.macroblue.hid.DeviceKind
import com.virtus.macroblue.hid.FailReason
import com.virtus.macroblue.hid.HidState
import com.virtus.macroblue.hid.HidStatus
import com.virtus.macroblue.update.UpdateState
import kotlinx.coroutines.launch
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle

private val TABS: List<Pair<String, ImageVector>> = listOf(
    "Kumanda" to Icons.Default.SettingsRemote,
    "Touchpad" to Icons.Default.Mouse,
    "Klavye" to Icons.Default.Keyboard,
    "Makro" to Icons.Default.PlaylistPlay,
)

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
    val ctx = LocalContext.current
    var showSettings by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf<AddMode?>(null) }
    var askedBt by rememberSaveable { mutableStateOf(false) }
    var autoAdd by rememberSaveable { mutableStateOf(false) }
    val s = saved.settings
    val tab = s.tab.coerceIn(0, TABS.lastIndex)
    val connected = status.state == HidState.CONNECTED
    val active = runs.isNotEmpty() || countdown > 0

    val pager = rememberPagerState(initialPage = tab) { TABS.size }
    // Sekme ayarı (ör. cihaz profiline geçince) değişirse sayfayı çevir; kaydırılınca ayarı güncelle.
    LaunchedEffect(tab) { if (pager.currentPage != tab) pager.animateScrollToPage(tab) }
    LaunchedEffect(pager.settledPage) { if (pager.settledPage != tab) hub.setTab(pager.settledPage) }

    // Bağlıyken ekran kapanmasın (kumanda ve touchpad kullanılırken).
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(connected && s.keepScreenOn) {
        view.keepScreenOn = connected && s.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    fun toast(msg: String) = scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) }

    // Bluetooth kapalıysa açılışta bir kez açmayı iste; hiç cihaz yoksa ekleme penceresini bir kez aç.
    LaunchedEffect(status.state) {
        if (status.state == HidState.BT_DISABLED && !askedBt) {
            askedBt = true
            runCatching { ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
        }
        if (status.state == HidState.READY && !autoAdd && s.devices.isEmpty() && s.lastHost == null) {
            autoAdd = true; showAdd = AddMode.PICK
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        Scaffold(
            containerColor = Brand.Bg,
            topBar = {
                Column(Modifier.statusBarsPadding()) {
                    Header(status, onSettings = { showSettings = true })
                    if (!wide) DeviceStrip(hub, s.devices, status) { showAdd = AddMode.PICK }
                }
            },
            bottomBar = {
                if (!wide) PillNav(pager.targetPage) { i -> scope.launch { pager.animateScrollToPage(i) } }
            },
            floatingActionButton = {
                if (pager.currentPage == 3) {
                    val color by animateColorAsState(
                        if (active) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, label = "fab",
                    )
                    ExtendedFloatingActionButton(
                        onClick = {
                            if (!active && !connected) { toast("Önce bir cihaza bağlanın."); return@ExtendedFloatingActionButton }
                            if (!hub.toggleAll() && !active) toast("Başlatılacak etkin makro yok.")
                        },
                        containerColor = color,
                        contentColor = if (active) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
                        icon = { Icon(if (active) Icons.Default.Stop else Icons.Default.PlayArrow, null) },
                        text = { Text(when { countdown > 0 -> "$countdown… (iptal)"; active -> "Tümünü durdur"; else -> "Tümünü başlat" }) },
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { pad ->
            Row(Modifier.fillMaxSize().padding(pad)) {
                if (wide) {
                    NavigationRail(containerColor = Brand.Bg) {
                        TABS.forEachIndexed { i, (label, icon) ->
                            NavigationRailItem(selected = pager.targetPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } }, icon = { Icon(icon, null) }, label = { Text(label) })
                        }
                    }
                    DeviceStrip(hub, s.devices, status, vertical = true) { showAdd = AddMode.PICK }
                }
                Column(Modifier.weight(1f).fillMaxSize()) {
                    StatusBanner(hub, activity, status) { showAdd = it }
                    UpdateBanner(hub, update)
                    // Sekmeler arasında kaydırarak geçiş; touchpad sayfasında kaydırma touchpad'e ait olduğu için kapalı.
                    HorizontalPager(
                        state = pager,
                        userScrollEnabled = pager.currentPage != 1 && !(pager.currentPage == 0 && s.swipeRemote),
                        beyondViewportPageCount = 1,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    ) { page ->
                        // Sayfa geçişinde hafif küçülme ve solma
                        val off = ((pager.currentPage - page) + pager.currentPageOffsetFraction).let { kotlin.math.abs(it) }.coerceIn(0f, 1f)
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - off * 0.5f; scaleX = 1f - off * 0.06f; scaleY = 1f - off * 0.06f }) {
                        when (page) {
                            0 -> RemotePane(hub, s.swipeRemote)
                            1 -> TouchpadPane(hub, s)
                            2 -> KeyboardPane(hub)
                            else -> MacroPane(hub, connected) { toast(it) }
                        }
                        }
                    }
                }
            }
        }
    }

    if (showSettings) SettingsSheet(hub, activity, onDismiss = { showSettings = false }, toast = { toast(it) })
    showAdd?.let { m -> AddDeviceSheet(hub, m) { showAdd = null } }
}

private fun statusLine(st: HidStatus): String = when (st.state) {
    HidState.CONNECTED -> "Bağlı: ${st.hostName ?: "cihaz"}"
    HidState.CONNECTING -> "Bağlanıyor: ${st.hostName ?: ""}"
    HidState.READY -> "Bağlı değil · üstten cihaz seçin"
    HidState.STARTING -> "Başlatılıyor…"
    HidState.BT_DISABLED -> "Bluetooth kapalı"
    HidState.NO_PERMISSION -> "Bluetooth izni gerekli"
    HidState.OFF -> "Kapalı"
    HidState.ERROR -> "Sorun var"
}

/** Bağlı değilken ne yapılacağını gösteren kısa kart. */
@Composable
private fun StatusBanner(hub: Hub, activity: MainActivity, status: HidStatus, onAdd: (AddMode) -> Unit) {
    val ctx = LocalContext.current
    // Yalnız kullanıcının bir şey yapması gerektiğinde; bağlantı durumu üst satırda yazar.
    val failure by hub.keyboard.failure.collectAsStateWithLifecycle()
    val failedNow = failure != null && status.state == HidState.READY
    val show = failedNow || status.state in setOf(HidState.BT_DISABLED, HidState.NO_PERMISSION, HidState.ERROR, HidState.OFF)
    AnimatedVisibility(show) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            val f = failure
            if (failedNow && f != null) Column(Modifier.padding(14.dp)) {
                Text(status.message.orEmpty(), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                val wifiTv = f.address.startsWith(com.virtus.macroblue.tv.TV_PREFIX)
                val again = @Composable { Button(onClick = { hub.keyboard.connect(f.address) }) { Text("Tekrar dene") } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        // Bluetooth ile tutunamayan televizyon: sağlam yol Wi-Fi.
                        f.kind == DeviceKind.TV && !wifiTv -> {
                            Button(onClick = { onAdd(AddMode.TV) }) { Text("Wi\u2011Fi ile bağlan") }
                            OutlinedButton(onClick = { hub.keyboard.connect(f.address) }) { Text("Tekrar dene") }
                        }
                        f.reason == FailReason.NO_ANSWER -> again()
                        wifiTv -> Button(onClick = { onAdd(AddMode.TV) }) { Text("Yeniden eşleştir") }
                        else -> {
                            Button(onClick = {
                                if (!hub.discovery.unpair(f.address)) runCatching { ctx.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }
                                onAdd(when (f.kind) { DeviceKind.COMPUTER -> AddMode.PC; DeviceKind.PHONE -> AddMode.TABLET; else -> AddMode.OTHER })
                            }) { Text("Yeniden eşleştir") }
                            OutlinedButton(onClick = { hub.keyboard.connect(f.address) }) { Text("Tekrar dene") }
                        }
                    }
                    TextButton(onClick = { hub.keyboard.clearFailure() }) { Text("Kapat") }
                }
            } else Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    status.message ?: when (status.state) {
                        HidState.READY -> "Üstten bir cihaz seçin ya da yeni cihaz ekleyin."
                        HidState.BT_DISABLED -> "Bluetooth kapalı."
                        HidState.NO_PERMISSION -> "Bluetooth izni gerekli."
                        else -> "Bluetooth klavye başlatılamadı."
                    },
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                when (status.state) {
                    HidState.NO_PERMISSION -> Button(onClick = { activity.requestPermissions() }) { Text("İzin ver") }
                    HidState.BT_DISABLED -> Button(onClick = {
                        runCatching { ctx.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                    }) { Text("Aç") }
                    HidState.ERROR, HidState.OFF -> Button(onClick = { hub.keyboard.stop(); activity.requestPermissions() }) { Text("Yeniden dene") }
                    HidState.READY -> OutlinedButton(onClick = { onAdd(AddMode.PICK) }) { Text("Cihaz ekle") }
                    else -> {}
                }
            }
        }
    }
}

@Composable
private fun MacroPane(hub: Hub, connected: Boolean, toast: (String) -> Unit) {
    val saved by hub.store.state.collectAsStateWithLifecycle()
    val runs by hub.engine.runs.collectAsStateWithLifecycle()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(saved.rows, key = { it.id }) { row ->
            MacroRowCard(
                row = row,
                run = runs[row.id],
                layout = hub.layout,
                connected = connected,
                store = hub.store,
                onToggle = {
                    if (hub.engine.isRunning(row.id)) hub.engine.stop(row.id)
                    else if (!connected) toast("Önce bir cihaza bağlanın.")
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



/** Üst başlık: degrade logo yazısı, durum satırı (bağlıyken yanıp sönen yeşil nokta) ve ayarlar. */
@Composable
private fun Header(status: HidStatus, onSettings: () -> Unit) {
    val connected = status.state == HidState.CONNECTED
    val pulse by rememberInfiniteTransition(label = "p").animateFloat(
        0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a",
    )
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("MaCRoBLue", style = MaterialTheme.typography.headlineSmall.merge(TextStyle(brush = Brand.gradient)))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(
                    when (status.state) {
                        HidState.CONNECTED -> RunningGreen.copy(alpha = pulse)
                        HidState.CONNECTING -> Brand.Cyan.copy(alpha = pulse)
                        else -> MaterialTheme.colorScheme.outline
                    },
                ))
                Spacer(Modifier.width(8.dp))
                Text(status.message?.takeIf { !connected } ?: statusLine(status), style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    color = if (connected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box(Modifier.size(44.dp).clip(CircleShape).background(Brand.Glass).border(1.dp, Brand.stroke, CircleShape)
            .clickable(onClick = onSettings), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Tune, "Ayarlar")
        }
    }
}

/** Yüzen hap biçimli alt gezinme: seçili sekme degrade arka planla genişler. */
@Composable
private fun PillNav(selected: Int, onSelect: (Int) -> Unit) {
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Brand.Glass)
                .border(1.dp, Brand.stroke, RoundedCornerShape(32.dp)).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TABS.forEachIndexed { i, (label, icon) ->
                val sel = i == selected
                val w by androidx.compose.animation.core.animateFloatAsState(if (sel) 1.8f else 1f, label = "w")
                Row(
                    Modifier.weight(w).height(52.dp).clip(RoundedCornerShape(26.dp))
                        .then(if (sel) Modifier.background(Brand.gradient) else Modifier)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, label, tint = if (sel) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                    AnimatedVisibility(sel) {
                        Text(label, color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 6.dp), maxLines = 1)
                    }
                }
            }
        }
    }
}
