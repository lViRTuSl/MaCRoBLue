package com.virtus.macroblue.hid

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

enum class HidState { OFF, NO_PERMISSION, BT_DISABLED, STARTING, READY, CONNECTING, CONNECTED, ERROR }

data class HidStatus(
    val state: HidState = HidState.OFF,
    val hostName: String? = null,
    val hostAddress: String? = null,
    val message: String? = null,
)

data class BondedHost(val name: String, val address: String)

/**
 * Telefonu Android'in BluetoothHidDevice profiliyle standart bir HID klavye olarak sunar.
 * Birden fazla makro satırı aynı anda tuş basabildiği için basılı tuşlar sayaçla tutulur
 * ve her değişimde tam klavye raporu tek kilit altında gönderilir.
 */
class HidKeyboard(private val context: Context) {

    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile private var hid: BluetoothHidDevice? = null
    @Volatile private var host: BluetoothDevice? = null
    @Volatile private var registered = false

    private val _status = MutableStateFlow(HidStatus())
    val status: StateFlow<HidStatus> = _status.asStateFlow()

    /** Bağlanılan bilgisayarın adresi (otomatik yeniden bağlanma için saklanır). */
    var onHostConnected: (String) -> Unit = {}
    /** Bağlantı koptuğunda makroların durdurulması için. */
    var onHostDisconnected: () -> Unit = {}
    /** Kayıt tamamlandığında yeniden bağlanılacak adres. */
    var autoConnectAddress: () -> String? = { null }
    /** Kullanıcının seçtiği bilgisayar; başka cihazlardan gelen bağlantılar reddedilir. */
    var selectedAddress: () -> String? = { null }

    /** Şu an bağlanmaya çalışılan adres (yalnız bu adresin olayları işlenir). */
    @Volatile private var pending: String? = null

    private val lock = Any()
    private val keyCounts = LinkedHashMap<Int, Int>()
    private val modCounts = IntArray(8)

    val isConnected: Boolean get() = host != null && _status.value.state == HidState.CONNECTED

    fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun start() {
        val a = adapter
        when {
            a == null -> { setState(HidState.ERROR, "Bu cihazda Bluetooth yok."); return }
            !hasPermission() -> { setState(HidState.NO_PERMISSION, "Bluetooth izni gerekli."); return }
            !a.isEnabled -> { setState(HidState.BT_DISABLED, "Bluetooth kapalı."); return }
        }
        if (hid != null) { if (!registered) register(); return }
        setState(HidState.STARTING, null)
        val ok = a!!.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile != BluetoothProfile.HID_DEVICE) return
                hid = proxy as BluetoothHidDevice
                register()
            }

            override fun onServiceDisconnected(profile: Int) {
                if (profile != BluetoothProfile.HID_DEVICE) return
                hid = null; registered = false; host = null
                clearKeys()
                setState(HidState.OFF, "Bluetooth HID hizmeti kapandı.")
                onHostDisconnected()
            }
        }, BluetoothProfile.HID_DEVICE)
        if (!ok) setState(HidState.ERROR, "Bluetooth HID profili açılamadı.")
    }

    @SuppressLint("MissingPermission")
    private fun register() {
        val h = hid ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "MaCRoBLue Klavye", "MaCRoBLue Bluetooth Keyboard", "ViRTuS",
            BluetoothHidDevice.SUBCLASS1_KEYBOARD, Descriptor.KEYBOARD,
        )
        val ok = try { h.registerApp(sdp, null, null, executor, callback) } catch (e: SecurityException) { false }
        if (!ok) setState(HidState.ERROR, "Klavye profili kaydedilemedi. Başka bir uygulama Bluetooth klavye olarak çalışıyor olabilir; Bluetooth'u kapatıp açmayı deneyin.")
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        releaseAll()
        val h = hid
        try {
            host?.let { h?.disconnect(it) }
            if (registered) h?.unregisterApp()
        } catch (_: SecurityException) {}
        registered = false
        host = null; pending = null
        h?.let { adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it) }
        hid = null
        setState(HidState.OFF, null)
    }

    @SuppressLint("MissingPermission")
    fun bondedHosts(): List<BondedHost> = try {
        if (!hasPermission()) emptyList()
        else adapter?.bondedDevices.orEmpty()
            .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
            .map { BondedHost(it.name ?: it.address, it.address) }
            .sortedBy { it.name.lowercase() }
    } catch (_: SecurityException) { emptyList() }

    @SuppressLint("MissingPermission")
    fun connect(address: String) {
        val h = hid ?: return
        if (!registered) return
        if (host?.address == address || pending == address) return
        val device = try { adapter?.getRemoteDevice(address) } catch (_: IllegalArgumentException) { null } ?: return
        if (device.bondState != BluetoothDevice.BOND_BONDED) { setState(HidState.READY, "Bu cihaz eşleşmiş değil."); return }
        // Başka bir cihaza bağlıysak önce onu bırak.
        host?.let { if (it.address != address) { releaseAll(); try { h.disconnect(it) } catch (_: SecurityException) {} } }
        pending = address
        setState(HidState.CONNECTING, null, deviceName(device), address)
        val ok = try { h.connect(device) } catch (_: SecurityException) { false }
        if (!ok) { pending = null; setState(HidState.READY, "Bağlantı başlatılamadı.") }
    }

    @Volatile private var userDisconnect = false
    @Volatile private var acceptNewUntil = 0L

    /** "Yeni eşleştir" sonrası kısa süre, bilgisayardan gelen yeni bağlantıyı kabul et. */
    fun allowNewHost(seconds: Int = 180) { acceptNewUntil = System.currentTimeMillis() + seconds * 1000L }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        userDisconnect = true
        val d = host ?: pending?.let { a -> try { adapter?.getRemoteDevice(a) } catch (_: Exception) { null } } ?: return
        releaseAll()
        try { hid?.disconnect(d) } catch (_: SecurityException) {}
    }

    // ---- Tuş durumu ----

    /** Tuşa (ve değiştiricilere) bas; rapor gönderilemezse false döner. */
    fun press(usage: Int, modifiers: Int): Boolean = synchronized(lock) {
        if (usage != 0) keyCounts[usage] = (keyCounts[usage] ?: 0) + 1
        for (bit in 0 until 8) if (modifiers and (1 shl bit) != 0) modCounts[bit]++
        sendLocked()
    }

    fun release(usage: Int, modifiers: Int): Boolean = synchronized(lock) {
        if (usage != 0) {
            val c = (keyCounts[usage] ?: 0) - 1
            if (c <= 0) keyCounts.remove(usage) else keyCounts[usage] = c
        }
        for (bit in 0 until 8) if (modifiers and (1 shl bit) != 0 && modCounts[bit] > 0) modCounts[bit]--
        sendLocked()
    }

    /** Tüm tuşları bırakır (acil durdurma, bağlantı kopması). */
    fun releaseAll() = synchronized(lock) {
        keyCounts.clear(); modCounts.fill(0)
        sendLocked()
    }

    private fun clearKeys() = synchronized(lock) { keyCounts.clear(); modCounts.fill(0) }

    private fun currentReport(): ByteArray {
        val r = ByteArray(8)
        var mods = 0
        for (bit in 0 until 8) if (modCounts[bit] > 0) mods = mods or (1 shl bit)
        r[0] = mods.toByte()
        keyCounts.keys.take(6).forEachIndexed { i, u -> r[2 + i] = u.toByte() }
        return r
    }

    @SuppressLint("MissingPermission")
    private fun sendLocked(): Boolean {
        val h = hid ?: return false
        val d = host ?: return false
        return try { h.sendReport(d, Descriptor.REPORT_ID, currentReport()) } catch (e: Exception) {
            Log.w(TAG, "sendReport", e); false
        }
    }

    // ---- Geri çağrılar ----

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            val wasRegistered = this@HidKeyboard.registered
            this@HidKeyboard.registered = registered
            if (!registered) {
                host = null; pending = null
                clearKeys()
                setState(HidState.OFF, null)
                return
            }
            // Bu geri çağrı bağlantı sırasında tekrar gelebilir; yalnız ilk kayıtta işlem yap.
            // pluggedDevice'a bilerek bağlanılmaz: sistem rastgele eşleşmiş bir cihaz verebiliyor.
            if (wasRegistered) return
            setState(HidState.READY, null)
            autoConnectAddress()?.let { connect(it) }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    val sel = selectedAddress()
                    val expected = pending ?: sel
                    if (expected != null && device.address != expected && System.currentTimeMillis() > acceptNewUntil) {
                        // Seçilmemiş bir cihaz bağlandı: kabul etme.
                        Log.i(TAG, "Seçilmemiş cihaz reddedildi: ${device.address}")
                        try { hid?.disconnect(device) } catch (_: SecurityException) {}
                        return
                    }
                    pending = null
                    userDisconnect = false
                    host = device
                    setState(HidState.CONNECTED, null, deviceName(device), device.address)
                    synchronized(lock) { sendLocked() }
                    onHostConnected(device.address)
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    val expected = pending ?: selectedAddress()
                    if (host == null && (expected == null || device.address == expected))
                        setState(HidState.CONNECTING, null, deviceName(device), device.address)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val was = host
                    when {
                        was != null && was.address == device.address -> {
                            host = null
                            clearKeys()
                            val msg = if (userDisconnect) null else
                                "Bağlantı koptu. Tekrarlarsa bilgisayarda telefonu Bluetooth listesinden kaldırıp \"Yeni eşleştir\" ile yeniden eşleştirin."
                            userDisconnect = false
                            setState(if (registered) HidState.READY else HidState.OFF, msg)
                            onHostDisconnected()
                        }
                        was == null && pending == device.address -> {
                            pending = null
                            val msg = if (userDisconnect) null else
                                "Bağlanılamadı. Bilgisayarın Bluetooth'u açık mı? Sürerse telefonu bilgisayarda kaldırıp yeniden eşleştirin."
                            userDisconnect = false
                            setState(if (registered) HidState.READY else HidState.OFF, msg)
                        }
                        // Başka cihazların olaylarını yok say.
                    }
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val h = hid ?: return
            try {
                if (type == BluetoothHidDevice.REPORT_TYPE_INPUT) {
                    val report = synchronized(lock) { currentReport() }
                    h.replyReport(device, type, Descriptor.REPORT_ID.toByte(), report)
                } else {
                    h.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ)
                }
            } catch (_: SecurityException) {}
        }

        @SuppressLint("MissingPermission")
        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            try { hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS) } catch (_: SecurityException) {}
        }
    }

    @SuppressLint("MissingPermission")
    private fun deviceName(d: BluetoothDevice): String =
        try { d.name ?: d.address } catch (_: SecurityException) { d.address }

    private fun setState(s: HidState, msg: String?, name: String? = null, address: String? = null) {
        _status.update {
            HidStatus(
                state = s,
                hostName = name ?: if (s == HidState.CONNECTED || s == HidState.CONNECTING) it.hostName else null,
                hostAddress = address ?: if (s == HidState.CONNECTED || s == HidState.CONNECTING) it.hostAddress else null,
                message = msg,
            )
        }
    }

    private companion object { const val TAG = "HidKeyboard" }
}

private object Descriptor {
    const val REPORT_ID = 1

    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    /** Standart 8 baytlık klavye girişi + 5 LED çıkışı, Report ID 1. */
    val KEYBOARD: ByteArray = b(
        0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, REPORT_ID,
        0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
        0x95, 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x91, 0x02,
        0x95, 0x01, 0x75, 0x03, 0x91, 0x01,
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x26, 0xFF, 0x00, 0x05, 0x07, 0x19, 0x00, 0x2A, 0xFF, 0x00, 0x81, 0x00,
        0xC0,
    )
}
