package com.virtus.macroblue.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.virtus.macroblue.MainActivity
import com.virtus.macroblue.R
import com.virtus.macroblue.hid.DeviceKind
import com.virtus.macroblue.hid.HidState
import com.virtus.macroblue.hid.HidStatus
import com.virtus.macroblue.macro.SavedDevice
import com.virtus.macroblue.ui.Media

/** Bildirimin göstereceği her şey; değişmedikçe bildirim yeniden çizilmez. */
data class QuickState(
    val status: HidStatus,
    val devices: List<SavedDevice>,
    val selected: String?,
    val macros: Int,
    val countdown: Int,
    val hasMacros: Boolean,
)

/**
 * Bildirimdeki hızlı kumanda. Daraltılmışken de altı medya tuşu görünür; açılınca TV tuşları ve cihaz seçimi eklenir.
 * Bilerek medya oturumu (MediaSession) kullanmaz: telefonun kendi müziğini ve ses tuşlarını sahiplenmesin.
 * Tuşlar yalnız bağlantı varken görünür; yoksa durum ve "Bağlan" gösterilir.
 */
object QuickRemote {
    private const val KEY = "com.virtus.macroblue.KEY:"
    private const val DEVICE = "com.virtus.macroblue.DEVICE:"

    /** Bildirimden gelen komut: basılan medya tuşu ya da seçilen cihaz; ikisi de değilse null. */
    fun keyOf(action: String?): Int? = action?.takeIf { it.startsWith(KEY) }?.removePrefix(KEY)?.toIntOrNull()
    fun deviceOf(action: String?): String? = action?.takeIf { it.startsWith(DEVICE) }?.removePrefix(DEVICE)

    private val MEDIA = listOf(R.id.vol_down to Media.VOL_DOWN, R.id.vol_up to Media.VOL_UP, R.id.mute to Media.MUTE,
        R.id.prev to Media.PREV, R.id.play to Media.PLAY_PAUSE, R.id.next to Media.NEXT)
    private val TV = listOf(R.id.back to Media.BACK, R.id.home to Media.HOME, R.id.ch_down to Media.CH_DOWN, R.id.ch_up to Media.CH_UP)
    private val CHIPS = listOf(R.id.dev1, R.id.dev2, R.id.dev3)

    private fun service(c: Context, action: String) = PendingIntent.getService(
        c, 0, Intent(c, MacroService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun build(c: Context, channel: String, s: QuickState?): Notification {
        val st = s?.status ?: HidStatus(HidState.STARTING)
        val connected = st.state == HidState.CONNECTED
        val current = s?.devices?.firstOrNull { it.address == (if (connected) st.hostAddress else s.selected) }
        val name = current?.name ?: st.hostName
        val info = when (st.state) {
            HidState.CONNECTED -> "Bağlı"
            HidState.CONNECTING -> "Bağlanıyor…"
            HidState.STARTING -> "Hazırlanıyor…"
            HidState.READY -> if (name != null) "Bağlı değil" else "Cihaz seçmek için dokun"
            HidState.BT_DISABLED -> "Bluetooth kapalı"
            HidState.NO_PERMISSION -> "Bluetooth izni gerekli"
            else -> "Hazır değil"
        }
        val macro = when { s == null -> null; s.countdown > 0 -> "makrolar ${s.countdown} sn içinde"; s.macros > 0 -> "${s.macros} makro çalışıyor"; else -> null }

        fun views(big: Boolean) = RemoteViews(c.packageName, if (big) R.layout.notif_big else R.layout.notif_small).apply {
            fun show(id: Int, on: Boolean) = setViewVisibility(id, if (on) View.VISIBLE else View.GONE)
            show(R.id.row_media, connected); show(R.id.row_info, !connected)
            if (connected) MEDIA.forEach { (id, u) -> setOnClickPendingIntent(id, service(c, KEY + u)) }
            else {
                setTextViewText(R.id.info, if (name != null) "$name · $info" else info)
                val can = st.state == HidState.READY && current != null
                show(R.id.connect, can)
                if (can) setOnClickPendingIntent(R.id.connect, service(c, DEVICE + current!!.address))
            }
            if (!big) {
                show(R.id.device, connected)
                setTextViewText(R.id.device, listOfNotNull(name, macro).joinToString(" · "))
                return@apply
            }
            val tv = connected && current?.kind == DeviceKind.TV.name
            show(R.id.row_tv, tv)
            if (tv) TV.forEach { (id, u) -> setOnClickPendingIntent(id, service(c, KEY + u)) }
            // Cihaz seçimi: uygulamadaki sırayla en çok üç kart; seçili olan dördüncü ya da sonrasıysa son yerde görünür.
            val all = s?.devices.orEmpty()
            val list = all.take(3).let { l -> if (current == null || current in l || l.isEmpty()) l else l.dropLast(1) + current }
            show(R.id.row_dev, list.size > 1)
            CHIPS.forEachIndexed { i, id ->
                val d = list.getOrNull(i)
                show(id, d != null)
                if (d != null) {
                    val on = d.address == current?.address
                    setTextViewText(id, d.name)
                    setInt(id, "setBackgroundResource", if (on) R.drawable.nc_btn_accent else R.drawable.nc_btn)
                    setOnClickPendingIntent(id, service(c, DEVICE + d.address))
                }
            }
        }

        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(name ?: "MaCRoBLue")
            .setContentText(listOfNotNull(info, macro).joinToString(" · "))
            .setSubText(listOfNotNull(name.takeIf { connected }, macro).joinToString(" · ").ifEmpty { null })
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(views(false))
            .setCustomBigContentView(views(true))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)  // kilit ekranında da kullanılabilsin
            // Renkli ön plan bildirimi: Android bunu bildirimlerin en üstünde tutar, sessiz bölüme düşmez.
            .setColor(c.getColor(R.color.nc_bg)).setColorized(true)
            .setShowWhen(false)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (macro != null) b.addAction(0, "Makroları durdur", service(c, MacroService.ACTION_STOP_ALL))
        else if (connected && s?.hasMacros == true) b.addAction(0, "Makroları başlat", service(c, MacroService.ACTION_TOGGLE))
        b.addAction(0, "Kapat", service(c, MacroService.ACTION_QUIT))
        return b.build()
    }
}
