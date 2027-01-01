package com.virtus.macroblue.hid

import com.virtus.macroblue.macro.SavedDevice
import com.virtus.macroblue.tv.AndroidTv
import com.virtus.macroblue.tv.TV_PREFIX
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Bağlantının neden kurulamadığı; ekrandaki çözüm düğmesi buna göre seçilir. */
enum class FailReason { NO_ANSWER, REFUSED, DROPPED, NOT_BONDED }
data class Failure(val address: String, val name: String, val kind: DeviceKind, val reason: FailReason)

/**
 * Ekranların ve makroların gördüğü tek bağlantı. Seçili cihaza göre tuşları Bluetooth'a (bilgisayar, tablet, diğer)
 * ya da Wi-Fi'daki Android TV'ye gönderir.
 */
class DeviceLink(scope: CoroutineScope, val bt: HidKeyboard, val tv: AndroidTv) {
    private val tvMode = MutableStateFlow(false)
    val isTv: Boolean get() = tvMode.value
    val tvSelected: StateFlow<Boolean> get() = tvMode

    val status: StateFlow<HidStatus> = combine(tvMode, bt.status, tv.status) { t, b, w -> if (t) w else b }
        .stateIn(scope, SharingStarted.Eagerly, HidStatus())
    val failure: StateFlow<Failure?> = combine(tvMode, bt.failure, tv.failure) { t, b, w -> if (t) w else b }
        .stateIn(scope, SharingStarted.Eagerly, null)
    val events get() = bt.events
    val isConnected: Boolean get() = if (isTv) tv.isConnected else bt.isConnected

    /** Seçili profil ve kayıtlı cihazlar (App bağlar). */
    var selected: () -> String? = { null }
    var saved: (String) -> SavedDevice? = { null }
    var autoConnect: () -> Boolean = { true }
    private var tvPaused = false

    /** Bluetooth ekleme penceresi açık: uygulama öne gelince TV'ye dönülmesin. */
    private var adding = false

    fun start() {
        if (adding) { bt.start(); return }
        val sel = selected()
        if (sel?.startsWith(TV_PREFIX) == true) {
            tvMode.value = true
            if (!tvPaused && autoConnect() && tv.status.value.state == HidState.OFF) saved(sel)?.let { tv.connect(it) }
        }
        // Uygulama öne geldi: ulaşılamayan TV'yi beklemeden dene.
        if (isTv && tv.failure.value?.reason == FailReason.NO_ANSWER && !tv.isConnected) sel?.let(saved)?.let { tv.connect(it) }
        bt.start()
    }

    fun stop() { tv.disconnect(); tv.status.value = HidStatus(); bt.stop() }

    /** Seçili cihaz değişiyor: makro ve yarım kalan yazı yeni cihaza taşmasın (App bağlar). */
    var onSwitch: () -> Unit = {}

    /**
     * Seçilen cihaza geçer. Tuşlar o andan sonra yalnız bu cihaza gider. Wi-Fi TV ile bir Bluetooth cihazı aynı anda açık
     * kalabilir, geçiş anında olur; iki Bluetooth cihazı arasında Android tek bağlantı taşıdığı için yeniden bağlanılır.
     */
    fun connect(address: String) {
        if (address != status.value.hostAddress) onSwitch()
        if (address.startsWith(TV_PREFIX)) {
            val d = saved(address) ?: return
            bt.standby(address)
            tvMode.value = true; tvPaused = false
            tv.connect(d)
        } else {
            tv.toBackground()
            tvMode.value = false
            bt.connect(address)
        }
    }

    /** TV eşleşince kumanda doğrudan TV'den bağlanır; Bluetooth tarafı bırakılır. */
    fun tvConnected(address: String) {
        if (!isTv) onSwitch()
        bt.standby(address); tvMode.value = true; tvPaused = false
    }
    /** Bluetooth cihazı seçildi ya da kendisi bağlandı. */
    fun bluetoothSelected() { if (isTv) { onSwitch(); tv.toBackground(); tvMode.value = false } }
    /** Bluetooth ile cihaz ekleniyor: eldeki bağlantı bırakılır, telefon yeni cihazı bekler. */
    fun prepareBluetoothPairing() { adding = true; onSwitch(); tv.toBackground(); tvMode.value = false; bt.prepareForPairing() }
    /** Ekleme penceresi kapandı: yeni cihaz gelmediyse seçili cihaza (TV ise TV'ye) dön. */
    fun endBluetoothPairing() {
        adding = false
        bt.endPairing()
        val sel = selected()
        if (sel?.startsWith(TV_PREFIX) == true && bt.idle) connect(sel)
    }

    fun disconnect() { if (isTv) { tvPaused = true; tv.disconnect() } else bt.disconnect() }
    fun clearFailure() { bt.failure.value = null; tv.failure.value = null }

    fun hasPermission() = bt.hasPermission()
    fun log(m: String) = bt.log(m)
    fun diagnostics() = bt.diagnostics() + " · yol " + (if (isTv) "Wi‑Fi TV (${tv.status.value.state})" else "Bluetooth")

    // ---- Tuşlar ----

    fun press(usage: Int, modifiers: Int): Boolean =
        if (isTv) AndroidTv.fromKeyboard(usage).let { it != 0 && tv.down(it) } else bt.press(usage, modifiers)
    fun release(usage: Int, modifiers: Int): Boolean =
        if (isTv) AndroidTv.fromKeyboard(usage).let { it != 0 && tv.up(it) } else bt.release(usage, modifiers)
    fun releaseAll() { if (isTv) tv.releaseAll() else bt.releaseAll() }
    fun consumer(usage: Int, down: Boolean): Boolean =
        if (isTv) AndroidTv.fromConsumer(usage).let { it != 0 && if (down) tv.down(it) else tv.up(it) } else bt.consumer(usage, down)
    /** 0 kapat, 1 uyku, 2 uyandır. */
    fun system(bit: Int, down: Boolean): Boolean =
        if (isTv) !down || tv.tap(intArrayOf(26, 223, 224)[bit]) else bt.system(bit, down)

    fun mouseMove(dx: Int, dy: Int, wheel: Int = 0, pan: Int = 0): Boolean {
        if (!isTv) return bt.mouseMove(dx, dy, wheel, pan)
        if (wheel != 0) tv.tap(if (wheel > 0) 19 else 20)
        if (pan != 0) tv.tap(if (pan > 0) 22 else 21)
        if (dx != 0 || dy != 0) tv.move(dx, dy)
        return true
    }
    /** TV'de sol tık = Tamam, sağ tık = Geri, orta tık = Ana ekran. */
    fun mouseButton(mask: Int, down: Boolean): Boolean {
        if (!isTv) return bt.mouseButton(mask, down)
        val k = when (mask) { 1 -> 23; 2 -> 4; else -> 3 }
        return if (down) tv.down(k) else tv.up(k)
    }
}
