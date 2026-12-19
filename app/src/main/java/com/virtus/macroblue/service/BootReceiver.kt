package com.virtus.macroblue.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.virtus.macroblue.hub

/** Telefon açılınca ya da uygulama güncellenince hizmeti (klavye + komut sunucuları) kendiliğinden başlatır. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (context.hub.keyboard.hasPermission()) runCatching { MacroService.start(context) }
            }
        }
    }
}
