package com.virtus.macroblue.hid

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class DeviceKind(val title: String) { COMPUTER("Bilgisayar"), TV("TV / medya"), PHONE("Telefon / tablet"), OTHER("Diğer") }

/** Bluetooth sınıfından cihaz türünü tahmin eder (kulaklık ve hoparlörler "Diğer" sayılır). */
fun deviceKind(c: BluetoothClass?, name: String? = null): DeviceKind {
    // Bazı televizyonlar kendini başka sınıfta tanıtır; adında TV geçen cihaz televizyondur.
    if (name != null && Regex("\\bTV\\b", RegexOption.IGNORE_CASE).containsMatchIn(name)) return DeviceKind.TV
    if (c == null) return DeviceKind.OTHER
    return when (c.majorDeviceClass) {
        BluetoothClass.Device.Major.COMPUTER -> DeviceKind.COMPUTER
        BluetoothClass.Device.Major.PHONE -> DeviceKind.PHONE
        BluetoothClass.Device.Major.AUDIO_VIDEO -> when (c.deviceClass) {
            BluetoothClass.Device.AUDIO_VIDEO_VIDEO_DISPLAY_AND_LOUDSPEAKER,
            BluetoothClass.Device.AUDIO_VIDEO_VIDEO_MONITOR,
            BluetoothClass.Device.AUDIO_VIDEO_SET_TOP_BOX,
            BluetoothClass.Device.AUDIO_VIDEO_VCR,
            BluetoothClass.Device.AUDIO_VIDEO_VIDEO_CONFERENCING,
            BluetoothClass.Device.AUDIO_VIDEO_VIDEO_GAMING_TOY -> DeviceKind.TV
            else -> DeviceKind.OTHER
        }
        else -> DeviceKind.OTHER
    }
}

data class NearbyDevice(val name: String, val address: String, val kind: DeviceKind, val bonded: Boolean)

/**
 * Yakındaki bulunabilir cihazları tarar; seçilen cihazla eşleşir, sonra karşı cihazın bağlanmasını bekler.
 */
class Discovery(private val context: Context, private val keyboard: HidKeyboard) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val _devices = MutableStateFlow<List<NearbyDevice>>(emptyList())
    val devices: StateFlow<List<NearbyDevice>> = _devices.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()
    /** Eşleşmesi süren cihaz. */
    private val _pairing = MutableStateFlow<String?>(null)
    val pairing: StateFlow<String?> = _pairing.asStateFlow()
    /** Eşleşme başarısız olduysa kullanıcıya gösterilecek açıklama. */
    val error = MutableStateFlow<String?>(null)

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val d = device(intent) ?: return
                    val name = try { d.name } catch (_: SecurityException) { null } ?: return  // adsız cihazları gösterme
                    val bonded = try { d.bondState == BluetoothDevice.BOND_BONDED } catch (_: SecurityException) { false }
                    val cls: BluetoothClass? = intentClass(intent) ?: runCatching { d.bluetoothClass }.getOrNull()
                    val nd = NearbyDevice(name, d.address, deviceKind(cls, name), bonded)
                    _devices.update { list -> (list.filterNot { it.address == nd.address } + nd).sortedWith(compareBy({ it.kind.ordinal }, { it.name.lowercase() })) }
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> _scanning.value = true
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> _scanning.value = false
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val d = device(intent) ?: return
                    val st = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
                    keyboard.log("${runCatching { d.name }.getOrNull() ?: d.address}: eşleşme " + when (st) {
                        BluetoothDevice.BOND_BONDED -> "tamam"; BluetoothDevice.BOND_BONDING -> "sürüyor"; else -> "yok / kaldırıldı" })
                    if (d.address != _pairing.value) {
                        // Eşleşmeyi karşı cihaz başlattı (Windows "Cihaz ekle", tabletin Bluetooth listesi).
                        // Yalnız ekleme penceresi açıkken bizi ilgilendirir; yoksa eşleşen şey bir kulaklık olabilir.
                        if (st == BluetoothDevice.BOND_BONDED && keyboard.accepting) keyboard.awaitHost(d.address)
                        return
                    }
                    when (st) {
                        BluetoothDevice.BOND_BONDED -> { _pairing.value = null; keyboard.awaitHost(d.address) }
                        BluetoothDevice.BOND_NONE -> {
                            _pairing.value = null
                            error.value = "Eşleşme tamamlanmadı. İki cihazda da çıkan eşleşme isteğini onaylayın; " +
                                "bilgisayarda telefon zaten listedeyse önce oradan kaldırın, sonra tekrar deneyin."
                        }
                    }
                }
            }
        }
    }

    init {
        val f = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(context.applicationContext, receiver, f, ContextCompat.RECEIVER_EXPORTED)
    }

    /** Telefonun Bluetooth adını geçici olarak değiştirir; eski ad döndürülür (geri almak için saklanmalı). */
    @SuppressLint("MissingPermission")
    fun setAdapterName(name: String): String? = try {
        val old = adapter?.name
        if (old != name) adapter?.setName(name)
        old
    } catch (_: SecurityException) { null }

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val a = adapter ?: return false
        _devices.value = emptyList()
        return try {
            if (a.isDiscovering) a.cancelDiscovery()
            a.startDiscovery()
        } catch (_: SecurityException) { false }
    }

    @SuppressLint("MissingPermission")
    fun stop() { try { adapter?.cancelDiscovery() } catch (_: SecurityException) {} }

    /** Eşleşmişse hemen bağlanır, değilse eşleşmeyi başlatır; eşleşince kendiliğinden bağlanır. */
    @SuppressLint("MissingPermission")
    fun pairAndConnect(address: String): Boolean {
        val a = adapter ?: return false
        stop()
        val d = try { a.getRemoteDevice(address) } catch (_: IllegalArgumentException) { return false }
        return try {
            if (d.bondState == BluetoothDevice.BOND_BONDED) { keyboard.connect(address); true }
            else { error.value = null; _pairing.value = address; keyboard.allowNewHost(); d.createBond().also { if (!it) _pairing.value = null } }
        } catch (_: SecurityException) { false }
    }

    /** Telefondaki eşleşmeyi siler (temiz eşleşme için). Sistem izin vermezse false. */
    @SuppressLint("MissingPermission")
    fun unpair(address: String): Boolean {
        val d = try { adapter?.getRemoteDevice(address) } catch (_: IllegalArgumentException) { null } ?: return false
        return try {
            if (d.bondState == BluetoothDevice.BOND_NONE) true
            else d.javaClass.getMethod("removeBond").invoke(d) as? Boolean ?: false
        } catch (_: Exception) { false }.also { keyboard.log("Telefondaki eşleşme ${if (it) "silindi" else "SİLİNEMEDİ"}") }
    }

    @Suppress("DEPRECATION")
    private fun device(i: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)

    @Suppress("DEPRECATION")
    private fun intentClass(i: Intent): BluetoothClass? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_CLASS, BluetoothClass::class.java)
        else i.getParcelableExtra(BluetoothDevice.EXTRA_CLASS)
}
