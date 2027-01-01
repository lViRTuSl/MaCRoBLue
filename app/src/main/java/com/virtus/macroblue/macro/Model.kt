package com.virtus.macroblue.macro

import kotlinx.serialization.Serializable
import java.util.UUID

/** Tek bir tuş vuruşu. usage 0 ise yalnızca değiştirici tuş(lar) basılır. */
@Serializable
data class MacroStep(
    val usage: Int,
    val modifiers: Int = 0,
    /** Bu adımdan sonraki bekleme; null ise satırın varsayılanı kullanılır. */
    val delayAfterMs: Int? = null,
)

@Serializable
data class MacroRow(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Yeni makro",
    val steps: List<MacroStep> = emptyList(),
    /** Tuşlar arası temel bekleme. */
    val delayMs: Int = 120,
    /** Her beklemeye eklenen ± rastgele sapma. */
    val jitterMs: Int = 25,
    /** Tuşun basılı kalma süresi aralığı. */
    val holdMinMs: Int = 30,
    val holdMaxMs: Int = 70,
    /** 0 = sınırsız döngü. */
    val repeatCount: Int = 0,
    /** Her tur bittikten sonraki bekleme ve sapması. */
    val loopDelayMs: Int = 300,
    val loopJitterMs: Int = 60,
    /** "Tümünü başlat" ile birlikte çalışsın mı. */
    val enabled: Boolean = true,
)

/** Daha önce bağlanılan cihazın profili: adı, türü ve en son kullanılan ekran. */
@Serializable
data class SavedDevice(
    val address: String,
    val name: String,
    /** DeviceKind adı: COMPUTER, TV, PHONE, OTHER. */
    val kind: String = "OTHER",
    val lastUsed: Long = 0,
    /** Bu cihazda en son açık olan sekme (0 kumanda, 1 touchpad, 2 klavye, 3 makro). */
    val tab: Int = -1,
    /** Yalnız Wi-Fi'daki Android TV: ağdaki son adresi (değişirse kendiliğinden bulunur). */
    val host: String? = null,
)

@Serializable
data class AppSettings(
    val hostLayout: String = "TR_Q",
    val autoReconnect: Boolean = true,
    val lastHost: String? = null,
    val startDelaySec: Int = 3,
    val autoUpdateCheck: Boolean = true,
    /** Touchpad imleç hızı ve kaydırma hızı (çarpan). */
    val touchSpeed: Float = 1.6f,
    val scrollSpeed: Float = 1.0f,
    /** Doğal kaydırma: parmak yukarı = içerik yukarı. */
    val naturalScroll: Boolean = false,
    /** Uygulama açıkken telefonun ses tuşları bağlı cihazın sesini değiştirir. */
    val volumeKeys: Boolean = true,
    /** Bağlıyken ekran kapanmasın. */
    val keepScreenOn: Boolean = true,
    /** Kumanda yön alanı: false tuşlar, true kaydırma alanı (kaydır = yön, dokun = Tamam). */
    val swipeRemote: Boolean = false,
    /** Eşleştirirken telefon bilgisayarda "MaCRoBLue Klavye-Mouse" adıyla görünsün (pencere kapanınca eski ad geri gelir). */
    val pairAsMacroblue: Boolean = true,
    /** Geçici ad kullanılırken telefonun asıl Bluetooth adı (geri almak için). */
    val savedBtName: String? = null,
    /** Açılan sekme: 0 kumanda, 1 touchpad, 2 klavye, 3 makro. */
    val tab: Int = 1,
    /** Kayıtlı cihaz profilleri (en son kullanılan önce). */
    val devices: List<SavedDevice> = emptyList(),
)

@Serializable
data class SavedState(
    val rows: List<MacroRow> = listOf(
        MacroRow(
            name = "Örnek: 1-2-3",
            steps = listOf(MacroStep(0x1E), MacroStep(0x1F), MacroStep(0x20)),
            enabled = false,
        ),
    ),
    val settings: AppSettings = AppSettings(),
)
