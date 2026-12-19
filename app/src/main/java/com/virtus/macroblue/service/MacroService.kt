package com.virtus.macroblue.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.virtus.macroblue.MainActivity
import com.virtus.macroblue.R
import com.virtus.macroblue.hid.HidState
import com.virtus.macroblue.hub
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Uygulama arka plandayken Bluetooth klavye bağlantısını ve makroları canlı tutar. */
class MacroService : Service() {

    private var observer: Job? = null

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> hub.keyboard.start()
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    hub.engine.stopAll()
                    hub.keyboard.stop()
                    hub.keyboard.start() // "Bluetooth kapalı" durumunu göstermek için
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        try {
            ServiceCompat.startForeground(this, NOTIF_ID, build("Başlatılıyor…", null), type)
        } catch (e: Exception) {
            stopSelf(); return
        }
        hub.serviceRunning.value = true
        ContextCompat.registerReceiver(
            this, btReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED,
        )
        hub.keyboard.start()
        servers = hub.scope.launch {
            hub.store.state.map { Triple(it.settings.tcpServer, it.settings.tcpPort, it.settings.btServer) }
                .distinctUntilChanged()
                .collect { (tcp, _, bt) ->
                    hub.applyServers(this@MacroService, true)
                    setWifiLock(tcp)
                    setWakeLock(tcp || bt)
                }
        }
        updates = hub.scope.launch {
            while (true) {
                if (hub.store.state.value.settings.autoUpdateCheck) {
                    hub.updater.auto()?.let { notifyUpdate(it) }
                }
                kotlinx.coroutines.delay(6 * 60 * 60 * 1000L)
            }
        }
        observer = hub.scope.launch {
            combine(hub.keyboard.status, hub.engine.runs, hub.engine.countdown) { st, runs, cd -> Triple(st, runs.size, cd) }
                .distinctUntilChanged()
                .collect { (st, running, cd) ->
                    val title = when (st.state) {
                        HidState.CONNECTED -> "Bağlı: ${st.hostName ?: "bilgisayar"}"
                        HidState.CONNECTING -> "Bağlanıyor…"
                        HidState.READY -> "Bağlantı bekleniyor"
                        HidState.BT_DISABLED -> "Bluetooth kapalı"
                        else -> st.message ?: "Hazır değil"
                    }
                    val text = when {
                        cd > 0 -> "Makrolar $cd sn içinde başlıyor"
                        running > 0 -> "$running makro çalışıyor"
                        else -> "Makrolar durduruldu"
                    }
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIF_ID, build(title, text, running > 0 || cd > 0))
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> hub.toggleAll()
            ACTION_STOP_ALL -> hub.engine.stopAll()
            ACTION_QUIT -> { quit(); return START_NOT_STICKY }
        }
        return START_STICKY
    }

    private var servers: kotlinx.coroutines.Job? = null
    private var updates: kotlinx.coroutines.Job? = null

    /** Güncelleme indirildi: dokununca uygulama açılır ve kurulum ekranı gelir. */
    private fun notifyUpdate(file: java.io.File) {
        val open = PendingIntent.getActivity(
            this, 7, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("MaCRoBLue güncellemesi hazır")
            .setContentText("Kurmak için dokunun (${file.nameWithoutExtension}).")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 1, n)
    }
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    private var wakeLock: android.os.PowerManager.WakeLock? = null

    /** Ekran kapalıyken de sunucular yanıt versin diye işlemciyi uyanık tut. */
    private fun setWakeLock(on: Boolean) {
        if (on && wakeLock == null) {
            wakeLock = runCatching {
                getSystemService(android.os.PowerManager::class.java)
                    .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "MaCRoBLue:server")
                    .apply { setReferenceCounted(false); acquire() }
            }.getOrNull()
        } else if (!on) { runCatching { wakeLock?.release() }; wakeLock = null }
    }

    @Suppress("DEPRECATION")
    private fun setWifiLock(on: Boolean) {
        if (on && wifiLock == null) {
            wifiLock = runCatching {
                applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
                    .createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "MaCRoBLue:tcp")
                    .apply { setReferenceCounted(false); acquire() }
            }.getOrNull()
        } else if (!on) { runCatching { wifiLock?.release() }; wifiLock = null }
    }

    private fun quit() {
        updates?.cancel(); servers?.cancel(); hub.applyServers(this, false); setWifiLock(false); setWakeLock(false)
        hub.engine.stopAll()
        hub.keyboard.stop()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        observer?.cancel()
        updates?.cancel(); servers?.cancel(); hub.applyServers(this, false); setWifiLock(false); setWakeLock(false)
        runCatching { unregisterReceiver(btReceiver) }
        hub.engine.stopAll()
        hub.serviceRunning.value = false
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Makro durumu", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Bağlantı ve çalışan makrolar"
                    setShowBadge(false)
                },
            )
        }
    }

    private fun build(title: String, text: String?, running: Boolean = false): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, if (running) "Durdur" else "Başlat", action(ACTION_TOGGLE, 1))
            .addAction(0, "Kapat", action(ACTION_QUIT, 2))
            .build()
    }

    private fun action(a: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, MacroService::class.java).setAction(a),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        private const val CHANNEL = "macro"
        private const val NOTIF_ID = 7
        const val ACTION_TOGGLE = "com.virtus.macroblue.TOGGLE"
        const val ACTION_STOP_ALL = "com.virtus.macroblue.STOP_ALL"
        const val ACTION_QUIT = "com.virtus.macroblue.QUIT"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, MacroService::class.java))
        }

        fun quit(context: Context) {
            context.startService(Intent(context, MacroService::class.java).setAction(ACTION_QUIT))
        }
    }
}
