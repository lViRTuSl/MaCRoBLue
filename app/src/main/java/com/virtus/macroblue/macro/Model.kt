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

@Serializable
data class AppSettings(
    val hostLayout: String = "TR_Q",
    val autoReconnect: Boolean = true,
    val lastHost: String? = null,
    val startDelaySec: Int = 3,
    val autoUpdateCheck: Boolean = true,
    /** Komut sunucusu (TCP, yerel ağ). */
    val tcpServer: Boolean = false,
    val tcpPort: Int = 5577,
    /** Komut sunucusu (Bluetooth seri / RFCOMM). */
    val btServer: Boolean = false,
    /** Komutlar için erişim anahtarı; boşsa ilk açılışta üretilir. */
    val token: String = "",
    /** Bilgisayar ekran çözünürlüğü (MOVE piksel koordinatları için). */
    val screenW: Int = 1920,
    val screenH: Int = 1080,
    /** TYPE komutunda karakterler arası bekleme (ms). */
    val typeDelayMs: Int = 15,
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
