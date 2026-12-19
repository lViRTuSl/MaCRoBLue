package com.virtus.macroblue.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.virtus.macroblue.MainActivity
import com.virtus.macroblue.hub
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Hızlı ayarlar kutucuğu: tüm makroları tek dokunuşla başlatır/durdurur. */
class MacroTileService : TileService() {
    private var job: Job? = null

    override fun onStartListening() {
        job = hub.scope.launch {
            combine(hub.engine.runs, hub.engine.countdown, hub.keyboard.status) { r, c, s -> Triple(r.size, c, s) }
                .collect { (running, cd, _) -> refresh(running > 0 || cd > 0) }
        }
    }

    override fun onStopListening() { job?.cancel(); job = null }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        if (hub.serviceRunning.value && hub.isConnected) {
            hub.toggleAll()
            return
        }
        val intent = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refresh(active: Boolean) {
        val tile = qsTile ?: return
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = when {
            !hub.isConnected -> "Bağlı değil"
            active -> "Çalışıyor"
            else -> "Durdu"
        }
        tile.updateTile()
    }
}
