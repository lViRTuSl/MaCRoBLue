package com.virtus.macroblue.remote

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.Closeable
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

private const val TAG = "CmdServer"
private const val MAX_CLIENTS = 4
private const val MAX_LINE = 64 * 1024

/** Bir istemciyle satır satır konuşur; bağlantı kapanana kadar döner. */
internal fun serveClient(router: CommandRouter, origin: String, input: InputStream, output: OutputStream) {
    val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
    val session = Session(origin)
    fun write(s: String) { output.write((s + "\n").toByteArray(Charsets.UTF_8)); output.flush() }
    write(router.greeting())
    while (!session.quit) {
        val line = reader.readLine() ?: break
        if (line.length > MAX_LINE) { write("ERR 413 satir cok uzun"); continue }
        router.handle(line, session)?.let { write(it) }
    }
}

/** Yerel ağdan TCP bağlantılarını kabul eden komut sunucusu. */
class TcpCommandServer(private val port: Int) : CommandSource {
    override val name = "TCP:$port"
    @Volatile private var server: ServerSocket? = null
    private val clients = mutableSetOf<Closeable>()
    private val count = AtomicInteger()

    override fun start(router: CommandRouter) {
        running = true
        thread(name = "tcp-accept", isDaemon = true) {
          while (running) {
            try {
                val ss = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(port)) }
                server = ss
                val ips = localAddresses()
                router.report("TCP", if (ips.isEmpty()) "port $port dinleniyor (Wi-Fi yok)" else ips.joinToString(", ") { "$it:$port" } + " dinleniyor")
                while (!ss.isClosed) {
                    val s = ss.accept()
                    val addr = s.inetAddress
                    if (!isLocal(addr) || count.get() >= MAX_CLIENTS) {
                        runCatching { s.getOutputStream().write("ERR 403 yalniz yerel ag / istemci siniri\n".toByteArray()); s.close() }
                        continue
                    }
                    s.tcpNoDelay = true
                    synchronized(clients) { clients += s }
                    count.incrementAndGet()
                    thread(name = "tcp-client", isDaemon = true) {
                        try { serveClient(router, "tcp:${addr.hostAddress}", s.getInputStream(), s.getOutputStream()) }
                        catch (e: Exception) { Log.d(TAG, "tcp client", e) }
                        finally {
                            runCatching { s.close() }
                            synchronized(clients) { clients -= s }
                            count.decrementAndGet()
                        }
                    }
                }
            } catch (e: Exception) {
                Log.i(TAG, "tcp server: ${e.message}")
                runCatching { server?.close() }
                if (running) { router.report("TCP", "port $port açılamadı, yeniden deneniyor: ${e.message}"); Thread.sleep(3000) }
            }
          }
        }
    }

    override fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        synchronized(clients) { clients.forEach { runCatching { it.close() } }; clients.clear() }
    }

    @Volatile private var running = false

    private fun isLocal(a: InetAddress): Boolean {
        if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress) return true
        if (a is Inet6Address) {
            val b0 = a.address[0].toInt() and 0xFE
            if (b0 == 0xFC) return true // fc00::/7 benzersiz yerel adres
        }
        // 100.64.0.0/10 (paylaşımlı / tethering) de yerel kabul edilir.
        val b = a.address
        return b.size == 4 && (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 64
    }

    companion object {
        /** Telefonun yerel ağdaki IPv4 adresleri (ayarlarda gösterilir). */
        fun localAddresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filter { it.isSiteLocalAddress && it.address.size == 4 }
                .mapNotNull { it.hostAddress }
        }.getOrDefault(emptyList())
    }
}

/** Bluetooth seri bağlantı (RFCOMM / SPP) üzerinden komut sunucusu. */
class BtCommandServer(private val context: Context) : CommandSource {
    override val name = "BT-SPP"
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var running = false
    private val clients = mutableSetOf<Closeable>()

    @SuppressLint("MissingPermission")
    override fun start(router: CommandRouter) {
        running = true
        thread(name = "bt-accept", isDaemon = true) {
            while (running) {
                try {
                    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return@thread
                    val ss = adapter.listenUsingRfcommWithServiceRecord("MaCRoBLue Komut", SPP_UUID)
                    server = ss
                    router.report("SPP", "Bluetooth seri (SPP) dinleniyor")
                    while (running) {
                        val s = ss.accept()
                        if (synchronized(clients) { clients.size } >= MAX_CLIENTS) { runCatching { s.close() }; continue }
                        synchronized(clients) { clients += s }
                        thread(name = "bt-client", isDaemon = true) {
                            try { serveClient(router, "bt:${s.remoteDevice.address}", s.inputStream, s.outputStream) }
                            catch (e: Exception) { Log.d(TAG, "bt client", e) }
                            finally { runCatching { s.close() }; synchronized(clients) { clients -= s } }
                        }
                    }
                } catch (e: Exception) {
                    Log.i(TAG, "bt server: ${e.message}")
                    runCatching { server?.close() }
                    if (running) router.report("SPP", "Bluetooth seri bekliyor: ${e.message ?: "Bluetooth kapalı"}")
                    if (running) Thread.sleep(3000) // Bluetooth kapalıysa bekleyip yeniden dene
                }
            }
        }
    }

    override fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        synchronized(clients) { clients.forEach { runCatching { it.close() } }; clients.clear() }
    }

    companion object { val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB") }
}
