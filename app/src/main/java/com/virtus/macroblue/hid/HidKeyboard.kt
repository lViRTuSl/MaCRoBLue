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
 * Telefonu Android'in BluetoothHidDevice profiliyle standart bir HID klavye + fare + kumanda olarak sunar.
 *
 * Bağlantı kuralları (bütün durum ana iş parçacığında tutulur):
 * - Yeni eşleşmede önce karşı cihazın bağlanması beklenir. Güncel Android'ler kendilerinin beklemediği HID bağlantısını
 *   bir saniye içinde atar; Windows da sürücüyü kurarken kendisi bağlanır, aynı anda telefondan bağlanmak çakışır.
 * - Android aynı anda tek HID bağlantısı taşır: cihaz değiştirirken önce eskisinin kapanması beklenir.
 * - Her denemenin zamanlayıcısı [gen] ile kendisine bağlıdır; eski bir zamanlayıcı yeni denemeyi kesemez.
 *
 * Birden fazla makro aynı anda tuş basabildiği için basılı tuşlar sayaçla tutulur, her değişimde tam rapor gider.
 */
class HidKeyboard(private val context: Context) {

    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private fun onMain(f: () -> Unit) { if (Looper.myLooper() == Looper.getMainLooper()) f() else main.post(f) }

    @Volatile private var hid: BluetoothHidDevice? = null
    @Volatile private var host: BluetoothDevice? = null
    /** Klavye hizmeti sistemde kayıtlı mı. Kayıtlı değilken eşleşen cihaz telefonu klavye olarak tanımaz. */
    val ready = MutableStateFlow(false)
    private var registered: Boolean by ready::value

    private val _status = MutableStateFlow(HidStatus())
    val status: StateFlow<HidStatus> = _status.asStateFlow()
    val failure = MutableStateFlow<Failure?>(null)

    var onHostConnected: (String) -> Unit = {}
    /** Bağlantı koptuğunda makroların durdurulması için. */
    var onHostDisconnected: () -> Unit = {}
    /** Kullanıcı bir cihaz seçti (otomatik bağlanma bundan sonra yalnız bu cihaza yapılır). */
    var onSelect: (String) -> Unit = {}
    /** Bağlanmadan önce taramayı durdurmak için: tarama sürerken bağlantı istekleri boşa düşer. */
    var onBeforeConnect: () -> Unit = {}
    /** Seçili Bluetooth cihazı; seçili cihaz Wi-Fi TV ise ya da seçim yoksa null. */
    var selectedAddress: () -> String? = { null }
    var autoConnectEnabled: () -> Boolean = { true }
    /** Profildeki tür; Bluetooth sınıfından güvenilirdir. */
    var savedKind: (String) -> DeviceKind? = { null }

    // ---- Bağlantı durumu (yalnız ana iş parçacığı) ----

    private var binding = false
    private var stopping = false
    private var registerTries = 0
    /** Kayıt istendi, sistemin yanıtı bekleniyor. */
    private var registering = false
    private var retryPending = false
    /** Bağlanılmak istenen adres. */
    private var target: String? = null
    private var attempt = 0
    private var gen = 0
    private var inFlight = false
    private var inFlightDevice: BluetoothDevice? = null
    /** Başka yoldaki cihaz (Wi-Fi TV) seçili: eldeki bağlantı açık durur ama tuş gitmez, koparsa kendiliğinden yenilenmez. */
    private var background = false
    /** Tuş gönderimi kapalı: cihaz bırakılıyor ya da seçili değil. */
    @Volatile private var muted = false
    private var silent = false
    private var silentWait = 30_000L
    private var paused = false
    private var expectDrop = false
    private var connectedAt = 0L
    private var quickDrops = 0
    private var acceptNewUntil = 0L
    /** Cihaz eklerken bırakılan eski cihaz; kendiliğinden geri bağlanıp eklemeyi bozmasın. */
    private var avoid: String? = null
    private var pairingOpen = false

    private val lock = Any()
    private val keyCounts = LinkedHashMap<Int, Int>()
    private val modCounts = IntArray(8)

    val isConnected: Boolean get() = host != null && !muted && _status.value.state == HidState.CONNECTED
    val accepting: Boolean get() = System.currentTimeMillis() < acceptNewUntil

    /** Yalnız şu anki adım hâlâ geçerliyse çalışan gecikmeli iş. */
    private fun later(ms: Long, f: () -> Unit) { val g = ++gen; main.postDelayed({ if (g == gen) f() }, ms) }

    fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun start() = onMain { startNow() }

    @SuppressLint("MissingPermission")
    private fun startNow() {
        val a = adapter
        when {
            a == null -> { setState(HidState.ERROR, "Bu cihazda Bluetooth yok."); return }
            !hasPermission() -> { setState(HidState.NO_PERMISSION, "Bluetooth izni gerekli."); return }
            !a.isEnabled -> { setState(HidState.BT_DISABLED, "Bluetooth kapalı."); return }
        }
        stopping = false
        if (hid != null) {
            // Kayıt sürüyorsa araya girme; takıldıysa (hata ekranı) baştan dene.
            if (!registered && !registering && !retryPending) { registerTries = 0; setState(HidState.STARTING, null); register() }
            else if (registered && silent && host == null && !inFlight) { silentWait = 30_000; begin() }  // uygulama öne geldi: beklemeden dene
            return
        }
        if (binding) return  // açılışta birkaç yerden çağrılır; ikinci kayıt birincisini bozar
        binding = true
        if (_status.value.state != HidState.CONNECTING) setState(HidState.STARTING, null)
        val ok = a!!.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) = onMain {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    binding = false
                    hid = proxy as BluetoothHidDevice
                    registerTries = 0
                    register()
                }
            }

            override fun onServiceDisconnected(profile: Int) = onMain {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    binding = false
                    val had = host != null
                    hid = null; registered = false; registering = false; host = null; inFlight = false; gen++
                    clearKeys()
                    setState(HidState.OFF, "Bluetooth hizmeti kapandı.")
                    if (had) onHostDisconnected()
                }
            }
        }, BluetoothProfile.HID_DEVICE)
        if (!ok) { binding = false; setState(HidState.ERROR, NO_HID) }
        else main.postDelayed({ if (binding) { binding = false; setState(HidState.ERROR, NO_HID) } }, 10_000)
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
        registering = true
        val ok = try { h.registerApp(sdp, null, qos, executor, callback) } catch (e: SecurityException) { false }
        log("Klavye hizmeti kaydı ${registerTries + 1}: ${if (ok) "istendi" else "REDDEDİLDİ"}")
        // Kabul edilen kayıt geri çağrıyla tamamlanır (sistem önce kendi HID tarafını kapatır); gelmezse baştan alınır.
        if (ok) retryRegister(8_000) else releaseStale()
    }

    /**
     * Android başarısız kaydın sahibini silmez: eski kayıt kapanırken yapılan tek bir istek bile hizmeti "dolu" bırakır
     * ve sonraki her istek reddedilir. Bu yüzden her ret ya da sessizlikten sonra önce kayıt bırakılır, sonra yeniden istenir.
     */
    @SuppressLint("MissingPermission")
    private fun releaseStale() {
        registering = false
        val freed = try { hid?.unregisterApp() } catch (_: SecurityException) { false } == true
        log("Takılı kayıt ${if (freed) "bırakıldı" else "bizde değil ya da kapanıyor"}")
        if (++registerTries < 7) {
            if (host == null) setState(HidState.STARTING, null)
            retryRegister(1_500L + 1_000L * registerTries)
        } else setState(HidState.ERROR, "Klavye hizmeti açılamadı. Telefonun Bluetooth'unu kapatıp aç, sonra \"Yeniden dene\"ye dokun. Başka bir Bluetooth klavye uygulaması açıksa kapat.")
    }

    private val registerRunnable = Runnable {
        retryPending = false
        if (!registered && !stopping && hid != null) { if (registering) releaseStale() else register() }
    }
    private fun retryRegister(ms: Long) { cancelRetry(); retryPending = true; main.postDelayed(registerRunnable, ms) }
    private fun cancelRetry() { retryPending = false; main.removeCallbacks(registerRunnable) }

    @SuppressLint("MissingPermission")
    fun stop() = onMain {
        stopping = true; gen++; inFlight = false; target = null
        releaseAll()
        val h = hid
        try {
            host?.let { h?.disconnect(it) }
            h?.unregisterApp()
        } catch (_: SecurityException) {}
        registered = false; registering = false; host = null; binding = false
        cancelRetry()
        h?.let { adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, it) }
        hid = null
        setState(HidState.OFF, null)
    }

    @SuppressLint("MissingPermission")
    fun bondedHosts(): List<BondedHost> = try {
        if (!hasPermission()) emptyList()
        else adapter?.bondedDevices.orEmpty()
            .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
            .map { BondedHost(it.name ?: it.address, it.address, deviceKind(it.bluetoothClass, it.name)) }
            .sortedWith(compareBy({ it.kind.ordinal }, { it.name.lowercase() }))
    } catch (_: SecurityException) { emptyList() }

    /** Kullanıcının seçtiği cihaza bağlan. */
    fun connect(address: String) = onMain {
        if (host?.address == address && !expectDrop) {
            if (background) {
                // Arkada açık duran bağlantıya dönüş: yeniden bağlanmak gerekmez.
                background = false; muted = false
                aim(address)
                onSelect(address)
                onHostConnected(address)
            }
            return@onMain
        }
        onSelect(address)
        aim(address)
        begin()  // cihaz tam ayrılıyorsa kapanınca yeniden bağlanılır
    }

    private fun aim(address: String) {
        avoid = null; background = false
        target = address; attempt = 0; quickDrops = 0; silent = false; silentWait = 30_000; paused = false
        failure.value = null
    }

    /**
     * Cihaz yeni eşleşti: önce onun bağlanmasını bekle, gelmezse telefondan bağlan.
     * Windows klavye sürücüsünü kurarken birkaç saniye geçer.
     */
    fun awaitHost(address: String) = onMain {
        if (host?.address == address) return@onMain
        onSelect(address)
        aim(address)
        acceptNewUntil = maxOf(acceptNewUntil, System.currentTimeMillis() + 60_000)
        remote(address)?.let { setState(HidState.CONNECTING, "Eşleşti, bağlantı bekleniyor…", deviceName(it), address) }
        later(if (kindOf(address) == DeviceKind.COMPUTER) 10_000 else 7_000) { begin() }
    }

    /** Wi-Fi TV seçildi: tuşları bırak ve sus. Kurulu bağlantı geri dönüş için açık kalır, süren deneme bırakılır. */
    fun standby(newSelection: String) = onMain {
        onSelect(newSelection)
        if (!expectDrop) releaseAll()
        muted = true; background = true
        gen++; silent = false; failure.value = null
        cancelInFlight(null)
        if (host == null || expectDrop) {
            target = null
            if (registered && host == null) setState(HidState.READY, null)
        }
    }

    /** Ne bağlı ne bağlanıyor. */
    val idle: Boolean get() = host == null && target == null

    /** Süren bağlanma isteği başka cihaz içinse iptal et; yoksa yenisinin önünü keser. */
    @SuppressLint("MissingPermission")
    private fun cancelInFlight(keep: String?) {
        val d = inFlightDevice ?: return
        if (d.address == keep) return
        if (inFlight) try { hid?.disconnect(d) } catch (_: SecurityException) {}
        inFlight = false; inFlightDevice = null
    }

    /** Yeni cihaz eklenecek: eldeki bağlantıyı bırak (Android tek HID bağlantısı taşır) ve 3 dakika yeni cihazı kabul et. */
    fun prepareForPairing() = onMain {
        acceptNewUntil = System.currentTimeMillis() + 180_000
        avoid = host?.address
        background = false; pairingOpen = true
        drop(); gen++; cancelInFlight(null); silent = false; target = null; failure.value = null
        if (registered && host == null) setState(HidState.READY, null)
    }

    /** Ekleme penceresi kapandı: bir şey bağlanmadıysa seçili cihaza dön. */
    fun endPairing() = onMain {
        avoid = null; pairingOpen = false
        acceptNewUntil = if (host != null) 0 else minOf(acceptNewUntil, System.currentTimeMillis() + 60_000)
        auto()
    }

    fun allowNewHost(seconds: Int = 180) = onMain { acceptNewUntil = System.currentTimeMillis() + seconds * 1000L }

    fun disconnect() = onMain {
        paused = true; gen++; inFlight = false
        val t = target; target = null
        if (host != null) drop() else {
            t?.let { a -> remote(a)?.let { d -> try { hid?.disconnect(d) } catch (_: SecurityException) {} } }
            setState(if (registered) HidState.READY else HidState.OFF, null)
        }
    }

    @SuppressLint("MissingPermission")
    private fun drop() {
        val d = host ?: return
        if (!muted) releaseAll()
        muted = true  // kapanana kadar basılan tuş eski cihaza gitmesin
        expectDrop = true
        try { hid?.disconnect(d) } catch (_: SecurityException) {}
        // Sistem kapanışı bildirmezse takılı kalma.
        main.postDelayed({ if (expectDrop && host === d) disconnected(d) }, 3_000)
    }

    private fun auto() {
        if (paused || !autoConnectEnabled()) return
        val a = selectedAddress() ?: return
        if (host == null && target == null) { aim(a); begin() }
    }

    /** Hedefe bir bağlantı denemesi. */
    private fun begin() {
        gen++
        if (background) { target = null; return }  // seçili cihaz başka yolda: kendiliğinden bağlanma
        val address = target ?: return
        if (hid == null || !registered) {
            setState(HidState.STARTING, null)
            startNow()  // kayıt bitince hedefe kendiliğinden dönülür
            return
        }
        val cur = host
        if (cur?.address == address) return
        onBeforeConnect()
        cancelInFlight(address)
        val device = remote(address) ?: return
        if (!bonded(device)) { fail(device, FailReason.NOT_BONDED); return }
        if (cur != null) {
            // Önce eski cihazın kapanması beklenir; kapanınca onDisconnected buraya döner.
            setState(HidState.CONNECTING, null, deviceName(device), address)
            drop()
            return
        }
        open(device)
    }

    @SuppressLint("MissingPermission")
    private fun open(device: BluetoothDevice) {
        val h = hid ?: return
        if (!silent) setState(HidState.CONNECTING, if (attempt > 0) "Yeniden deneniyor (${attempt + 1}/$MAX_TRIES)" else null, deviceName(device), device.address)
        val st = try { h.getConnectionState(device) } catch (_: SecurityException) { BluetoothProfile.STATE_DISCONNECTED }
        if (st == BluetoothProfile.STATE_CONNECTED) { connected(device); return }
        inFlight = true; inFlightDevice = device
        val ok = st == BluetoothProfile.STATE_CONNECTING || try { h.connect(device) } catch (_: SecurityException) { false }
        log("${deviceName(device)}: bağlanma isteği ${attempt + 1} ${if (ok) "gönderildi" else "BAŞLATILAMADI"}")
        if (!ok) { inFlight = false; retry(device, FailReason.NO_ANSWER); return }
        later(12_000) {
            log("${deviceName(device)}: yanıt yok")
            inFlight = false
            try { h.disconnect(device) } catch (_: SecurityException) {}
            retry(device, FailReason.NO_ANSWER)
        }
    }

    private fun retry(device: BluetoothDevice, reason: FailReason) {
        attempt++
        if (silent || attempt >= MAX_TRIES) fail(device, reason) else {
            setState(HidState.CONNECTING, "Yeniden deneniyor (${attempt + 1}/$MAX_TRIES)", deviceName(device), device.address)
            later(1_500L * attempt) { begin() }
        }
    }

    /** Denemeler bitti: nedeni cihaz türüne göre göster; yalnız yanıt vermeyen cihaz arada sessizce yeniden denenir. */
    private fun fail(device: BluetoothDevice, reason: FailReason) {
        val name = deviceName(device)
        val kind = kindOf(device.address)
        inFlight = false
        if (!silent) {
            log("$name: bağlanılamadı ($reason)")
            setState(HidState.READY, explain(name, kind, reason), name, device.address)
            failure.value = Failure(device.address, name, kind, reason)
        }
        if (reason == FailReason.NO_ANSWER && autoConnectEnabled() && !paused) {
            silent = true; attempt = 0
            later(silentWait) { begin() }
            silentWait = (silentWait * 2).coerceAtMost(300_000)
        } else target = null
    }

    private fun explain(name: String, kind: DeviceKind, reason: FailReason): String = when {
        reason == FailReason.NOT_BONDED -> "$name ile eşleşme yok. \"Yeniden eşleştir\"e dokunun."
        reason == FailReason.NO_ANSWER -> "$name yanıt vermiyor. Açık, yakında ve Bluetooth'u açık olmalı. Arada yeniden deniyorum."
        kind == DeviceKind.TV -> "$name Bluetooth bağlantısını kapatıyor. Android TV ise \"Wi‑Fi ile bağlan\"a dokunun; TV'de çıkan kodu bir kez yazmanız yeter."
        kind == DeviceKind.COMPUTER -> "$name telefonu klavye olarak kabul etmedi. Bilgisayarda Ayarlar > Bluetooth ve cihazlar'dan telefonu kaldırıp \"Yeniden eşleştir\"e dokunun."
        kind == DeviceKind.PHONE -> "$name bağlantıyı geri çevirdi. O cihazın Bluetooth listesinde bu telefona dokunun: bağlantıyı o başlatınca kabul eder."
        else -> "$name bağlantıyı kabul etmedi. O cihazın Bluetooth listesinden telefonu kaldırıp \"Yeniden eşleştir\"e dokunun."
    }

    private fun remote(address: String): BluetoothDevice? =
        try { adapter?.getRemoteDevice(address) } catch (_: IllegalArgumentException) { null }

    @SuppressLint("MissingPermission")
    private fun bonded(d: BluetoothDevice) = try { d.bondState == BluetoothDevice.BOND_BONDED } catch (_: SecurityException) { false }

    @SuppressLint("MissingPermission")
    private fun kindOf(address: String): DeviceKind = savedKind(address)?.takeIf { it != DeviceKind.OTHER }
        ?: remote(address)?.let { d -> try { deviceKind(d.bluetoothClass, d.name) } catch (_: SecurityException) { null } } ?: DeviceKind.OTHER

    private fun connected(device: BluetoothDevice) {
        gen++
        inFlight = false; silent = false; attempt = 0; expectDrop = false; paused = false; background = false; muted = false
        host = device; target = device.address
        connectedAt = System.currentTimeMillis()
        failure.value = null
        setState(HidState.CONNECTED, null, deviceName(device), device.address)
        onHostConnected(device.address)
    }

    private fun disconnected(device: BluetoothDevice) {
        if (host?.address == device.address) {
            val upMs = System.currentTimeMillis() - connectedAt
            host = null
            clearKeys()
            if (background) {
                expectDrop = false; target = null
                setState(if (registered) HidState.READY else HidState.OFF, null)
                return
            }
            onHostDisconnected()
            if (expectDrop || paused) {
                expectDrop = false
                if (target != null) later(400) { begin() }
                else { target = null; setState(if (registered) HidState.READY else HidState.OFF, null) }
                return
            }
            quickDrops = if (upMs < 6_000) quickDrops + 1 else 0
            log("${deviceName(device)}: ${upMs / 1000} sn sonra koptu")
            when {
                quickDrops >= 2 -> fail(device, FailReason.DROPPED)
                !autoConnectEnabled() -> { target = null; setState(HidState.READY, "Bağlantı koptu.") }
                else -> {
                    attempt = 0
                    setState(HidState.CONNECTING, "Bağlantı koptu, yeniden bağlanılıyor…", deviceName(device), device.address)
                    // Çabuk kopmada karşı cihaza kendisinin bağlanması için biraz daha süre tanı.
                    later(if (quickDrops > 0) 4_000 else 1_500) { begin() }
                }
            }
        } else if (inFlight && device.address == target) {
            inFlight = false
            retry(device, FailReason.REFUSED)
        }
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
        consumer(0, false); system(0, false)
        if (mouseButtons != 0) { mouseButtons = 0; sendRel(0, 0, 0, 0) }
        sendLocked()
    }

    private fun clearKeys() = synchronized(lock) { keyCounts.clear(); modCounts.fill(0); mouseButtons = 0 }

    // ---- Medya / kumanda tuşları (Consumer Control) ----

    /** Medya tuşunu basılı (down=true) ya da bırakılmış olarak gönderir. Bağlı cihaz basılıyken kendisi tekrarlar. */
    @SuppressLint("MissingPermission")
    fun consumer(usage: Int, down: Boolean): Boolean = synchronized(lock) {
        val h = hid ?: return false
        val d = host?.takeIf { !muted } ?: return false
        val u = if (down) usage else 0
        val r = byteArrayOf((u and 0xFF).toByte(), (u shr 8).toByte())
        try { h.sendReport(d, Descriptor.CONSUMER_ID, r) } catch (e: Exception) { Log.w(TAG, "consumer", e); false }
    }

    /** Sistem tuşu: 0 kapat, 1 uyku, 2 uyandır. */
    @SuppressLint("MissingPermission")
    fun system(bit: Int, down: Boolean): Boolean = synchronized(lock) {
        val h = hid ?: return false
        val d = host?.takeIf { !muted } ?: return false
        val r = byteArrayOf(if (down) (1 shl bit).toByte() else 0)
        try { h.sendReport(d, Descriptor.SYSTEM_ID, r) } catch (e: Exception) { Log.w(TAG, "system", e); false }
    }

    // ---- Fare ----

    /** Basılı fare tuşları (bit 0 sol, 1 sağ, 2 orta, 3 geri, 4 ileri). */
    private var mouseButtons = 0

    /** Göreli hareket (+ tekerlek / yatay kaydırma). Büyük değerler parçalara bölünür. */
    fun mouseMove(dx: Int, dy: Int, wheel: Int = 0, pan: Int = 0): Boolean = synchronized(lock) {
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

    fun mouseButton(mask: Int, down: Boolean): Boolean = synchronized(lock) {
        mouseButtons = if (down) mouseButtons or mask else mouseButtons and mask.inv()
        sendRel(0, 0, 0, 0)
    }

    @SuppressLint("MissingPermission")
    private fun sendRel(dx: Int, dy: Int, wheel: Int, pan: Int): Boolean {
        val h = hid ?: return false
        val d = host?.takeIf { !muted } ?: return false
        val r = byteArrayOf(mouseButtons.toByte(), dx.toByte(), dy.toByte(), wheel.toByte(), pan.toByte())
        return try { h.sendReport(d, Descriptor.MOUSE_ID, r) } catch (e: Exception) { Log.w(TAG, "rel", e); false }
    }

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
        val d = host?.takeIf { !muted } ?: return false
        return try { h.sendReport(d, Descriptor.REPORT_ID, currentReport()) } catch (e: Exception) {
            Log.w(TAG, "sendReport", e); false
        }
    }

    // ---- Geri çağrılar ----

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) = onMain {
            log("Klavye hizmeti ${if (registered) "kayıtlı" else "kayıtlı değil"}")
            val was = this@HidKeyboard.registered
            this@HidKeyboard.registered = registered
            if (registered) { registering = false; registerTries = 0; cancelRetry() }
            // Yeni istek beklerken gelen "kayıtlı değil", bırakılan eski kaydın kapanışıdır; 8 sn'lik denetim sürüyor.
            else if (registering) return@onMain
            if (!registered) {
                val had = host != null
                host = null; inFlight = false; gen++
                clearKeys()
                if (had) onHostDisconnected()
                if (!stopping) {
                    // Sistem kaydı düşürdü (başka uygulama ya da Bluetooth yeniden başladı): yeniden kaydol.
                    if (_status.value.state != HidState.ERROR) { setState(HidState.STARTING, null); retryRegister(2_000) }
                }
                return@onMain
            }
            // Bağlantı sırasında tekrar gelebilir; yalnız ilk kayıtta işlem yap.
            // pluggedDevice'a bilerek bağlanılmaz: sistem rastgele eşleşmiş bir cihaz verebiliyor.
            if (was) return@onMain
            setState(HidState.READY, null)
            if (target != null) later(300) { begin() } else auto()
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) = onMain {
            log("${deviceName(device)}: " + when (state) {
                BluetoothProfile.STATE_CONNECTED -> "bağlandı"
                BluetoothProfile.STATE_CONNECTING -> "bağlanıyor"
                BluetoothProfile.STATE_DISCONNECTING -> "ayrılıyor"
                else -> "bağlantı kesildi"
            })
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    // Kabul: hedef / seçili cihaz ya da cihaz ekleme süresi. Başka kayıtlı cihaz kendiliğinden bağlanamaz.
                    // Pencere kapandıktan sonra süre yalnız henüz profili olmayan, yeni eşleşen cihaza tanınır.
                    val newcomer = accepting && (pairingOpen || savedKind(device.address) == null)
                    val wanted = device.address == target || (!paused && device.address == selectedAddress()) || newcomer
                    val blocked = device.address == avoid
                    val cur = host
                    if (!wanted || blocked || (background && !newcomer) || (cur != null && cur.address != device.address)) {
                        log("${deviceName(device)} kendisi bağlanmak istedi, reddedildi (seçili cihaz başka)")
                        try { hid?.disconnect(device) } catch (_: SecurityException) {}
                    } else if (cur == null) connected(device)
                }
                BluetoothProfile.STATE_DISCONNECTED -> disconnected(device)
            }
        }

        /** Karşı cihaz telefonu kendi listesinden sildi. */
        override fun onVirtualCableUnplug(device: BluetoothDevice) = onMain {
            log("${deviceName(device)} telefonu listesinden kaldırdı")
            if (host?.address == device.address) { host = null; clearKeys(); onHostDisconnected() }
            if (target == device.address) { gen++; silent = false; fail(device, FailReason.NOT_BONDED) }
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

    /** Bağlantı günlüğü (en yeni sonda, en fazla 100 satır): tanı için ekranda gösterilir ve kopyalanabilir. */
    val events = MutableStateFlow<List<String>>(emptyList())

    fun log(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        events.update { (it + "$t $msg").takeLast(100) }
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

    private companion object {
        const val TAG = "HidKeyboard"
        const val MAX_TRIES = 4
        const val NO_HID = "Bu telefonda Bluetooth klavye hizmeti açılamadı. Bluetooth'u kapatıp açın; olmazsa telefon bu özelliği desteklemiyor."
    }
}

private object Descriptor {
    const val REPORT_ID = 1
    const val MOUSE_ID = 2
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
