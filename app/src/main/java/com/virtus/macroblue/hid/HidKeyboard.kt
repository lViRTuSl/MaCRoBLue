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
import android.os.Handler
import android.os.Looper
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

data class BondedHost(val name: String, val address: String, val kind: DeviceKind = DeviceKind.OTHER)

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
    /** Kullanıcının seçtiği bilgisayar (yalnız bilgi için; gelen bağlantılar kabul edilir). */
    var selectedAddress: () -> String? = { null }
    /** Otomatik bağlanma açık mı (son cihaz, sonra eşleşmiş bilgisayar ve TV'ler sırayla denenir). */
    var autoConnectEnabled: () -> Boolean = { true }
    /** Kayıtlı cihaz profillerinin adresleri (en son kullanılan önce). */
    var savedAddresses: () -> List<String> = { emptyList() }

    private val main = Handler(Looper.getMainLooper())
    private var autoIndex = 0
    /** Kullanıcı "Bağlantıyı kes" dediyse kendisi yeniden bağlanana kadar otomatik deneme yapılmaz. */
    @Volatile private var autoPaused = false
    private val autoRunnable = Runnable { autoStep() }

    private fun scheduleAuto(delayMs: Long) {
        main.removeCallbacks(autoRunnable)
        main.postDelayed(autoRunnable, delayMs)
    }

    /** Sıradaki aday cihaza bağlanmayı dener. */
    private fun autoStep() {
        if (!registered || host != null || pending != null || autoPaused || !autoConnectEnabled()) return
        val cands = autoCandidates()
        if (cands.isEmpty()) return
        val addr = cands[autoIndex % cands.size]
        autoIndex++
        connectInternal(addr)
    }

    /** Yalnız kullanıcının seçtiği cihaz; başka cihaz kendiliğinden denenmez. */
    private fun autoCandidates(): List<String> = listOfNotNull(autoConnectAddress())

    /** Bir deneme bitince: turda aday kaldıysa hemen sıradakine, yoksa bir süre sonra baştan. */
    private fun afterAttempt() {
        val n = autoCandidates().size
        if (n == 0) return
        if (autoIndex % n == 0) scheduleAuto(20_000) else scheduleAuto(1_500)
    }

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
            "MaCRoBLue", "MaCRoBLue Klavye + Mouse + Kumanda", "ViRTuS",
            BluetoothHidDevice.SUBCLASS1_COMBO, Descriptor.COMBO,
        )
        val qos = android.bluetooth.BluetoothHidDeviceAppQosSettings(
            android.bluetooth.BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT, 800, 9, 0, 11250,
            android.bluetooth.BluetoothHidDeviceAppQosSettings.MAX,
        )
        val ok = try { h.registerApp(sdp, null, qos, executor, callback) } catch (e: SecurityException) { false }
        log("Klavye hizmeti kaydı istendi: ${if (ok) "tamam" else "BAŞARISIZ"}")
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
            .map { BondedHost(it.name ?: it.address, it.address, deviceKind(it.bluetoothClass)) }
            .sortedWith(compareBy({ it.kind.ordinal }, { it.name.lowercase() }))
    } catch (_: SecurityException) { emptyList() }

    /** Kullanıcı bir cihaz seçti (otomatik bağlanma bundan sonra yalnız bu cihaza yapılır). */
    var onSelect: (String) -> Unit = {}

    /** Kullanıcının seçtiği cihaza bağlan (otomatik bağlanmayı yeniden açar). */
    fun connect(address: String) {
        onSelect(address)
        autoPaused = false
        autoIndex = 0
        connectInternal(address)
    }

    @SuppressLint("MissingPermission")
    private fun connectInternal(address: String) {
        val h = hid
        if (h == null || !registered) {
            // Klavye hizmeti henüz kayıtlı değil: başlat; kayıt bitince seçili cihaza kendiliğinden bağlanılır.
            setState(HidState.STARTING, "Klavye hizmeti başlatılıyor, ardından bağlanılacak…")
            start()
            return
        }
        if (host?.address == address || pending == address) return
        val device = try { adapter?.getRemoteDevice(address) } catch (_: IllegalArgumentException) { null } ?: return
        if (device.bondState != BluetoothDevice.BOND_BONDED) { setState(HidState.READY, "Bu cihaz eşleşmiş değil."); return }
        // Başka bir cihaza bağlıysak önce onu bırak.
        host?.let {
            if (it.address != address) {
                releaseAll()
                userDisconnect = true  // cihaz değiştirme: "bağlantı koptu" uyarısı gösterme
                try { h.disconnect(it) } catch (_: SecurityException) {}
            }
        }
        pending = address
        setState(HidState.CONNECTING, null, deviceName(device), address)
        val ok = try { h.connect(device) } catch (_: SecurityException) { false }
        log("${deviceName(device)} cihazına bağlanma isteği: ${if (ok) "gönderildi" else "BAŞLATILAMADI"}")
        if (!ok) { pending = null; failed(device, "Bağlantı başlatılamadı."); afterAttempt(); return }
        // Bilgisayar yanıt vermezse sessiz kalma: 15 sn sonra nedenini göster.
        main.postDelayed({
            if (pending == address && host == null) {
                log("${deviceName(device)}: 15 sn içinde yanıt yok")
                pending = null
                try { h.disconnect(device) } catch (_: SecurityException) {}
                failed(device, null)
                afterAttempt()
            }
        }, 15_000)
    }

    /** Bağlantı kurulamadı: nedeni ve ne yapılacağını göster. */
    private fun failed(device: BluetoothDevice, reason: String?) {
        val name = deviceName(device)
        setState(
            if (registered) HidState.READY else HidState.OFF,
            (reason?.let { "$it " } ?: "") + "$name bağlantıyı kabul etmedi. Bilgisayar telefonu klavye olarak tanımıyorsa: " +
                "bilgisayarın Bluetooth ayarlarından telefonu kaldırın, telefonda da eşleşmeyi kaldırın, " +
                "sonra uygulama açıkken \"Ekle\" ile yeniden eşleştirin.",
            name, device.address,
        )
        lastFailed.value = device.address
    }

    /** Son bağlanamayan cihaz (ekranda "Tekrar dene" için). */
    val lastFailed = MutableStateFlow<String?>(null)

    @Volatile private var userDisconnect = false
    @Volatile private var acceptNewUntil = 0L

    /** Cihaz ekleme sırasında kısa süre, yeni cihazın kendisinin bağlanmasını kabul et. */
    fun allowNewHost(seconds: Int = 180) { acceptNewUntil = System.currentTimeMillis() + seconds * 1000L }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        userDisconnect = true
        autoPaused = true
        main.removeCallbacks(autoRunnable)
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
        consumer(0, false)
        if (mouseButtons != 0) { mouseButtons = 0; sendRel(0, 0, 0, 0); sendAbs(0) }
        sendLocked()
    }

    private fun clearKeys() = synchronized(lock) { keyCounts.clear(); modCounts.fill(0); mouseButtons = 0 }

    // ---- Medya / kumanda tuşları (Consumer Control) ----

    /** Medya tuşunu basılı (down=true) ya da bırakılmış olarak gönderir. Bağlı cihaz basılıyken kendisi tekrarlar. */
    @SuppressLint("MissingPermission")
    fun consumer(usage: Int, down: Boolean): Boolean = synchronized(lock) {
        val h = hid ?: return false
        val d = host ?: return false
        val u = if (down) usage else 0
        val r = byteArrayOf((u and 0xFF).toByte(), (u shr 8).toByte())
        try { h.sendReport(d, Descriptor.CONSUMER_ID, r) } catch (e: Exception) { Log.w(TAG, "consumer", e); false }
    }

    /** Sistem tuşu: 0 kapat, 1 uyku, 2 uyandır. */
    @SuppressLint("MissingPermission")
    fun system(bit: Int, down: Boolean): Boolean = synchronized(lock) {
        val h = hid ?: return false
        val d = host ?: return false
        val r = byteArrayOf(if (down) (1 shl bit).toByte() else 0)
        try { h.sendReport(d, Descriptor.SYSTEM_ID, r) } catch (e: Exception) { Log.w(TAG, "system", e); false }
    }

    // ---- Fare ----

    enum class Pointer { REL, ABS }

    /** Basılı fare tuşları (bit 0 sol, 1 sağ, 2 orta, 3 geri, 4 ileri). */
    private var mouseButtons = 0
    /** Tuş durumunun gönderildiği işaretçi: son hareket edilen aygıt. */
    private var pointer = Pointer.REL
    private var absX = 16383
    private var absY = 16383

    /** Göreli hareket (+ tekerlek / yatay kaydırma). Büyük değerler parçalara bölünür. */
    fun mouseMove(dx: Int, dy: Int, wheel: Int = 0, pan: Int = 0): Boolean = synchronized(lock) {
        switchPointer(Pointer.REL)
        var x = dx; var y = dy; var w = wheel; var p = pan
        var ok = true
        do {
            val cx = x.coerceIn(-127, 127); val cy = y.coerceIn(-127, 127)
            val cw = w.coerceIn(-127, 127); val cp = p.coerceIn(-127, 127)
            ok = sendRel(cx, cy, cw, cp) && ok
            x -= cx; y -= cy; w -= cw; p -= cp
        } while (x != 0 || y != 0 || w != 0 || p != 0)
        ok
    }

    /** Mutlak konum: 0..32767 aralığı tüm ekranı kaplar. */
    fun mouseAbs(x: Int, y: Int, wheel: Int = 0): Boolean = synchronized(lock) {
        switchPointer(Pointer.ABS)
        absX = x.coerceIn(0, 32767); absY = y.coerceIn(0, 32767)
        sendAbs(wheel)
    }

    fun mouseButton(mask: Int, down: Boolean): Boolean = synchronized(lock) {
        mouseButtons = if (down) mouseButtons or mask else mouseButtons and mask.inv()
        if (pointer == Pointer.ABS) sendAbs(0) else sendRel(0, 0, 0, 0)
    }

    fun mouseReleaseAll(): Boolean = synchronized(lock) {
        mouseButtons = 0
        sendRel(0, 0, 0, 0) and sendAbs(0)
    }

    /** İşaretçi değişirken basılı tuşları yeni aygıta taşı (sürükleme bozulmasın). */
    private fun switchPointer(to: Pointer) {
        if (pointer == to) return
        val held = mouseButtons
        if (held != 0) { mouseButtons = 0; if (pointer == Pointer.ABS) sendAbs(0) else sendRel(0, 0, 0, 0); mouseButtons = held }
        pointer = to
    }

    @SuppressLint("MissingPermission")
    private fun sendRel(dx: Int, dy: Int, wheel: Int, pan: Int): Boolean {
        val h = hid ?: return false
        val d = host ?: return false
        val b = if (pointer == Pointer.REL) mouseButtons else 0
        val r = byteArrayOf(b.toByte(), dx.toByte(), dy.toByte(), wheel.toByte(), pan.toByte())
        return try { h.sendReport(d, Descriptor.MOUSE_ID, r) } catch (e: Exception) { Log.w(TAG, "rel", e); false }
    }

    /** Mutlak işaretçi raporu uyumluluk için kaldırıldı (TV, tablet ve iPad'lerde sorun çıkarıyordu). */
    @Suppress("UNUSED_PARAMETER")
    private fun sendAbs(wheel: Int): Boolean = true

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
            log("Klavye hizmeti ${if (registered) "kayıtlı" else "kayıtlı değil"}")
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
            autoIndex = 0
            scheduleAuto(300)
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            log("${deviceName(device)}: " + when (state) {
                BluetoothProfile.STATE_CONNECTED -> "bağlandı"
                BluetoothProfile.STATE_CONNECTING -> "bağlanıyor"
                BluetoothProfile.STATE_DISCONNECTING -> "ayrılıyor"
                else -> "bağlantı kesildi"
            })
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    val cur = host
                    // Kabul: bağlanmaya çalıştığımız / seçili cihaz, cihaz ekleme sırası ya da
                    // hiç seçim yokken veya henüz profili olmayan, yeni eşleşmiş bir bilgisayar (kendisi bağlanıyor).
                    val wanted = device.address == pending || device.address == selectedAddress() ||
                        System.currentTimeMillis() < acceptNewUntil ||
                        (pending == null && (selectedAddress() == null || device.address !in savedAddresses()))
                    if ((cur != null && cur.address != device.address) || (cur == null && !wanted)) {
                        // Seçilmemiş ya da ikinci bir cihaz kendisi bağlandı: kabul etme.
                        Log.i(TAG, "Seçilmemiş cihaz reddedildi: ${device.address}")
                        log("${deviceName(device)} kendisi bağlanmak istedi, reddedildi (seçili cihaz başka)")
                        try { hid?.disconnect(device) } catch (_: SecurityException) {}
                        return
                    }
                    main.removeCallbacks(autoRunnable)
                    autoIndex = 0
                    pending = null
                    lastFailed.value = null
                    userDisconnect = false
                    host = device
                    setState(HidState.CONNECTED, null, deviceName(device), device.address)
                    synchronized(lock) { sendLocked() }
                    onHostConnected(device.address)
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    if (host == null)
                        setState(HidState.CONNECTING, null, deviceName(device), device.address)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val was = host
                    when {
                        was != null && was.address == device.address -> {
                            host = null
                            clearKeys()
                            val msg = if (userDisconnect) null else
                                "Bağlantı koptu, yeniden bağlanılıyor. Sürerse cihazda telefonu Bluetooth listesinden kaldırıp yeniden eşleştirin."
                            userDisconnect = false
                            setState(if (registered) HidState.READY else HidState.OFF, msg)
                            onHostDisconnected()
                            autoIndex = 0
                            scheduleAuto(3_000)
                        }
                        was == null && pending == device.address -> {
                            pending = null
                            if (userDisconnect) setState(if (registered) HidState.READY else HidState.OFF, null)
                            else failed(device, null)
                            userDisconnect = false
                            afterAttempt()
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
                    when (id.toInt()) {
                        Descriptor.MOUSE_ID -> h.replyReport(device, type, id, ByteArray(5))
                        Descriptor.SYSTEM_ID -> h.replyReport(device, type, id, ByteArray(1))
                        Descriptor.CONSUMER_ID -> h.replyReport(device, type, id, ByteArray(2))
                        Descriptor.REPORT_ID -> h.replyReport(device, type, id, synchronized(lock) { currentReport() })
                        // Windows bilinmeyen rapor sorarsa yanlış rapor değil, açık hata döndür.
                        else -> h.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
                    }
                } else {
                    h.reportError(device, BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ)
                }
            } catch (_: SecurityException) {}
        }

        @SuppressLint("MissingPermission")
        override fun onInterruptData(device: BluetoothDevice, reportId: Byte, data: ByteArray) {
            // Klavye ışıkları (Num/Caps Lock) gibi çıkış raporları: yok say.
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            try { hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS) } catch (_: SecurityException) {}
        }
    }

    @SuppressLint("MissingPermission")
    private fun deviceName(d: BluetoothDevice): String =
        try { d.name ?: d.address } catch (_: SecurityException) { d.address }

    /** Bağlantı günlüğü (en yeni sonda, en fazla 40 satır): tanı için ekranda gösterilir ve kopyalanabilir. */
    val events = MutableStateFlow<List<String>>(emptyList())

    fun log(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        events.update { (it + "$t $msg").takeLast(40) }
    }

    /** Kısa tanı satırı. */
    @SuppressLint("MissingPermission")
    fun diagnostics(): String {
        val st = _status.value
        val bt = try { adapter?.isEnabled } catch (_: SecurityException) { null }
        return "Sürüm ${com.virtus.macroblue.BuildConfig.VERSION_NAME} · Bluetooth ${if (bt == true) "açık" else "kapalı"} · " +
            "hizmet ${if (registered) "kayıtlı" else "kayıtlı değil"} · durum ${st.state} · hedef ${st.hostName ?: "-"} · " +
            "Android ${Build.VERSION.RELEASE} ${Build.MANUFACTURER} ${Build.MODEL}"
    }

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
    const val MOUSE_ID = 2
    const val ABS_ID = 3
    const val CONSUMER_ID = 4
    const val SYSTEM_ID = 5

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

    /** Göreli fare: 5 tuş, X/Y/tekerlek ±127, yatay kaydırma (AC Pan). Report ID 2. */
    private val MOUSE: ByteArray = b(
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, MOUSE_ID, 0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x05, 0x15, 0x00, 0x25, 0x01, 0x95, 0x05, 0x75, 0x01, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x03, 0x81, 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
        0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
        0xC0, 0xC0,
    )

    /** Mutlak işaretçi (tablet gibi): X/Y 0..32767, 5 tuş, tekerlek. Report ID 3. */
    private val ABS: ByteArray = b(
        0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, ABS_ID, 0x09, 0x01, 0xA1, 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x05, 0x15, 0x00, 0x25, 0x01, 0x95, 0x05, 0x75, 0x01, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x03, 0x81, 0x01,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x15, 0x00, 0x26, 0xFF, 0x7F, 0x75, 0x10, 0x95, 0x02, 0x81, 0x02,
        0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
        0xC0, 0xC0,
    )

    /** Medya / kumanda tuşları (Consumer Control): tek 16 bit kullanım kodu, Report ID 4. */
    private val CONSUMER: ByteArray = b(
        0x05, 0x0C, 0x09, 0x01, 0xA1, 0x01, 0x85, CONSUMER_ID,
        0x15, 0x00, 0x26, 0xFF, 0x03, 0x19, 0x00, 0x2A, 0xFF, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00,
        0xC0,
    )

    /** Sistem denetimi: kapat (bit0), uyku (bit1), uyandır (bit2). Report ID 5. */
    private val SYSTEM: ByteArray = b(
        0x05, 0x01, 0x09, 0x80, 0xA1, 0x01, 0x85, SYSTEM_ID,
        0x19, 0x81, 0x29, 0x83, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x03, 0x81, 0x02,
        0x95, 0x05, 0x81, 0x01,
        0xC0,
    )

    /** Klavye + göreli fare + medya + sistem: bilgisayar, TV, tablet ve telefonların hepsinin tanıdığı standart raporlar. */
    val COMBO: ByteArray = KEYBOARD + MOUSE + CONSUMER + SYSTEM
}
