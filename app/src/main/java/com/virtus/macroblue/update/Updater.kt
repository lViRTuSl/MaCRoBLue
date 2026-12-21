package com.virtus.macroblue.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.virtus.macroblue.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class Release(val version: String, val notes: String, val apkUrl: String, val size: Long)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data class Ready(val release: Release, val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** GitHub Releases üzerinden kendi kendini güncelleme. */
class Updater(private val context: Context) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun check(silent: Boolean = false) = withContext(Dispatchers.IO) {
        if (_state.value is UpdateState.Downloading) return@withContext
        _state.value = UpdateState.Checking
        try {
            val conn = (URL("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest").openConnection() as HttpURLConnection).apply {
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "MaCRoBLue-Android")
                connectTimeout = 10_000; readTimeout = 15_000
            }
            if (conn.responseCode != 200) {
                // GitHub API mobil operatörlerin ortak IP'lerinde sık sık sınıra takılır (403/429):
                // o zaman sürüm sayfasının yönlendirmesinden öğren.
                val r = fromRedirect()
                _state.value = when {
                    r == null -> if (silent) UpdateState.Idle else UpdateState.Failed("Sürüm bilgisi alınamadı (${conn.responseCode}).")
                    !isNewer(r.version, BuildConfig.VERSION_NAME) -> if (silent) UpdateState.Idle else UpdateState.UpToDate
                    else -> UpdateState.Available(r)
                }
                return@withContext
            }
            val root = json.parseToJsonElement(conn.inputStream.bufferedReader().use { it.readText() }).jsonObject
            val tag = root["tag_name"]?.jsonPrimitive?.content.orEmpty().removePrefix("v")
            val notes = root["body"]?.jsonPrimitive?.content.orEmpty()
            val asset = root["assets"]?.jsonArray?.map { it.jsonObject }
                ?.firstOrNull { it["name"]?.jsonPrimitive?.content?.endsWith(".apk") == true }
            if (asset == null || !isNewer(tag, BuildConfig.VERSION_NAME)) {
                _state.value = if (silent) UpdateState.Idle else UpdateState.UpToDate
                return@withContext
            }
            _state.value = UpdateState.Available(
                Release(
                    tag, notes,
                    asset["browser_download_url"]!!.jsonPrimitive.content,
                    asset["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L,
                ),
            )
        } catch (e: Exception) {
            val r = fromRedirect()
            _state.value = when {
                r == null -> if (silent) UpdateState.Idle else UpdateState.Failed("Bağlantı hatası: ${e.message}")
                !isNewer(r.version, BuildConfig.VERSION_NAME) -> if (silent) UpdateState.Idle else UpdateState.UpToDate
                else -> UpdateState.Available(r)
            }
        }
    }

    /** API'siz yedek yol: /releases/latest adresinin yönlendirdiği etiketten sürümü ve APK adresini çıkarır. */
    private fun fromRedirect(): Release? = try {
        val c = (URL("https://github.com/${BuildConfig.GITHUB_REPO}/releases/latest").openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "MaCRoBLue-Android")
            connectTimeout = 10_000; readTimeout = 15_000
        }
        val loc = c.getHeaderField("Location").orEmpty()
        c.disconnect()
        val tag = loc.substringAfter("/releases/tag/", "").substringBefore('?').takeIf { it.isNotBlank() }
        tag?.let {
            val v = it.removePrefix("v")
            Release(v, "", "https://github.com/${BuildConfig.GITHUB_REPO}/releases/download/$it/MaCRoBLue-$v.apk", 0L)
        }
    } catch (_: Exception) { null }

    suspend fun download(release: Release) = withContext(Dispatchers.IO) {
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
            val out = File(dir, "MaCRoBLue-${release.version}.apk")
            _state.value = UpdateState.Downloading(release, 0f)
            val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = true
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.size
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    var last = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        read += n
                        if (total > 0 && read - last > 128 * 1024) {
                            last = read
                            _state.value = UpdateState.Downloading(release, read.toFloat() / total)
                        }
                    }
                }
            }
            _state.value = UpdateState.Ready(release, out)
        } catch (e: Exception) {
            _state.value = UpdateState.Failed("İndirme başarısız: ${e.message}")
        }
    }

    /** Kurulum ekranını açar; bilinmeyen kaynak izni yoksa önce o ayarı açar ve false döner. */
    fun install(file: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }

    fun dismiss() { _state.value = UpdateState.Idle }

    /** Kurulum ekranı bu dosya için bir kez kendiliğinden açıldı mı. */
    @Volatile var autoPrompted: String? = null

    /** Sessiz denetim; yeni sürüm varsa kendiliğinden indirir. Hazır dosyayı döner. */
    suspend fun auto(): File? {
        when (val s = _state.value) {
            is UpdateState.Ready -> return s.file.takeIf { it.exists() }
            is UpdateState.Downloading -> return null
            else -> {}
        }
        check(silent = true)
        val a = _state.value as? UpdateState.Available ?: return null
        download(a.release)
        return (_state.value as? UpdateState.Ready)?.file
    }

    companion object {
        fun isNewer(remote: String, local: String): Boolean {
            fun parts(v: String) = v.split('.', '-').mapNotNull { it.toIntOrNull() }
            val r = parts(remote); val l = parts(local)
            for (i in 0 until maxOf(r.size, l.size)) {
                val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
                if (a != b) return a > b
            }
            return false
        }
    }
}
