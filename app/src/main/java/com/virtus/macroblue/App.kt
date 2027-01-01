package com.virtus.macroblue

import android.app.Application
import android.content.Context
import com.virtus.macroblue.data.Store
import com.virtus.macroblue.hid.DeviceKind
import com.virtus.macroblue.hid.DeviceLink
import com.virtus.macroblue.hid.HidKeyboard
import com.virtus.macroblue.hid.HidState
import com.virtus.macroblue.hid.HostLayout
import com.virtus.macroblue.macro.MacroEngine
import com.virtus.macroblue.macro.SavedDevice
import com.virtus.macroblue.tv.AndroidTv
import com.virtus.macroblue.tv.TV_PREFIX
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
    private val bluetooth = HidKeyboard(context)
    private val androidTv = AndroidTv(context, scope, bluetooth::log)
    /** Seçili cihaza giden tek yol (Bluetooth ya da Wi-Fi TV). */
    val keyboard = DeviceLink(scope, bluetooth, androidTv)
    val engine = MacroEngine(keyboard) { id -> store.state.value.rows.firstOrNull { it.id == id } }
    val updater = Updater(context)

    /** Ön plan hizmetinin çalışıp çalışmadığı. */
    val serviceRunning = MutableStateFlow(false)

    /** Klavye ekranından yazılan metni sırayla gönderir. */
    val typer = com.virtus.macroblue.hid.Typer(keyboard) { layout }
    val discovery = com.virtus.macroblue.hid.Discovery(context, bluetooth)

    init {
        val settings = { store.state.value.settings }
        keyboard.selected = { settings().lastHost }
        keyboard.saved = { a -> settings().devices.firstOrNull { it.address == a } }
        keyboard.autoConnect = { settings().autoReconnect }
        keyboard.onSwitch = { engine.stopAll(); typer.cancel() }
        bluetooth.onHostConnected = { addr -> keyboard.bluetoothSelected(); rememberDevice(addr) }
        bluetooth.onSelect = { addr -> if (settings().lastHost != addr) store.updateSettings { it.copy(lastHost = addr) }; if (!addr.startsWith(TV_PREFIX)) keyboard.bluetoothSelected() }
        bluetooth.onBeforeConnect = { discovery.stop() }
        bluetooth.selectedAddress = { settings().lastHost?.takeIf { !it.startsWith(TV_PREFIX) } }
        bluetooth.savedKind = { a -> keyboard.saved(a)?.let { d -> runCatching { DeviceKind.valueOf(d.kind) }.getOrNull() } }
        bluetooth.autoConnectEnabled = { settings().autoReconnect }
        bluetooth.onHostDisconnected = { if (!keyboard.isTv) engine.stopAll() }
        androidTv.onConnected = { addr -> keyboard.tvConnected(addr); rememberDevice(addr) }
        androidTv.onDisconnected = { if (keyboard.isTv) engine.stopAll() }
        androidTv.onHost = { addr, host -> store.updateSettings { s -> s.copy(devices = s.devices.map { if (it.address == addr) it.copy(host = host) else it }) } }
        // Önceki oturumda geçici ad kaldıysa asıl adı geri koy.
        if (store.state.value.settings.savedBtName != null) pairingName(false)
    }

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
        val bonded = bluetooth.bondedHosts().firstOrNull { it.address == addr }
        val isTv = addr.startsWith(TV_PREFIX)
        val name = (if (isTv) androidTv.status.value.hostName else bluetooth.status.value.hostName) ?: bonded?.name ?: addr
        val kind = if (isTv) DeviceKind.TV else bonded?.kind
        store.updateSettings { st ->
            val old = st.devices.firstOrNull { it.address == addr }
            val dev = SavedDevice(
                address = addr,
                name = old?.name ?: name,
                kind = kind?.name ?: old?.kind ?: "OTHER",
                lastUsed = System.currentTimeMillis(),
                // İlk bağlantıda türe göre uygun ekran: TV'de kumanda, bilgisayarda touchpad.
                tab = old?.tab ?: when (kind) {
                    DeviceKind.TV -> 0
                    DeviceKind.COMPUTER -> 1
                    else -> -1
                },
                host = androidTv.found.value.firstOrNull { it.address == addr }?.host ?: old?.host,
            )
            st.copy(
                lastHost = addr,
                // Sıra sabit kalır: cihazlar arasında gidip gelirken kartlar yer değiştirmesin. 20'yi aşarsa en eskisi düşer.
                devices = (if (old != null) st.devices.map { if (it.address == addr) dev else it } else st.devices + dev)
                    .let { l -> if (l.size <= 20) l else l - l.minBy { it.lastUsed } },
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

    fun forgetDevice(addr: String) {
        if (keyboard.status.value.hostAddress == addr) keyboard.disconnect()
        store.updateSettings { st -> st.copy(devices = st.devices.filterNot { it.address == addr }, lastHost = st.lastHost.takeIf { it != addr }) }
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
