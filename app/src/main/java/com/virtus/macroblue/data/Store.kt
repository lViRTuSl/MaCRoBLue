package com.virtus.macroblue.data

import android.content.Context
import com.virtus.macroblue.macro.AppSettings
import com.virtus.macroblue.macro.MacroRow
import com.virtus.macroblue.macro.SavedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import java.io.File

/** Makro satırları ve ayarları tek bir JSON dosyasında tutar; değişiklikler kısa gecikmeyle diske yazılır. */
@OptIn(FlowPreview::class)
class Store(context: Context, scope: CoroutineScope) {
    private val file = File(context.filesDir, "state.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SavedState> = _state.asStateFlow()

    init {
        _state.drop(1).debounce(400).onEach { save(it) }.launchIn(scope + Dispatchers.IO)
    }

    private fun load(): SavedState = try {
        if (file.exists()) json.decodeFromString(SavedState.serializer(), file.readText()) else SavedState()
    } catch (_: Exception) { SavedState() }

    private fun save(s: SavedState) {
        try {
            val tmp = File(file.parentFile, "state.json.tmp")
            tmp.writeText(json.encodeToString(SavedState.serializer(), s))
            tmp.renameTo(file)
        } catch (_: Exception) {}
    }

    fun exportJson(): String = json.encodeToString(SavedState.serializer(), _state.value)

    fun importJson(text: String): Boolean = try {
        val s = json.decodeFromString(SavedState.serializer(), text)
        _state.value = s.copy(settings = _state.value.settings)
        true
    } catch (_: Exception) { false }

    fun updateRow(id: String, f: (MacroRow) -> MacroRow) =
        _state.update { s -> s.copy(rows = s.rows.map { if (it.id == id) f(it) else it }) }

    fun addRow(row: MacroRow = MacroRow()) = _state.update { it.copy(rows = it.rows + row) }

    fun removeRow(id: String) = _state.update { s -> s.copy(rows = s.rows.filterNot { it.id == id }) }

    fun duplicateRow(id: String) = _state.update { s ->
        val i = s.rows.indexOfFirst { it.id == id }
        if (i < 0) s else {
            val copy = s.rows[i].copy(id = java.util.UUID.randomUUID().toString(), name = s.rows[i].name + " (kopya)")
            s.copy(rows = s.rows.toMutableList().apply { add(i + 1, copy) })
        }
    }

    fun moveRow(id: String, delta: Int) = _state.update { s ->
        val i = s.rows.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in s.rows.indices) s
        else s.copy(rows = s.rows.toMutableList().apply { add(j, removeAt(i)) })
    }

    fun updateSettings(f: (AppSettings) -> AppSettings) = _state.update { it.copy(settings = f(it.settings)) }
}

private operator fun CoroutineScope.plus(d: kotlinx.coroutines.CoroutineDispatcher): CoroutineScope =
    CoroutineScope(coroutineContext + d)
