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
            SwitchRow("Seçili cihaza otomatik bağlan", s.autoReconnect) { v -> hub.store.updateSettings { it.copy(autoReconnect = v) } }
            SwitchRow("Telefonun ses tuşları bağlı cihazın sesini değiştirsin", s.volumeKeys) { v -> hub.store.updateSettings { it.copy(volumeKeys = v) } }
            SwitchRow("Bağlıyken ekran açık kalsın", s.keepScreenOn) { v -> hub.store.updateSettings { it.copy(keepScreenOn = v) } }
            HorizontalDivider()
            Text("Touchpad", style = MaterialTheme.typography.labelLarge)
            SliderRow("İmleç hızı", s.touchSpeed, 0.5f..4f) { v -> hub.store.updateSettings { it.copy(touchSpeed = v) } }
            SliderRow("Kaydırma hızı", s.scrollSpeed, 0.3f..3f) { v -> hub.store.updateSettings { it.copy(scrollSpeed = v) } }
            SwitchRow("Doğal kaydırma (içerik parmakla birlikte)", s.naturalScroll) { v -> hub.store.updateSettings { it.copy(naturalScroll = v) } }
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
            val events by hub.keyboard.events.collectAsStateWithLifecycle()
            Text("Bağlantı tanısı", style = MaterialTheme.typography.labelLarge)
            val diag = hub.keyboard.diagnostics()
            Text(diag, style = MaterialTheme.typography.bodySmall)
            Text(events.takeLast(12).joinToString("\n").ifEmpty { "Henüz olay yok." },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = {
                ctx.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("MaCRoBLue tanı", diag + "\n" + events.joinToString("\n")))
                toast("Tanı bilgisi panoya kopyalandı.")
            }) { Text("Tanıyı kopyala") }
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
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f))
            Text("%.1f×".format(value), fontWeight = FontWeight.SemiBold)
        }
        Slider(value = value, valueRange = range, onValueChange = { onChange((it * 10).roundToInt() / 10f) })
    }
}
