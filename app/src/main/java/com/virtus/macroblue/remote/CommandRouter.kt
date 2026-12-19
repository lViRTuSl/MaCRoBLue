package com.virtus.macroblue.remote

import com.virtus.macroblue.Hub

/**
 * Dış kaynaklardan (ileride Wi-Fi / Bluetooth üzerinden başka bir uygulama) gelen komutların ortak girişi.
 * Her taşıyıcı (alıcı) komutu bu modele çevirip [CommandRouter.dispatch] ile iletir.
 */
sealed interface RemoteCommand {
    /** Tek tuş vuruşu (doğrudan basış). */
    data class Tap(val usage: Int, val modifiers: Int = 0, val holdMs: Long = 40) : RemoteCommand
    /** Tuşu basılı tut / bırak. */
    data class Down(val usage: Int, val modifiers: Int = 0) : RemoteCommand
    data class Up(val usage: Int, val modifiers: Int = 0) : RemoteCommand
    /** Kayıtlı makro satırını başlat / durdur (ad veya kimlik ile). */
    data class StartMacro(val idOrName: String) : RemoteCommand
    data class StopMacro(val idOrName: String) : RemoteCommand
    data object StopAll : RemoteCommand
}

/** Bir komut kaynağı; ileride eklenecek Wi-Fi ve Bluetooth alıcıları bunu uygular. */
interface CommandSource {
    val name: String
    fun start(router: CommandRouter)
    fun stop()
}

class CommandRouter(private val hub: Hub) {
    private val sources = mutableListOf<CommandSource>()

    fun register(source: CommandSource) { sources += source; source.start(this) }
    fun stopAll() { sources.forEach { it.stop() }; sources.clear() }

    fun dispatch(cmd: RemoteCommand): Boolean {
        val kb = hub.keyboard
        return when (cmd) {
            is RemoteCommand.Tap -> {
                if (!kb.isConnected) return false
                kb.press(cmd.usage, cmd.modifiers)
                Thread.sleep(cmd.holdMs.coerceIn(1, 2000))
                kb.release(cmd.usage, cmd.modifiers)
            }
            is RemoteCommand.Down -> kb.press(cmd.usage, cmd.modifiers)
            is RemoteCommand.Up -> kb.release(cmd.usage, cmd.modifiers)
            is RemoteCommand.StartMacro -> find(cmd.idOrName)?.let { hub.engine.start(it) } ?: false
            is RemoteCommand.StopMacro -> find(cmd.idOrName)?.let { hub.engine.stop(it); true } ?: false
            RemoteCommand.StopAll -> { hub.engine.stopAll(); true }
        }
    }

    private fun find(key: String): String? =
        hub.store.state.value.rows.firstOrNull { it.id == key || it.name.equals(key, ignoreCase = true) }?.id
}
