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
import com.virtus.macroblue.hub
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Uygulama arka plandayken Bluetooth klavye bağlantısını ve makroları canlı tutar. */
class MacroService : Service() {

    private var observer: Job? = null

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_ON -> hub.keyboard.bt.start()
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                    if (!hub.keyboard.isTv) hub.engine.stopAll()
                    hub.keyboard.bt.stop()
                    hub.keyboard.bt.start() // "Bluetooth kapalı" durumunu göstermek için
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
            ServiceCompat.startForeground(this, NOTIF_ID, QuickRemote.build(this, CHANNEL, null), type)
        } catch (e: Exception) {
            stopSelf(); return
        }
        hub.serviceRunning.value = true
        ContextCompat.registerReceiver(
            this, btReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED,
        )
        hub.keyboard.start()
        updates = hub.scope.launch {
            while (true) {
                if (hub.store.state.value.settings.autoUpdateCheck) {
                    hub.updater.auto()?.let { notifyUpdate(it) }
                }
                kotlinx.coroutines.delay(6 * 60 * 60 * 1000L)
            }
        }
        observer = hub.scope.launch {
            combine(hub.keyboard.status, hub.engine.runs, hub.engine.countdown, hub.store.state) { st, runs, cd, saved ->
                QuickState(
                    st.copy(message = null), saved.settings.devices.map { it.copy(lastUsed = 0, tab = -1, host = null) }, saved.settings.lastHost,
                    runs.size, cd, saved.rows.any { it.enabled && it.steps.isNotEmpty() },
                )
            }.distinctUntilChanged().collect {
                getSystemService(NotificationManager::class.java).notify(NOTIF_ID, QuickRemote.build(this@MacroService, CHANNEL, it))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> hub.toggleAll()
            null -> {}
            ACTION_STOP_ALL -> hub.engine.stopAll()
            ACTION_QUIT -> { quit(); return START_NOT_STICKY }
            else -> {
                // Bildirimdeki hızlı kumanda: tuş yalnız seçili ve bağlı cihaza gider.
                QuickRemote.keyOf(intent.action)?.let { if (hub.isConnected) hub.typer.media(it) }
                QuickRemote.deviceOf(intent.action)?.let { if (!(hub.isConnected && hub.keyboard.status.value.hostAddress == it)) hub.keyboard.connect(it) }
            }
        }
        return START_STICKY
    }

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
    private fun quit() {
        updates?.cancel()
        hub.engine.stopAll()
        hub.keyboard.stop()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        observer?.cancel()
        updates?.cancel()
        runCatching { unregisterReceiver(btReceiver) }
        hub.engine.stopAll()
        hub.serviceRunning.value = false
        super.onDestroy()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        run {  // var olan kanalın adı da güncellenir; kullanıcının ayarları korunur
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Hızlı kumanda", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Seçili cihazın ses ve medya tuşları, bağlantı durumu"
                    setShowBadge(false)
                },
            )
        }
    }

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
