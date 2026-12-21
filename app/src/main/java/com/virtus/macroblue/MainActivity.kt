package com.virtus.macroblue

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.virtus.macroblue.service.MacroService
import com.virtus.macroblue.ui.MacroBlueTheme
import com.virtus.macroblue.ui.MainScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onPermissionsResult() }

    val requiredPermissions: Array<String>
        get() = buildList {
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_ADVERTISE)
            }
            else add(Manifest.permission.ACCESS_FINE_LOCATION)  // Android 11 ve altında yakındaki cihaz taraması için
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()

    fun requestPermissions() {
        val missing = requiredPermissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) onPermissionsResult() else permissionLauncher.launch(missing.toTypedArray())
    }

    private fun onPermissionsResult() {
        if (hub.keyboard.hasPermission()) MacroService.start(this) else hub.keyboard.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestPermissions()
        if (hub.store.state.value.settings.autoUpdateCheck) {
            lifecycleScope.launch { hub.updater.auto()?.let { promptInstall(it) } }
        }
        setContent { MacroBlueTheme { MainScreen(hub, this) } }
    }

    override fun onResume() {
        super.onResume()
        // Bluetooth ayarlardan açıldıysa ya da izin verildiyse yeniden dene.
        if (hub.keyboard.hasPermission()) {
            if (!hub.serviceRunning.value) MacroService.start(this) else hub.keyboard.start()
        }
        (hub.updater.state.value as? com.virtus.macroblue.update.UpdateState.Ready)?.let { promptInstall(it.file) }
    }

    /** Uygulama açıkken telefonun ses tuşları bağlı cihazın sesini açar / kısar (basılı tutunca cihaz tekrarlar). */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val usage = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> 0xE9
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> 0xEA
            else -> 0
        }
        if (usage != 0 && hub.store.state.value.settings.volumeKeys && hub.isConnected) {
            when (event.action) {
                android.view.KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) hub.keyboard.consumer(usage, true)
                android.view.KeyEvent.ACTION_UP -> hub.keyboard.consumer(usage, false)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** İndirilen güncellemenin kurulum ekranını dosya başına bir kez kendiliğinden açar. */
    private fun promptInstall(file: java.io.File) {
        if (hub.updater.autoPrompted == file.path || !file.exists()) return
        hub.updater.autoPrompted = file.path
        hub.updater.install(file)
    }
}
