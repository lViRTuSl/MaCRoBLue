package com.virtus.macroblue.tv

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.virtus.macroblue.hid.DeviceKind
import com.virtus.macroblue.hid.Failure
import com.virtus.macroblue.hid.FailReason
import com.virtus.macroblue.hid.HidState
import com.virtus.macroblue.hid.HidStatus
import com.virtus.macroblue.macro.SavedDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** Wi-Fi'daki Android TV profillerinin adres öneki ("tv:<ağdaki adı>"); Bluetooth adreslerinden böyle ayrılır. */
const val TV_PREFIX = "tv:"

data class TvFound(val name: String, val host: String) { val address get() = TV_PREFIX + name }

sealed interface TvPair {
    data object Idle : TvPair
    data class Working(val tv: TvFound) : TvPair
    /** TV ekranında kod görünüyor; [error] önceki denemenin hatası. */
    data class NeedCode(val tv: TvFound, val error: String? = null) : TvPair
    data class Failed(val message: String) : TvPair
}

/** Android TV / Google TV'yi Wi-Fi üzerinden, TV'de hazır gelen kumanda hizmetiyle yönetir. */
class AndroidTv(private val context: Context, private val scope: CoroutineScope, private val log: (String) -> Unit) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val sender = Executors.newSingleThreadExecutor { Thread(it, "tv-send").apply { isDaemon = true } }
    private val identity by lazy {
        val f = File(context.filesDir, "tv_identity")
        runCatching { TvIdentity.decode(f.readText()) }.getOrElse { TvIdentity.generate("MaCRoBLue").also { f.writeText(it.encode()) } }
    }

    val status = MutableStateFlow(HidStatus())
    val failure = MutableStateFlow<Failure?>(null)
    val pairing = MutableStateFlow<TvPair>(TvPair.Idle)
    val found = MutableStateFlow<List<TvFound>>(emptyList())
    var onConnected: (String) -> Unit = {}
    var onDisconnected: () -> Unit = {}
    /** TV'nin adresi değişmişse profile yazılması için. */
    var onHost: (address: String, host: String) -> Unit = { _, _ -> }

    // ---- Ağda bulma ----

    private var listener: NsdManager.DiscoveryListener? = null
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var resolveNo = 0
    /** Aramayı isteyenler (ekleme penceresi, adres bulma): biri bitince ötekinin araması kesilmesin. */
    private var searchers = 0

    fun search() {
        searchers++
        if (listener != null) return
        synchronized(queue) { queue.clear(); resolving = false; resolveNo++ }
        found.value = emptyList()
        val l = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(i: NsdServiceInfo) { synchronized(queue) { queue.add(i) }; resolveNext() }
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onDiscoveryStarted(t: String?) {}
            override fun onDiscoveryStopped(t: String?) {}
            override fun onStartDiscoveryFailed(t: String?, e: Int) { log("Ağda TV araması başlatılamadı ($e)"); listener = null }
            override fun onStopDiscoveryFailed(t: String?, e: Int) {}
        }
        listener = l
        runCatching { nsd.discoverServices("_androidtvremote2._tcp.", NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { listener = null }
    }

    fun stopSearch() {
        searchers = (searchers - 1).coerceAtLeast(0)
        if (searchers > 0) return
        listener?.let { l -> runCatching { nsd.stopServiceDiscovery(l) } }; listener = null
    }

    /** Eski Android'ler aynı anda tek çözümleme kabul eder; sırayla yapılır. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val i = synchronized(queue) { if (resolving) return; queue.removeFirstOrNull()?.also { resolving = true } } ?: return
        val no = synchronized(queue) { ++resolveNo }
        fun done() { synchronized(queue) { if (no != resolveNo) return; resolving = false }; resolveNext() }
        // Android bazen hiç yanıt vermez; tek takılan çözümleme bütün TV'leri listeden düşürmesin.
        scope.launch { delay(4_000); done() }
        runCatching {
            nsd.resolveService(i, object : NsdManager.ResolveListener {
                override fun onServiceResolved(r: NsdServiceInfo) {
                    val all = (if (Build.VERSION.SDK_INT >= 34) r.hostAddresses else emptyList()).ifEmpty { listOfNotNull(r.host) }
                    (all.firstOrNull { it is java.net.Inet4Address } ?: all.firstOrNull())?.hostAddress?.let { h ->
                        val tv = TvFound(r.serviceName, h)
                        found.update { l -> (l.filterNot { it.name == tv.name } + tv).sortedBy { it.name } }
                    }
                    done()
                }
                override fun onResolveFailed(s: NsdServiceInfo?, e: Int) = done()
            })
        }.onFailure { done() }
    }

    /** Kayıtlı TV'nin ağdaki güncel adresi (yönlendirici adresi değiştirmiş olabilir). */
    private suspend fun locate(name: String): String? {
        search()
        try { return withTimeoutOrNull(5000) { found.mapNotNull { l -> l.firstOrNull { it.name == name }?.host }.first() } }
        finally { stopSearch() }
    }

    // ---- Eşleşme ----

    private var pair: TvPairing? = null
    private var pairJob: Job? = null

    fun startPairing(tv: TvFound) {
        cancelPairing()
        pairing.value = TvPair.Working(tv)
        pairJob = scope.launch {
            try {
                withContext(Dispatchers.IO) { TvPairing(identity, tv.host, "MaCRoBLue (${Build.MODEL})").also { pair = it }.start() }
                log("${tv.name}: eşleşme kodu TV ekranında")
                pairing.value = TvPair.NeedCode(tv)
            } catch (e: IOException) {
                log("${tv.name}: eşleşme başlatılamadı (${e.javaClass.simpleName}: ${e.message})")
                cancelSocket()
                pairing.value = TvPair.Failed("${tv.name} yanıt vermedi. TV açık ve telefonla aynı Wi‑Fi ağında olmalı.")
            }
        }
    }

    /** TV ekranındaki 6 haneli kodu gönderir; doğruysa hemen bağlanır. */
    fun sendCode(code: String) {
        val st = pairing.value as? TvPair.NeedCode ?: return
        val p = pair ?: return
        pairing.value = TvPair.Working(st.tv)
        pairJob = scope.launch {
            try {
                withContext(Dispatchers.IO) { p.finish(code) }
                log("${st.tv.name}: eşleşti")
                pair = null
                pairing.value = TvPair.Idle
                connect(SavedDevice(st.tv.address, st.tv.name, DeviceKind.TV.name, host = st.tv.host))
            } catch (_: TvCodeException) {
                pairing.value = TvPair.NeedCode(st.tv, "Kod uyuşmadı. TV ekranındaki kodu yeniden yazın.")
            } catch (e: IOException) {
                log("${st.tv.name}: kod gönderilemedi (${e.message})")
                cancelSocket()
                pairing.value = TvPair.Failed("Kodun süresi doldu ya da bağlantı kesildi. TV'ye yeniden dokunun.")
            }
        }
    }

    private fun cancelSocket() { val p = pair; pair = null; if (p != null) sender.execute { p.close() } }
    fun cancelPairing() { pairJob?.cancel(); cancelSocket(); pairing.value = TvPair.Idle }

    // ---- Bağlantı ----

    private var job: Job? = null
    private var idleJob: Job? = null
    private var background = false

    /**
     * Başka cihaz seçildi: tuşları bırak. Kurulu oturum hızlı dönüş için açık kalır (pil için en çok 10 dakika),
     * süren bağlanma denemesi durur.
     */
    fun toBackground() {
        releaseAll()
        background = true
        idleJob?.cancel()
        if (!isConnected) disconnect() else idleJob = scope.launch { delay(600_000); if (background) disconnect() }
    }

    @Volatile private var session: TvSession? = null
    val isConnected get() = session != null && status.value.state == HidState.CONNECTED

    fun connect(d: SavedDevice) {
        background = false; idleJob?.cancel()
        if (isConnected && status.value.hostAddress == d.address && session?.alive == true) {
            onConnected(d.address)  // arkada açık duran bağlantıya dönüş
            return
        }
        disconnect()
        failure.value = null
        status.value = HidStatus(HidState.CONNECTING, d.name, d.address)
        job = scope.launch {
            var host = d.host
            var tries = 0
            var authFails = 0
            val waits = longArrayOf(500, 1_500, 4_000, 15_000, 30_000, 60_000)
            while (isActive) {
                if (host == null || tries > 0) locate(d.address.removePrefix(TV_PREFIX))?.let { h -> if (h != host) { host = h; onHost(d.address, h) } }
                var was = false
                val err: IOException? = host?.let { h ->
                    val s = TvSession(identity, h).also { session = it }
                    try {
                        withContext(Dispatchers.IO) {
                            s.run { scope.launch { if (session === s) { was = true; log("${d.name}: Wi‑Fi ile bağlandı"); status.value = HidStatus(HidState.CONNECTED, d.name, d.address); failure.value = null; onConnected(d.address) } } }
                        }
                        null
                    } catch (e: IOException) { e } finally { s.close() }
                }
                if (!isActive) return@launch
                session = null
                releaseAll()
                log("${d.name}: " + if (err != null) "${err.javaClass.simpleName}: ${err.message}" else "ağda bulunamadı ya da kapandı")
                if (background) { status.value = HidStatus(HidState.READY); return@launch }  // seçili değil: kendiliğinden bağlanma
                if (was) { onDisconnected(); tries = 0; authFails = 0 }
                if (err is TvAuthException && ++authFails >= 3) {
                    fail(d, FailReason.NOT_BONDED, "${d.name} bu telefonu tanımıyor. \"Yeniden eşleştir\"e dokunup TV'de çıkan kodu yazın.")
                    return@launch
                }
                if (tries == 3) fail(d, FailReason.NO_ANSWER, "${d.name} ağda bulunamadı. TV açık ve telefonla aynı Wi‑Fi'de olmalı. Arada yeniden deniyorum.")
                else if (tries < 3) status.value = HidStatus(HidState.CONNECTING, d.name, d.address, if (was) "Bağlantı koptu, yeniden bağlanılıyor…" else null)
                delay(waits[tries.coerceAtMost(waits.lastIndex)])
                tries++
            }
        }
    }

    private fun fail(d: SavedDevice, r: FailReason, msg: String) {
        status.value = HidStatus(HidState.READY, d.name, d.address, msg)
        failure.value = Failure(d.address, d.name, DeviceKind.TV, r)
    }

    fun disconnect() {
        val was = isConnected
        job?.cancel(); job = null
        releaseAll()
        val s = session; session = null
        if (s != null) sender.execute { s.close() }
        status.value = HidStatus(HidState.READY)
        if (was) onDisconnected()
    }

    // ---- Tuşlar ----

    private val held = HashMap<Int, Job>()

    private fun key(code: Int, dir: Int = 3): Boolean {
        val s = session ?: return false
        if (!isConnected) return false
        sender.execute { s.key(code, dir) }
        return true
    }

    /**
     * Yön, ses, kanal ve sarma tuşları basınca hemen gider, basılı tutunca tekrarlar.
     * Diğerleri kısa dokunuşta tek basış, yarım saniyeden uzunda uzun basış olarak gider.
     */
    fun down(code: Int): Boolean = synchronized(held) {
        if (!isConnected) return false
        held.remove(code)?.cancel()
        if (code !in LONG_PRESS) {
            key(code)
            held[code] = scope.launch { delay(450); while (isActive) { key(code); delay(110) } }
        } else held[code] = scope.launch { delay(500); key(code, 1); synchronized(held) { longs.add(code) } }
        true
    }

    private val longs = HashSet<Int>()

    fun up(code: Int): Boolean = synchronized(held) {
        val j = held.remove(code) ?: return true
        j.cancel()
        if (code in LONG_PRESS) { if (longs.remove(code)) key(code, 2) else key(code) } else true
    }

    fun releaseAll() = synchronized(held) {
        held.values.forEach { it.cancel() }; held.clear()
        longs.forEach { key(it, 2) }; longs.clear()
    }

    /** Metin: temel karakterler tuş olarak, Türkçe harfler ve büyük harfler TV'nin yazı alanına metin olarak gider. */
    fun type(c: Char) {
        val s = session ?: return
        val k = charKey(c)
        sender.execute { if (k != 0) s.key(k) else s.text(c.toString()) }
        Thread.sleep(25)  // yazıcı iş parçacığında: cihaz değişince kalan harfler hiç kuyruğa girmez
    }

    fun tap(code: Int) = key(code)

    // Touchpad hareketi: TV'de imleç yoktur, kaydırma yön tuşuna çevrilir.
    private var ax = 0; private var ay = 0
    fun move(dx: Int, dy: Int) {
        ax += dx; ay += dy
        if (kotlin.math.abs(ax) < STEP && kotlin.math.abs(ay) < STEP) return
        key(if (kotlin.math.abs(ax) > kotlin.math.abs(ay)) (if (ax > 0) 22 else 21) else if (ay > 0) 20 else 19)
        ax = 0; ay = 0
    }

    companion object {
        private const val STEP = 90
        /** Ana ekran, geri, Tamam, güç, menü, arama: uzun basışın ayrı anlamı var. */
        private val LONG_PRESS = setOf(3, 4, 23, 26, 82, 84)

        private fun charKey(c: Char): Int = when (c) {
            in 'a'..'z' -> 29 + (c - 'a')
            in '0'..'9' -> 7 + (c - '0')
            ' ' -> 62; ',' -> 55; '.' -> 56; '-' -> 69; '=' -> 70; '/' -> 76; '@' -> 77; '\'' -> 75; ';' -> 74; '\n' -> 66
            else -> 0
        }

        /** Klavye (HID) kodunu Android tuş koduna çevirir; karşılığı yoksa 0. */
        fun fromKeyboard(u: Int): Int = when (u) {
            in 0x04..0x1D -> 29 + (u - 0x04)
            in 0x1E..0x26 -> 8 + (u - 0x1E)
            0x27 -> 7
            in 0x3A..0x45 -> 131 + (u - 0x3A)
            0x28 -> 23; 0x29 -> 4; 0x2A -> 67; 0x2B -> 61; 0x2C -> 62
            0x49 -> 124; 0x4A -> 122; 0x4B -> 92; 0x4C -> 112; 0x4D -> 123; 0x4E -> 93
            0x4F -> 22; 0x50 -> 21; 0x51 -> 20; 0x52 -> 19
            else -> 0
        }

        /** Medya / kumanda (Consumer) kodunu Android tuş koduna çevirir. */
        fun fromConsumer(u: Int): Int = when (u) {
            0x30 -> 26; 0x40 -> 82; 0x6F -> 221; 0x70 -> 220; 0x9C -> 166; 0x9D -> 167
            0xB3 -> 90; 0xB4 -> 89; 0xB5 -> 87; 0xB6 -> 88; 0xB7 -> 86; 0xCD -> 85
            0xE2 -> 164; 0xE9 -> 24; 0xEA -> 25; 0x221 -> 84; 0x223 -> 3; 0x224 -> 4; 0x225 -> 125
            else -> 0
        }
    }
}
