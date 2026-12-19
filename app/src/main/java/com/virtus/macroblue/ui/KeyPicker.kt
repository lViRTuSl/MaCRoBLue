package com.virtus.macroblue.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.virtus.macroblue.hid.HostLayout
import com.virtus.macroblue.hid.KeyCatalog
import com.virtus.macroblue.hid.KeyGroup
import com.virtus.macroblue.hid.Mod
import com.virtus.macroblue.macro.MacroStep

/** Tuş seçici: açık kaldığı sürece art arda dokunulan tuşlar sıraya eklenir. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun KeyPickerSheet(
    layout: HostLayout,
    current: List<MacroStep>,
    onAdd: (MacroStep) -> Unit,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mods by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    var sticky by remember { mutableStateOf(false) }
    val groups = KeyGroup.entries

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tuş ekle", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onUndo, enabled = current.isNotEmpty()) { Icon(Icons.AutoMirrored.Filled.Undo, "Sonuncuyu geri al") }
            }
            Text(
                if (current.isEmpty()) "Sıra boş" else current.joinToString("  →  ") { KeyCatalog.label(it.usage, it.modifiers, layout) },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Mod.all.forEach { (bit, name) ->
                    FilterChip(selected = mods and bit != 0, onClick = { mods = mods xor bit }, label = { Text(name) })
                }
                FilterChip(selected = sticky, onClick = { sticky = !sticky }, label = { Text("Kalıcı") })
            }
            if (mods != 0) {
                OutlinedButton(onClick = { onAdd(MacroStep(0, mods)); if (!sticky) mods = 0 }, modifier = Modifier.padding(top = 4.dp)) {
                    Text("Yalnız ${Mod.label(mods)} ekle")
                }
            }
        }
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 16.dp) {
            groups.forEachIndexed { i, g -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(g.title) }) }
        }
        val keys = remember(tab) { KeyCatalog.keys.filter { it.group == groups[tab] } }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(68.dp),
            modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(keys, key = { it.usage }) { k ->
                FilledTonalButton(
                    onClick = { onAdd(MacroStep(k.usage, mods)); if (!sticky) mods = 0 },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.height(48.dp),
                ) { Text(k.label(layout), maxLines = 1, overflow = TextOverflow.Clip) }
            }
        }
        Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth().padding(16.dp)) { Text("Bitti") }
    }
}
