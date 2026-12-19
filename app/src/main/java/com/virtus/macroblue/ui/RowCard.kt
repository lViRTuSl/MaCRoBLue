package com.virtus.macroblue.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.virtus.macroblue.data.Store
import com.virtus.macroblue.hid.HostLayout
import com.virtus.macroblue.hid.KeyCatalog
import com.virtus.macroblue.hid.Mod
import com.virtus.macroblue.macro.MacroRow
import com.virtus.macroblue.macro.MacroStep
import com.virtus.macroblue.macro.RowRun
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MacroRowCard(
    row: MacroRow,
    run: RowRun?,
    layout: HostLayout,
    connected: Boolean,
    store: Store,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    val running = run != null
    var expanded by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var editStep by remember { mutableStateOf<Int?>(null) }
    val border by animateColorAsState(if (running) RunningGreen else MaterialTheme.colorScheme.outlineVariant, label = "b")
    val update: ((MacroRow) -> MacroRow) -> Unit = { f -> store.updateRow(row.id, f) }

    Card(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(if (running) 2.dp else 1.dp, border),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { rename = true }) {
                    Text(row.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (running) "Çalışıyor · ${run!!.cycles} tur · ${run.presses} basış"
                        else buildString {
                            append(if (row.repeatCount == 0) "Sınırsız döngü" else "${row.repeatCount} tur")
                            append(" · ${row.delayMs}±${row.jitterMs} ms")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (running) RunningGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = row.enabled, onCheckedChange = { v -> update { it.copy(enabled = v) } })
                Spacer(Modifier.width(6.dp))
                FilledIconButton(
                    onClick = onToggle,
                    enabled = running || (connected && row.steps.isNotEmpty()),
                    colors = if (running) IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
                    ) else IconButtonDefaults.filledIconButtonColors(),
                ) { Icon(if (running) Icons.Default.Stop else Icons.Default.PlayArrow, if (running) "Durdur" else "Başlat") }
                androidx.compose.foundation.layout.Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Diğer") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Adı değiştir") }, { menu = false; rename = true }, leadingIcon = { Icon(Icons.Default.Edit, null) })
                        DropdownMenuItem({ Text("Kopyala") }, { menu = false; store.duplicateRow(row.id) }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) })
                        DropdownMenuItem({ Text("Yukarı taşı") }, { menu = false; store.moveRow(row.id, -1) }, leadingIcon = { Icon(Icons.Default.ArrowUpward, null) })
                        DropdownMenuItem({ Text("Aşağı taşı") }, { menu = false; store.moveRow(row.id, 1) }, leadingIcon = { Icon(Icons.Default.ArrowDownward, null) })
                        DropdownMenuItem({ Text("Sil") }, { menu = false; onDelete() }, leadingIcon = { Icon(Icons.Default.Delete, null) })
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                row.steps.forEachIndexed { i, s ->
                    AssistChip(
                        onClick = { editStep = i },
                        label = {
                            Text(KeyCatalog.label(s.usage, s.modifiers, layout) +
                                (s.delayAfterMs?.let { " · ${it}ms" } ?: ""))
                        },
                    )
                }
                AssistChip(onClick = { picker = true }, label = { Text("Tuş") }, leadingIcon = { Icon(Icons.Default.Add, null) })
            }

            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Zamanlama ve döngü", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                Spacer(Modifier.width(8.dp))
            }
            AnimatedVisibility(expanded) {
                Column(Modifier.padding(end = 8.dp)) {
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                    MsSlider("Tuşlar arası bekleme", row.delayMs, 0..3000) { v -> update { it.copy(delayMs = v) } }
                    MsSlider("Rastgele sapma (±)", row.jitterMs, 0..500) { v -> update { it.copy(jitterMs = v) } }
                    HoldRange(row.holdMinMs, row.holdMaxMs) { a, b -> update { it.copy(holdMinMs = a, holdMaxMs = b) } }
                    MsSlider("Tur sonu bekleme", row.loopDelayMs, 0..15000) { v -> update { it.copy(loopDelayMs = v) } }
                    MsSlider("Tur sonu sapma (±)", row.loopJitterMs, 0..3000) { v -> update { it.copy(loopJitterMs = v) } }
                    RepeatSelector(row.repeatCount) { v -> update { it.copy(repeatCount = v) } }
                }
            }
        }
    }

    if (rename) TextInputDialog("Makro adı", row.name, onDismiss = { rename = false }) { v ->
        update { it.copy(name = v.ifBlank { it.name }) }
    }
    if (picker) KeyPickerSheet(
        layout = layout,
        current = row.steps,
        onAdd = { step -> update { it.copy(steps = it.steps + step) } },
        onUndo = { update { it.copy(steps = it.steps.dropLast(1)) } },
        onDismiss = { picker = false },
    )
    editStep?.let { idx ->
        val step = row.steps.getOrNull(idx)
        if (step == null) editStep = null else StepDialog(
            step = step, label = KeyCatalog.label(step.usage, step.modifiers, layout), index = idx, count = row.steps.size,
            onDismiss = { editStep = null },
            onChange = { ns -> update { it.copy(steps = it.steps.toMutableList().also { l -> l[idx] = ns }) } },
            onMove = { d ->
                update { r ->
                    val l = r.steps.toMutableList(); val j = idx + d
                    if (j in l.indices) { l.add(j, l.removeAt(idx)); editStep = j }
                    r.copy(steps = l)
                }
            },
            onDelete = { editStep = null; update { it.copy(steps = it.steps.toMutableList().also { l -> l.removeAt(idx) }) } },
        )
    }
}

@Composable
private fun MsSlider(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    var dialog by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { dialog = true }) { Text("$value ms", fontWeight = FontWeight.SemiBold) }
        }
        Slider(
            value = value.coerceIn(range).toFloat(),
            onValueChange = { onChange(snap(it, range)) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
        )
    }
    if (dialog) NumberDialog(label, value, 0..600_000, onDismiss = { dialog = false }, onDone = onChange)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HoldRange(min: Int, max: Int, onChange: (Int, Int) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Basılı tutma süresi", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text("$min–$max ms", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
        }
        RangeSlider(
            value = min.toFloat()..max.toFloat(),
            onValueChange = { r -> onChange(r.start.roundToInt(), r.endInclusive.roundToInt().coerceAtLeast(r.start.roundToInt())) },
            valueRange = 5f..500f,
        )
    }
}

@Composable
private fun RepeatSelector(count: Int, onChange: (Int) -> Unit) {
    var dialog by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Tekrar", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        FilterChip(selected = count == 0, onClick = { onChange(0) }, label = { Text("Sınırsız") })
        FilterChip(selected = count > 0, onClick = { dialog = true }, label = { Text(if (count > 0) "$count tur" else "Sayılı") })
    }
    if (dialog) NumberDialog("Tur sayısı", if (count > 0) count else 10, 1..1_000_000, onDismiss = { dialog = false }, onDone = onChange)
}

private fun snap(v: Float, range: IntRange): Int {
    val step = when { range.last > 5000 -> 50; range.last > 1000 -> 10; else -> 1 }
    return ((v / step).roundToInt() * step).coerceIn(range)
}

@Composable
fun NumberDialog(title: String, initial: Int, range: IntRange, onDismiss: () -> Unit, onDone: (Int) -> Unit) {
    var text by remember { mutableStateOf(initial.toString()) }
    val parsed = text.toIntOrNull()?.takeIf { it in range }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it.filter(Char::isDigit).take(7) }, singleLine = true,
                isError = parsed == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { TextButton(enabled = parsed != null, onClick = { onDone(parsed!!); onDismiss() }) { Text("Tamam") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
fun TextInputDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it.take(40) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onDone(text.trim()); onDismiss() }) { Text("Kaydet") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepDialog(
    step: MacroStep, label: String, index: Int, count: Int,
    onDismiss: () -> Unit, onChange: (MacroStep) -> Unit, onMove: (Int) -> Unit, onDelete: () -> Unit,
) {
    var custom by remember(step) { mutableStateOf(step.delayAfterMs != null) }
    var delayText by remember(step) { mutableStateOf((step.delayAfterMs ?: 100).toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${index + 1}. tuş: $label") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Birlikte basılacak tuşlar", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mod.all.forEach { (bit, name) ->
                        FilterChip(
                            selected = step.modifiers and bit != 0,
                            onClick = { onChange(step.copy(modifiers = step.modifiers xor bit)) },
                            label = { Text(name) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = custom, onCheckedChange = {
                        custom = it
                        onChange(step.copy(delayAfterMs = if (it) delayText.toIntOrNull() ?: 100 else null))
                    })
                    Text("Bu tuştan sonra özel bekleme")
                }
                if (custom) OutlinedTextField(
                    value = delayText,
                    onValueChange = { t ->
                        delayText = t.filter(Char::isDigit).take(6)
                        delayText.toIntOrNull()?.let { onChange(step.copy(delayAfterMs = it)) }
                    },
                    suffix = { Text("ms") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Row {
                    TextButton(enabled = index > 0, onClick = { onMove(-1) }) { Text("◀ Öne al") }
                    TextButton(enabled = index < count - 1, onClick = { onMove(1) }) { Text("Sonraya al ▶") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tamam") } },
        dismissButton = { TextButton(onClick = onDelete) { Text("Sil", color = MaterialTheme.colorScheme.error) } },
    )
}
