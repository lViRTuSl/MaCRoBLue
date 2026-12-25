package com.virtus.macroblue

import android.app.Application
import android.content.Context
import com.virtus.macroblue.data.Store
import com.virtus.macroblue.hid.HidKeyboard
import com.virtus.macroblue.hid.HidState
import com.virtus.macroblue.hid.HostLayout
import com.virtus.macroblue.macro.MacroEngine
import com.virtus.macroblue.macro.SavedDevice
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

    /** Ön plan hizmetinin çalışıp çalışmadığı. */
    val serviceRunning = MutableStateFlow(false)

    init {
        keyboard.onHostConnected = { addr -> rememberDevice(addr) }
        keyboard.onSelect = { addr ->
            if (store.state.value.settings.lastHost != addr) store.updateSettings { it.copy(lastHost = addr) }
        }
        keyboard.selectedAddress = { store.state.value.settings.lastHost }
        keyboard.onHostDisconnected = { engine.stopAll() }
        keyboard.autoConnectAddress = {
            store.state.value.settings.let { if (it.autoReconnect) it.lastHost else null }
        }
        keyboard.autoConnectEnabled = { store.state.value.settings.autoReconnect }
        keyboard.savedAddresses = { store.state.value.settings.devices.map { it.address } }
        // Önceki oturumda geçici ad kaldıysa asıl adı geri koy.
        if (store.state.value.settings.savedBtName != null) pairingName(false)
    }

    /** Klavye ekranından yazılan metni sırayla gönderir. */
    val typer = com.virtus.macroblue.hid.Typer(keyboard) { layout }
    val discovery = com.virtus.macroblue.hid.Discovery(context, keyboard)

    /** Eşleştirme sırasında telefonun Bluetooth adını "MaCRoBLue Klavye-Mouse" yapar; kapatınca asıl adı geri koyar. */
    fun pairingName(on: Boolean) {
        val s = store.state.value.settings
        if (on && s.pairAsMacroblue) {
            val old = discovery.setAdapterName(PAIR_NAME)
            if (old != null && old != PAIR_NAME && s.savedBtName == null) store.updateSettings { it.copy(savedBtName = old) }
            keyboard.log("Bluetooth adı geçici olarak \"$PAIR_NAME\" yapıldı")
        } else if (!on) {
            s.savedBtName?.let { orig ->
                discovery.setAdapterName(orig)
                store.updateSettings { it.copy(savedBtName = null) }
                keyboard.log("Bluetooth adı geri alındı: $orig")
            }
        }
    }

    /** Bağlanılan cihazı profil olarak kaydeder; bu cihazda en son açık olan sekmeye geçer. */
    private fun rememberDevice(addr: String) {
        val bonded = keyboard.bondedHosts().firstOrNull { it.address == addr }
        val name = keyboard.status.value.hostName ?: bonded?.name ?: addr
        store.updateSettings { st ->
            val old = st.devices.firstOrNull { it.address == addr }
            val dev = SavedDevice(
                address = addr,
                name = old?.name ?: name,
                kind = bonded?.kind?.name ?: old?.kind ?: "OTHER",
                lastUsed = System.currentTimeMillis(),
                // İlk bağlantıda türe göre uygun ekran: TV'de kumanda, bilgisayarda touchpad.
                tab = old?.tab ?: when (bonded?.kind) {
                    com.virtus.macroblue.hid.DeviceKind.TV -> 0
                    com.virtus.macroblue.hid.DeviceKind.COMPUTER -> 1
                    else -> -1
                },
            )
            st.copy(
                lastHost = addr,
                devices = (listOf(dev) + st.devices.filterNot { it.address == addr }).take(20),
                tab = if (dev.tab >= 0) dev.tab else st.tab,
            )
        }
    }

    /** Sekme değişince hem genel ayarı hem bağlı cihazın profilini günceller. */
    fun setTab(t: Int) = store.updateSettings { st ->
        val cur = keyboard.status.value.hostAddress.takeIf { isConnected }
        st.copy(tab = t, devices = st.devices.map { if (it.address == cur) it.copy(tab = t) else it })
    }

    fun renameDevice(addr: String, name: String) = store.updateSettings { st ->
        st.copy(devices = st.devices.map { if (it.address == addr) it.copy(name = name.ifBlank { it.name }) else it })
    }

    fun forgetDevice(addr: String) = store.updateSettings { st ->
        st.copy(devices = st.devices.filterNot { it.address == addr }, lastHost = st.lastHost.takeIf { it != addr })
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

const val PAIR_NAME = "MaCRoBLue Klavye-Mouse"
