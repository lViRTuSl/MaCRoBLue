package com.virtus.macroblue

import android.app.Application
import android.content.Context
import com.virtus.macroblue.data.Store
import com.virtus.macroblue.hid.HidKeyboard
import com.virtus.macroblue.hid.HidState
import com.virtus.macroblue.hid.HostLayout
import com.virtus.macroblue.macro.MacroEngine
import com.virtus.macroblue.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

class App : Application() {
    lateinit var hub: Hub
        private set

    override fun onCreate() {
        super.onCreate()
        hub = Hub(this)
    }
}

val Context.hub: Hub get() = (applicationContext as App).hub

/** Uygulama genelinde tek örnek: depolama, Bluetooth klavye ve makro motoru. */
class Hub(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val store = Store(context, scope)
    val keyboard = HidKeyboard(context)
    val engine = MacroEngine(keyboard) { id -> store.state.value.rows.firstOrNull { it.id == id } }
    val updater = Updater(context)
    /** Dış komut alıcıları için giriş noktası (Wi-Fi / Bluetooth, sonraki sürümler). */
    val commands = com.virtus.macroblue.remote.CommandRouter(this)

    /** Ön plan hizmetinin çalışıp çalışmadığı. */
    val serviceRunning = MutableStateFlow(false)

    init {
        keyboard.onHostConnected = { addr ->
            if (store.state.value.settings.lastHost != addr) store.updateSettings { it.copy(lastHost = addr) }
        }
        keyboard.selectedAddress = { store.state.value.settings.lastHost }
        keyboard.onHostDisconnected = { engine.stopAll() }
        if (store.state.value.settings.token.isEmpty()) store.updateSettings { it.copy(token = newToken()) }
        keyboard.autoConnectAddress = {
            store.state.value.settings.let { if (it.autoReconnect) it.lastHost else null }
        }
    }

    /** Ayarlara göre komut sunucularını (TCP / Bluetooth seri) açar ya da kapatır. */
    fun applyServers(context: Context, enabled: Boolean) {
        commands.stopAll()
        if (!enabled) return
        val s = store.state.value.settings
        if (s.tcpServer) commands.register(com.virtus.macroblue.remote.TcpCommandServer(s.tcpPort))
        if (s.btServer && keyboard.hasPermission()) commands.register(com.virtus.macroblue.remote.BtCommandServer(context.applicationContext))
    }

    val layout: HostLayout
        get() = runCatching { HostLayout.valueOf(store.state.value.settings.hostLayout) }.getOrDefault(HostLayout.TR_Q)

    val isConnected: Boolean get() = keyboard.status.value.state == HidState.CONNECTED

    /** Hiçbir şey çalışmıyorsa etkin satırları başlatır, çalışıyorsa hepsini durdurur. */
    fun toggleAll(): Boolean {
        if (engine.anyRunning) { engine.stopAll(); return true }
        val s = store.state.value
        val ids = s.rows.filter { it.enabled && it.steps.isNotEmpty() }.map { it.id }
        return engine.startAll(ids, s.settings.startDelaySec)
    }
}

/** 12 karakterlik rastgele erişim anahtarı (karışmayan harf ve rakamlar). */
fun newToken(): String {
    val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
    val rnd = java.security.SecureRandom()
    return (1..12).map { chars[rnd.nextInt(chars.length)] }.joinToString("")
}
