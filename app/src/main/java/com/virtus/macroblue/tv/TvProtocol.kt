package com.virtus.macroblue.tv

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

/*
 * Android TV Remote protokolü (v2): Google TV / Android TV'lerde hazır gelen uzaktan kumanda hizmeti.
 * 6467 eşleşme (ekrandaki 6 haneli kod), 6466 kumanda. İletiler uzunluk önekli protobuf'tır.
 * Bu dosya bilerek Android sınıfı kullanmaz; düz JVM'de sahte TV ile denenebilir.
 */

const val TV_REMOTE_PORT = 6466
const val TV_PAIR_PORT = 6467

/** TV bu telefonu tanımıyor: kodla yeniden eşleşmek gerekir. */
class TvAuthException(message: String, cause: Throwable? = null) : IOException(message, cause)
class TvCodeException : IOException("Kod yanlış")

// ---- Küçük protobuf yazıcı / okuyucu ----

class Pb {
    private val out = ByteArrayOutputStream()
    private fun varint(v: Long) { var x = v; while (x and 0x7FL.inv() != 0L) { out.write(((x and 0x7F) or 0x80).toInt()); x = x ushr 7 }; out.write(x.toInt()) }
    fun int(field: Int, v: Int) = apply { varint((field shl 3).toLong()); varint(v.toLong()) }
    fun bytes(field: Int, v: ByteArray) = apply { varint((field shl 3 or 2).toLong()); varint(v.size.toLong()); out.write(v) }
    fun str(field: Int, v: String) = bytes(field, v.toByteArray())
    fun msg(field: Int, v: Pb) = bytes(field, v.build())
    fun build(): ByteArray = out.toByteArray()
    fun framed(): ByteArray = build().let { b -> Pb().also { it.varint(b.size.toLong()) }.build() + b }
}

class PbMsg(private val fields: Map<Int, Any>) {
    fun has(f: Int) = fields.containsKey(f)
    fun int(f: Int): Int? = (fields[f] as? Long)?.toInt()
    fun bytes(f: Int): ByteArray? = fields[f] as? ByteArray
    fun str(f: Int): String? = bytes(f)?.toString(Charsets.UTF_8)
    fun msg(f: Int): PbMsg? = bytes(f)?.let { parse(it) }

    companion object {
        fun parse(b: ByteArray): PbMsg {
            val m = LinkedHashMap<Int, Any>()
            var i = 0
            fun varint(): Long {
                var r = 0L; var s = 0
                while (true) {
                    if (i >= b.size || s > 63) throw IOException("Bozuk ileti")
                    val c = b[i++].toInt(); r = r or ((c and 0x7F).toLong() shl s); if (c and 0x80 == 0) return r; s += 7
                }
            }
            while (i < b.size) {
                val tag = varint().toInt()
                when (tag and 7) {
                    0 -> m[tag ushr 3] = varint()
                    1 -> i += 8
                    5 -> i += 4
                    2 -> { val n = varint().toInt(); if (n < 0 || i + n > b.size) throw IOException("Bozuk ileti"); m[tag ushr 3] = b.copyOfRange(i, i + n); i += n }
                    else -> throw IOException("Bozuk ileti")
                }
            }
            return PbMsg(m)
        }

        /** Uzunluk önekli bir ileti okur; bağlantı kapandıysa EOFException. */
        fun read(ins: InputStream): PbMsg {
            var n = 0; var s = 0
            while (true) {
                val c = ins.read(); if (c < 0) throw EOFException("Bağlantı kapandı")
                n = n or ((c and 0x7F) shl s); if (c and 0x80 == 0) break; s += 7
                if (s > 28) throw IOException("Bozuk ileti")
            }
            if (n < 0 || n > 4_000_000) throw IOException("Bozuk ileti")
            val b = ByteArray(n); var o = 0
            while (o < n) { val r = ins.read(b, o, n - o); if (r < 0) throw EOFException("Bağlantı kapandı"); o += r }
            return parse(b)
        }
    }
}

// ---- Telefonun kimliği (kendi imzaladığı sertifika; TV eşleşmeyi bununla hatırlar) ----

class TvIdentity(val key: PrivateKey, val cert: X509Certificate) {
    fun encode(): String = Base64.getEncoder().let { it.encodeToString(key.encoded) + "\n" + it.encodeToString(cert.encoded) }

    /** TV'nin sertifikası denetlenmez: güven, ekrandaki kodla kurulur ve iki sertifikaya da bağlıdır. */
    fun sslContext(): SSLContext {
        val km = object : X509ExtendedKeyManager() {
            // TV'nin gönderdiği yayıncı listesine bakılmadan hep aynı sertifika sunulur.
            override fun chooseClientAlias(t: Array<out String>?, i: Array<out Principal>?, s: Socket?) = "tv"
            override fun chooseEngineClientAlias(t: Array<out String>?, i: Array<out Principal>?, e: SSLEngine?) = "tv"
            override fun getClientAliases(t: String?, i: Array<out Principal>?) = arrayOf("tv")
            override fun getServerAliases(t: String?, i: Array<out Principal>?): Array<String>? = null
            override fun chooseServerAlias(t: String?, i: Array<out Principal>?, s: Socket?): String? = null
            override fun getCertificateChain(a: String?) = arrayOf(cert)
            override fun getPrivateKey(a: String?) = key
        }
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(km), arrayOf(tm), null) }
    }

    fun connect(host: String, port: Int, timeoutMs: Int = 5000, onTcp: () -> Unit = {}): SSLSocket {
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(host, port), timeoutMs)
            onTcp()
            raw.tcpNoDelay = true
            raw.keepAlive = true
            val s = sslContext().socketFactory.createSocket(raw, host, port, true) as SSLSocket
            s.useClientMode = true
            s.soTimeout = 10_000
            s.startHandshake()
            return s
        } catch (e: Exception) { runCatching { raw.close() }; throw e }
    }

    companion object {
        fun decode(text: String): TvIdentity {
            val (k, c) = text.trim().lines()
            val d = Base64.getDecoder()
            return TvIdentity(
                KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(d.decode(k))),
                CertificateFactory.getInstance("X.509").generateCertificate(d.decode(c).inputStream()) as X509Certificate,
            )
        }

        private fun der(tag: Int, vararg parts: ByteArray): ByteArray {
            val body = parts.fold(ByteArray(0)) { a, b -> a + b }
            val n = body.size
            val len = when {
                n < 0x80 -> byteArrayOf(n.toByte())
                n < 0x100 -> byteArrayOf(0x81.toByte(), n.toByte())
                else -> byteArrayOf(0x82.toByte(), (n shr 8).toByte(), n.toByte())
            }
            return byteArrayOf(tag.toByte()) + len + body
        }
        private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

        fun generate(name: String): TvIdentity {
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val alg = der(0x30, hex("06092A864886F70D01010B"), hex("0500"))  // sha256WithRSAEncryption
            val dn = der(0x30, der(0x31, der(0x30, hex("0603550403"), der(0x0C, name.toByteArray()))))
            val validity = der(0x30, der(0x17, "200101000000Z".toByteArray()), der(0x17, "491231235959Z".toByteArray()))
            val ext = der(0xA3, der(0x30, der(0x30, hex("0603551D13"), hex("0101FF"), der(0x04, der(0x30, hex("0101FF"))))))
            val serial = BigInteger.valueOf(System.currentTimeMillis()).toByteArray()
            val tbs = der(0x30, der(0xA0, hex("020102")), der(0x02, serial), alg, dn, validity, dn, kp.public.encoded, ext)
            val sig = Signature.getInstance("SHA256withRSA").apply { initSign(kp.private); update(tbs) }.sign()
            val cert = der(0x30, tbs, alg, der(0x03, byteArrayOf(0), sig))
            return TvIdentity(kp.private, CertificateFactory.getInstance("X.509").generateCertificate(cert.inputStream()) as X509Certificate)
        }
    }
}

// ---- Eşleşme ----

/** [start] TV'nin ekranına kod getirir, [finish] kodu doğrular. Engelleyicidir; arka planda çağrılır. */
class TvPairing(private val id: TvIdentity, private val host: String, private val clientName: String, private val port: Int = TV_PAIR_PORT) {
    @Volatile private var sock: SSLSocket? = null
    @Volatile private var closed = false

    private fun outer() = Pb().int(1, 2).int(2, 200)
    private fun send(m: Pb) { sock!!.outputStream.apply { write(m.framed()); flush() } }
    private fun recv(field: Int): PbMsg {
        while (true) {
            val m = PbMsg.read(sock!!.inputStream)
            when (m.int(2)) { 200 -> {}; 402 -> throw TvCodeException(); else -> throw IOException("TV eşleşmeyi geri çevirdi (${m.int(2)})") }
            if (m.has(field)) return m
        }
    }
    private val hexCode get() = Pb().int(1, 3).int(2, 6)  // onaltılık, 6 hane

    fun start() {
        sock = id.connect(host, port)
        if (closed) { close(); throw IOException("Vazgeçildi") }  // bağlanırken iptal edildi: TV'de kod çıkmasın
        send(outer().msg(10, Pb().str(1, "atvremote").str(2, clientName)))
        recv(11)
        send(outer().msg(20, Pb().msg(1, hexCode).int(3, 1)))
        recv(20)
        send(outer().msg(30, Pb().msg(1, hexCode).int(2, 1)))
        recv(31)
    }

    fun finish(code: String) {
        val c = code.trim().uppercase()
        if (!Regex("[0-9A-F]{6}").matches(c)) throw TvCodeException()
        val b = ByteArray(3) { c.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val hash = secret(id.cert, sock!!.session.peerCertificates[0] as X509Certificate, b.copyOfRange(1, 3))
        if (hash[0] != b[0]) throw TvCodeException()  // yanlış yazım TV'ye gitmeden yakalanır, kod geçerli kalır
        sock!!.soTimeout = 15_000
        send(outer().msg(40, Pb().bytes(1, hash)))
        recv(41)
        close()
    }

    /** Kod beklenirken soket açık kalır; okuma yapılmadığı için zaman aşımı olmaz. */
    fun close() { closed = true; runCatching { sock?.close() }; sock = null }

    companion object {
        private fun strip(n: BigInteger) = n.abs().toByteArray().let { b -> b.copyOfRange(b.indexOfFirst { it.toInt() != 0 }.coerceAtLeast(0), b.size) }
        fun secret(client: X509Certificate, server: X509Certificate, nonce: ByteArray): ByteArray {
            val d = MessageDigest.getInstance("SHA-256")
            for (k in listOf(client, server)) (k.publicKey as? RSAPublicKey ?: throw IOException("TV sertifikası desteklenmiyor"))
                .let { d.update(strip(it.modulus)); d.update(strip(it.publicExponent)) }
            d.update(nonce)
            return d.digest()
        }
    }
}

// ---- Kumanda oturumu ----

/** Açık kumanda bağlantısı. [run] bağlantı kopana kadar engeller; gönderimler başka iş parçacığından yapılabilir. */
class TvSession(private val id: TvIdentity, private val host: String, private val port: Int = TV_REMOTE_PORT) {
    private var sock: SSLSocket? = null
    @Volatile private var closed = false
    @Volatile private var ready = false
    private var features = FEATURES
    private var imeCounter = 0
    private var fieldCounter = 0
    @Volatile private var lastRx = 0L
    /** TV 5 sn'de bir yoklar; son 12 sn'de ses çıkmadıysa bağlantı büyük olasılıkla ölüdür. */
    val alive: Boolean get() = ready && !closed && System.nanoTime() - lastRx < 12_000_000_000L

    /** Hata olursa fırlatır: TvAuthException = eşleşme gerekli, diğer IOException = ağ sorunu / kopma. */
    fun run(onReady: () -> Unit) {
        var reached = false
        try {
            val s = id.connect(host, port) { reached = true }.also { sock = it }
            if (closed) { s.close(); return }
            s.soTimeout = 20_000  // TV 5 sn'de bir yoklar; 20 sn sessizlik = kopmuş
            while (!closed) {
                val m = PbMsg.read(s.inputStream)
                lastRx = System.nanoTime()
                when {
                    m.has(1) -> {
                        m.msg(1)?.int(1)?.let { features = FEATURES and it }
                        send(Pb().msg(1, Pb().int(1, features).msg(2, Pb().int(3, 1).str(4, "1").str(5, "atvremote").str(6, "1.0.0"))))
                    }
                    m.has(2) -> { send(Pb().msg(2, Pb().int(1, features))); up(onReady) }
                    m.has(8) -> send(Pb().msg(9, Pb().int(1, m.msg(8)?.int(1) ?: 0)))
                    m.has(40) -> up(onReady)
                    m.has(20) -> m.msg(20)?.let { k -> k.msg(1)?.int(1)?.let { imeCounter = it }; k.msg(2)?.int(1)?.let { fieldCounter = it } }
                    m.has(22) -> m.msg(22)?.msg(2)?.int(1)?.let { fieldCounter = it }
                    m.has(21) -> m.msg(21)?.let { k -> k.int(1)?.let { imeCounter = it }; k.int(2)?.let { fieldCounter = it } }
                }
            }
        } catch (e: IOException) {
            if (closed) return
            // Ulaşılan TV, oturum açılmadan hattı kapatıyorsa (uyarıyla ya da sessizce) bu telefonu tanımıyordur.
            if (reached && !ready && e !is SocketTimeoutException) throw TvAuthException("TV bu telefonu tanımıyor", e)
            throw e
        } finally { close() }
    }

    private fun up(onReady: () -> Unit) { if (!ready) { ready = true; onReady() } }

    private fun send(m: Pb): Boolean {
        val s = sock ?: return false
        return try { synchronized(this) { s.outputStream.write(m.framed()); s.outputStream.flush() }; true }
        catch (_: IOException) { runCatching { s.close() }; false }
    }

    /** dir: 3 kısa basış, 1 basılı tutmaya başla, 2 bırak. */
    fun key(code: Int, dir: Int = 3): Boolean = ready && send(Pb().msg(10, Pb().int(1, code).int(2, dir)))

    /** TV'de açık olan yazı alanına metin ekler. */
    fun text(t: String): Boolean = ready && t.isNotEmpty() && send(
        Pb().msg(21, Pb().int(1, imeCounter).int(2, fieldCounter)
            .msg(3, Pb().int(1, 1).msg(2, Pb().int(1, t.length).int(2, t.length).str(3, t)))),
    )

    fun close() { closed = true; runCatching { sock?.close() } }

    private companion object { const val FEATURES = 1 or 2 or 4 or 32 or 64 or 512 }
}
