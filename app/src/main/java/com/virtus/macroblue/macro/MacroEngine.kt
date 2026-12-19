package com.virtus.macroblue.macro

import com.virtus.macroblue.hid.HidKeyboard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.random.Random

data class RowRun(val cycles: Long = 0, val presses: Long = 0)

/**
 * Her makro satırını kendi bağımsız döngüsünde çalıştırır.
 * Satır ayarları her tur başında yeniden okunur; böylece çalışırken yapılan değişiklikler bir sonraki turda geçerli olur.
 */
class MacroEngine(
    private val keyboard: HidKeyboard,
    private val rowProvider: (String) -> MacroRow?,
) {
    private val dispatcher = Executors.newScheduledThreadPool(4) { r ->
        Thread(r, "macro").apply { priority = Thread.MAX_PRIORITY; isDaemon = true }
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val jobs = ConcurrentHashMap<String, Job>()
    private var countdownJob: Job? = null

    private val _runs = MutableStateFlow<Map<String, RowRun>>(emptyMap())
    /** Şu an çalışan satırlar ve sayaçları. */
    val runs: StateFlow<Map<String, RowRun>> = _runs.asStateFlow()

    private val _countdown = MutableStateFlow(0)
    val countdown: StateFlow<Int> = _countdown.asStateFlow()

    val anyRunning: Boolean get() = jobs.isNotEmpty() || countdownJob?.isActive == true

    fun isRunning(id: String) = jobs.containsKey(id)

    fun start(id: String): Boolean {
        if (!keyboard.isConnected) return false
        val row = rowProvider(id) ?: return false
        if (row.steps.isEmpty() || jobs.containsKey(id)) return false
        _runs.update { it + (id to RowRun()) }
        val job = scope.launch { runRow(id) }
        jobs[id] = job
        job.invokeOnCompletion {
            jobs.remove(id, job)
            _runs.update { it - id }
        }
        return true
    }

    /** Etkin satırların hepsini, isteğe bağlı geri sayımdan sonra başlatır. */
    fun startAll(ids: List<String>, delaySec: Int): Boolean {
        if (!keyboard.isConnected || ids.isEmpty()) return false
        countdownJob?.cancel()
        countdownJob = scope.launch {
            for (s in delaySec downTo 1) { _countdown.value = s; delay(1000) }
            _countdown.value = 0
            ids.forEach { start(it) }
        }.also { j -> j.invokeOnCompletion { _countdown.value = 0 } }
        return true
    }

    fun stop(id: String) {
        jobs.remove(id)?.cancel()
        _runs.update { it - id }
        if (jobs.isEmpty()) keyboard.releaseAll()
    }

    fun stopAll() {
        countdownJob?.cancel()
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        _runs.value = emptyMap()
        keyboard.releaseAll()
    }

    private suspend fun runRow(id: String) {
        var cycles = 0L
        while (currentCoroutineContext().isActive) {
            val row = rowProvider(id) ?: break
            if (row.steps.isEmpty()) break
            for (step in row.steps) {
                if (!keyboard.isConnected) return
                val pressed = keyboard.press(step.usage, step.modifiers)
                try {
                    delay(rand(row.holdMinMs, row.holdMaxMs))
                } finally {
                    keyboard.release(step.usage, step.modifiers)
                }
                if (pressed) _runs.update { m -> m[id]?.let { m + (id to it.copy(presses = it.presses + 1)) } ?: m }
                delay(jittered(step.delayAfterMs ?: row.delayMs, row.jitterMs))
            }
            cycles++
            _runs.update { m -> m[id]?.let { m + (id to it.copy(cycles = cycles)) } ?: m }
            if (row.repeatCount > 0 && cycles >= row.repeatCount) break
            delay(jittered(row.loopDelayMs, row.loopJitterMs))
        }
    }

    private fun rand(min: Int, max: Int): Long {
        val lo = min.coerceAtLeast(1)
        val hi = max.coerceAtLeast(lo)
        return Random.nextLong(lo.toLong(), hi.toLong() + 1)
    }

    private fun jittered(base: Int, jitter: Int): Long {
        val j = jitter.coerceAtLeast(0)
        val v = base + if (j == 0) 0 else Random.nextInt(-j, j + 1)
        return v.coerceAtLeast(0).toLong()
    }

    fun shutdown() {
        stopAll()
        dispatcher.close()
    }
}
