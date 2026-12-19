package com.virtus.macroblue.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.virtus.macroblue.BuildConfig
import com.virtus.macroblue.Hub
import com.virtus.macroblue.MainActivity
import com.virtus.macroblue.hid.HostLayout
import com.virtus.macroblue.service.MacroService
import com.virtus.macroblue.update.UpdateState
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.width
import com.virtus.macroblue.macro.AppSettings
import com.virtus.macroblue.newToken
import com.virtus.macroblue.remote.TcpCommandServer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(hub: Hub, activity: MainActivity, onDismiss: () -> Unit, toast: (String) -> Unit) {
    val saved by hub.store.state.collectAsStateWithLifecycle()
    val upd by hub.updater.state.collectAsStateWithLifecycle()
    val s = saved.settings
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Ayarlar", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)

            Text("Bilgisayarın klavye düzeni", style = MaterialTheme.typography.labelLarge)
            Text("Yalnızca tuş adlarının nasıl gösterileceğini belirler.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HostLayout.entries.forEach { l ->
                    FilterChip(selected = s.hostLayout == l.name, onClick = { hub.store.updateSettings { it.copy(hostLayout = l.name) } },
                        label = { Text(l.title) })
                }
            }
            HorizontalDivider()
            SwitchRow("Son bilgisayara otomatik bağlan", s.autoReconnect) { v -> hub.store.updateSettings { it.copy(autoReconnect = v) } }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("\"Tümünü başlat\" geri sayımı", modifier = Modifier.weight(1f))
                    Text("${s.startDelaySec} sn", fontWeight = FontWeight.SemiBold)
                }
                Slider(
                    value = s.startDelaySec.toFloat(), valueRange = 0f..10f, steps = 9,
                    onValueChange = { v -> hub.store.updateSettings { it.copy(startDelaySec = v.roundToInt()) } },
                )
            }
            HorizontalDivider()
            CommandServerSection(hub, s, toast)
            HorizontalDivider()
            Text("Yedekleme", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    ctx.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("MaCRoBLue", hub.store.exportJson()))
                    toast("Makrolar panoya kopyalandı.")
                }) { Text("Panoya aktar") }
                OutlinedButton(onClick = {
                    val text = ctx.getSystemService(ClipboardManager::class.java).primaryClip
                        ?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                    hub.engine.stopAll()
                    toast(if (hub.store.importJson(text)) "Makrolar panodan yüklendi." else "Panoda geçerli makro verisi yok.")
                }) { Text("Panodan yükle") }
            }
            HorizontalDivider()
            SwitchRow("Açılışta güncellemeleri denetle", s.autoUpdateCheck) { v -> hub.store.updateSettings { it.copy(autoUpdateCheck = v) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Sürüm ${BuildConfig.VERSION_NAME}")
                    Text(
                        when (val u = upd) {
                            UpdateState.Checking -> "Denetleniyor…"
                            UpdateState.UpToDate -> "Güncelsiniz."
                            is UpdateState.Available -> "Yeni sürüm var: ${u.release.version}"
                            is UpdateState.Failed -> u.message
                            else -> ""
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { scope.launch { hub.updater.check() } }) { Text("Şimdi denetle") }
            }
            HorizontalDivider()
            TextButton(onClick = { onDismiss(); MacroService.quit(activity); activity.finishAndRemoveTask() }) {
                Text("Uygulamayı tamamen kapat", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun CommandServerSection(hub: Hub, s: AppSettings, toast: (String) -> Unit) {
    val ctx = LocalContext.current
    Text("Komut sunucusu", style = MaterialTheme.typography.labelLarge)
    Text(
        "Başka bir uygulama ya da yapay zekâ, yerel ağdan (TCP) veya Bluetooth seri bağlantıdan komut göndererek " +
            "tuşlara bastırabilir ve fareyi kullanabilir. Her bağlantı önce erişim anahtarıyla AUTH göndermelidir.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SwitchRow("TCP sunucusu (yalnız yerel ağ)", s.tcpServer) { v -> hub.store.updateSettings { it.copy(tcpServer = v) } }
    if (s.tcpServer) {
        val ips = remember(s.tcpServer) { TcpCommandServer.localAddresses() }
        Text(
            if (ips.isEmpty()) "Wi-Fi'ye bağlı değil. Port: ${s.tcpPort}" else ips.joinToString("  ") { "$it:${s.tcpPort}" },
            fontWeight = FontWeight.SemiBold,
        )
    }
    SwitchRow("Bluetooth seri sunucu (SPP)", s.btServer) { v -> hub.store.updateSettings { it.copy(btServer = v) } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        NumberField("Port", s.tcpPort, 1024..65535, Modifier.weight(1f)) { v -> hub.store.updateSettings { it.copy(tcpPort = v) } }
        NumberField("Ekran genişliği", s.screenW, 1..20000, Modifier.weight(1f)) { v -> hub.store.updateSettings { it.copy(screenW = v) } }
        NumberField("Yükseklik", s.screenH, 1..20000, Modifier.weight(1f)) { v -> hub.store.updateSettings { it.copy(screenH = v) } }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Erişim anahtarı", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(s.token, fontWeight = FontWeight.SemiBold)
        }
        TextButton(onClick = {
            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("MaCRoBLue", s.token))
            toast("Anahtar panoya kopyalandı.")
        }) { Text("Kopyala") }
        TextButton(onClick = {
            hub.store.updateSettings { it.copy(token = newToken()) }
            toast("Yeni anahtar üretildi; eski anahtarla yeni bağlantı açılamaz.")
        }) { Text("Yenile") }
    }
}

@Composable
private fun NumberField(label: String, value: Int, range: IntRange, modifier: Modifier, onValid: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t.filter { it.isDigit() }.take(5)
            text.toIntOrNull()?.takeIf { it in range }?.let { if (it != value) onValid(it) }
        },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        isError = text.toIntOrNull()?.let { it !in range } ?: true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
