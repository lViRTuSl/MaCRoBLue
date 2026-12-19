package com.virtus.macroblue.remote

import com.virtus.macroblue.BuildConfig
import com.virtus.macroblue.Hub
import com.virtus.macroblue.hid.HidState
import java.util.Locale
import kotlin.math.roundToInt

/** Bir komut kaynağı (TCP, Bluetooth seri…). */
interface CommandSource {
    val name: String
    fun start(router: CommandRouter)
    fun stop()
}

/** Tek bir bağlantının oturumu: kimlik doğrulama durumu. */
class Session(val origin: String) {
    var authed = false
    var quit = false
}

class CommandError(val code: Int, message: String) : Exception(message)

/**
 * Metin tabanlı komut protokolü (bkz. docs/AI_KOMUT_PROTOKOLU.md).
 * Her satır bir komuttur; yanıt "OK ..." ya da "ERR <kod> <açıklama>" tek satırdır.
 * Satır "#etiket " ile başlarsa yanıt da aynı etiketle başlar.
 */
class CommandRouter(private val hub: Hub) {
    private val sources = mutableListOf<CommandSource>()

    @Synchronized fun register(source: CommandSource) { sources += source; source.start(this) }
    @Synchronized fun stopAll() { sources.forEach { runCatching { it.stop() } }; sources.clear(); serverStatus.value = emptyMap() }

    /** Sunucuların durumu (ana ekranda gösterilir): ad -> açıklama. */
    val serverStatus = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())

    fun report(name: String, text: String?) {
        serverStatus.value = if (text == null) serverStatus.value - name else serverStatus.value + (name to text)
    }

    private val kb get() = hub.keyboard
    private val settings get() = hub.store.state.value.settings

    fun greeting() = "MACROBLUE ${BuildConfig.VERSION_NAME} READY"

    /** Bir satırı çalıştırır ve yanıt satırını döner (boş satıra null). */
    fun handle(rawLine: String, session: Session): String? {
        var line = rawLine.trimEnd('\r', '\n').trimStart()
        if (line.isEmpty() || line.startsWith("//")) return null
        var tag = ""
        if (line.startsWith("#")) {
            val sp = line.indexOf(' ')
            tag = (if (sp < 0) line else line.substring(0, sp)) + " "
            line = if (sp < 0) "" else line.substring(sp + 1).trimStart()
            if (line.isEmpty()) return tag + "ERR 400 bos komut"
        }
        return tag + try {
            val r = exec(line, session)
            if (r.isEmpty()) "OK" else "OK $r"
        } catch (e: CommandError) {
            "ERR ${e.code} ${e.message}"
        } catch (e: Exception) {
            "ERR 500 ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun exec(line: String, session: Session): String {
        val sp = line.indexOf(' ')
        val cmd = (if (sp < 0) line else line.substring(0, sp)).uppercase(Locale.ROOT)
        val rest = if (sp < 0) "" else line.substring(sp + 1)
        val a = rest.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

        when (cmd) {
            "AUTH" -> return "AUTHENTICATED" // eski istemciler için; giriş gerekmez
            "PING" -> return "PONG"
            "QUIT", "EXIT", "BYE" -> { session.quit = true; return "BYE" }
        }
        when (cmd) {
            "HELP" -> return HELP
            "STATUS" -> return status()
            "SCREEN" -> {
                if (a.isEmpty()) return "${settings.screenW} ${settings.screenH}"
                val w = int(a, 0, 1..20000); val h = int(a, 1, 1..20000)
                hub.store.updateSettings { it.copy(screenW = w, screenH = h) }
                return "$w $h"
            }
            "TYPEDELAY" -> {
                if (a.isEmpty()) return settings.typeDelayMs.toString()
                val d = int(a, 0, 0..1000)
                hub.store.updateSettings { it.copy(typeDelayMs = d) }
                return d.toString()
            }
            "WAIT", "SLEEP" -> { Thread.sleep(int(a, 0, 0..60000).toLong()); return "" }
            "MACRO" -> return macro(a)
            "LIST" -> return macro(listOf("LIST"))
        }

        // Buradan sonrası bilgisayara bağlantı ister.
        if (kb.status.value.state != HidState.CONNECTED) throw CommandError(503, "bilgisayara bagli degil")

        when (cmd) {
            "KEY", "TAP", "PRESS" -> {
                val s = stroke(a.getOrNull(0))
                val hold = if (a.size > 1) int(a, 1, 1..10000) else 40
                send(kb.press(s.usage, s.mods)); Thread.sleep(hold.toLong()); send(kb.release(s.usage, s.mods))
            }
            "DOWN", "KEYDOWN" -> { val s = stroke(a.getOrNull(0)); send(kb.press(s.usage, s.mods)) }
            "UP", "KEYUP" -> { val s = stroke(a.getOrNull(0)); send(kb.release(s.usage, s.mods)) }
            "RELEASEALL", "RELEASE" -> { kb.releaseAll(); kb.mouseReleaseAll() }
            "TYPE", "TEXT" -> return type(unescape(rest))
            "MOVE" -> { send(kb.mouseAbs(px(a, 0, settings.screenW), px(a, 1, settings.screenH))) }
            "MOVEN" -> { send(kb.mouseAbs(int(a, 0, 0..32767), int(a, 1, 0..32767))) }
            "MOVEREL", "MOUSEMOVE" -> { send(kb.mouseMove(int(a, 0, -32767..32767), int(a, 1, -32767..32767))) }
            "CLICK", "DCLICK", "DOUBLECLICK" -> {
                val (btn, i) = button(a)
                if (a.size >= i + 2) send(kb.mouseAbs(px(a, i, settings.screenW), px(a, i + 1, settings.screenH)))
                val times = if (cmd == "CLICK") 1 else 2
                repeat(times) { n ->
                    if (n > 0) Thread.sleep(80)
                    send(kb.mouseButton(btn, true)); Thread.sleep(40); send(kb.mouseButton(btn, false))
                }
            }
            "MDOWN", "MOUSEDOWN" -> { send(kb.mouseButton(button(a).first, true)) }
            "MUP", "MOUSEUP" -> { send(kb.mouseButton(button(a).first, false)) }
            "DRAG" -> {
                val (btn, i) = button(a)
                val x1 = px(a, i, settings.screenW); val y1 = px(a, i + 1, settings.screenH)
                val x2 = px(a, i + 2, settings.screenW); val y2 = px(a, i + 3, settings.screenH)
                val ms = if (a.size > i + 4) int(a, i + 4, 0..60000) else 300
                send(kb.mouseAbs(x1, y1)); Thread.sleep(30)
                send(kb.mouseButton(btn, true)); Thread.sleep(30)
                val steps = (ms / 10).coerceIn(1, 1000)
                for (k in 1..steps) {
                    val t = k.toDouble() / steps
                    send(kb.mouseAbs((x1 + (x2 - x1) * t).roundToInt(), (y1 + (y2 - y1) * t).roundToInt()))
                    Thread.sleep((ms / steps).toLong().coerceAtLeast(1))
                }
                send(kb.mouseButton(btn, false))
            }
            "SCROLL", "WHEEL" -> { send(kb.mouseMove(0, 0, int(a, 0, -10000..10000))) }
            "HSCROLL" -> { send(kb.mouseMove(0, 0, 0, int(a, 0, -10000..10000))) }
            else -> throw CommandError(400, "bilinmeyen komut: $cmd (HELP)")
        }
        return ""
    }

    private fun status(): String {
        val st = kb.status.value
        val s = settings
        return "connected=${if (st.state == HidState.CONNECTED) 1 else 0} state=${st.state} " +
            "host=${(st.hostName ?: "-").replace(' ', '_')} screen=${s.screenW}x${s.screenH} " +
            "layout=${s.hostLayout} typedelay=${s.typeDelayMs} macros_running=${hub.engine.runs.value.size} " +
            "version=${BuildConfig.VERSION_NAME}"
    }

    private fun macro(a: List<String>): String {
        val sub = a.getOrNull(0)?.uppercase(Locale.ROOT) ?: throw CommandError(400, "MACRO LIST|START|STOP|STOPALL")
        val name = a.drop(1).joinToString(" ")
        return when (sub) {
            "LIST" -> hub.store.state.value.rows.joinToString(";") {
                "${it.name.replace(';', ',')}=${if (hub.engine.isRunning(it.id)) "running" else "stopped"}"
            }
            "STOPALL" -> { hub.engine.stopAll(); "" }
            "START" -> {
                if (kb.status.value.state != HidState.CONNECTED) throw CommandError(503, "bilgisayara bagli degil")
                if (!hub.engine.start(find(name))) throw CommandError(500, "makro baslatilamadi")
                ""
            }
            "STOP" -> { hub.engine.stop(find(name)); "" }
            else -> throw CommandError(400, "MACRO LIST|START|STOP|STOPALL")
        }
    }

    private fun find(key: String): String {
        if (key.isBlank()) throw CommandError(400, "makro adi gerekli")
        return hub.store.state.value.rows.firstOrNull { it.id == key || it.name.equals(key, ignoreCase = true) }?.id
            ?: throw CommandError(404, "makro yok: $key")
    }

    private fun type(text: String): String {
        if (text.isEmpty()) throw CommandError(400, "yazilacak metin yok")
        val layout = hub.layout
        val strokes = text.map { c -> KeyNames.charStroke(c, layout) ?: throw CommandError(422, "bu duzende yazilamayan karakter: '$c'") }
        val gap = settings.typeDelayMs.toLong()
        for (s in strokes) {
            send(kb.press(s.usage, s.mods)); Thread.sleep(maxOf(8L, gap / 2 + 4)); send(kb.release(s.usage, s.mods))
            if (gap > 0) Thread.sleep(gap)
        }
        return strokes.size.toString()
    }

    private fun stroke(arg: String?): Stroke =
        KeyNames.parseCombo(arg ?: throw CommandError(400, "tus gerekli"), hub.layout)
            ?: throw CommandError(404, "bilinmeyen tus: $arg")

    /** İsteğe bağlı ilk argüman fare tuşu ise onu ve sonraki argüman indeksini döner. */
    private fun button(a: List<String>): Pair<Int, Int> {
        val b = when (a.getOrNull(0)?.uppercase(Locale.ROOT)) {
            "LEFT", "L" -> 1; "RIGHT", "R" -> 2; "MIDDLE", "M" -> 4; "BACK", "X1" -> 8; "FORWARD", "X2" -> 16
            else -> return 1 to 0
        }
        return b to 1
    }

    private fun int(a: List<String>, i: Int, range: IntRange): Int {
        val s = a.getOrNull(i) ?: throw CommandError(400, "eksik sayi (arguman ${i + 1})")
        val v = s.toIntOrNull() ?: throw CommandError(400, "sayi degil: $s")
        if (v !in range) throw CommandError(400, "aralik disi: $v (${range.first}..${range.last})")
        return v
    }

    /** Piksel koordinatını (0..boyut-1) 0..32767 aralığına çevirir. */
    private fun px(a: List<String>, i: Int, size: Int): Int {
        val v = int(a, i, 0 until size)
        return if (size <= 1) 0 else ((v.toLong() * 32767 + (size - 1) / 2) / (size - 1)).toInt()
    }

    private fun send(ok: Boolean) { if (!ok) throw CommandError(500, "rapor gonderilemedi") }

    private fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) { 'n' -> sb.append('\n'); 't' -> sb.append('\t'); '\\' -> sb.append('\\'); else -> { sb.append(c); i--; } }
                i += 2
            } else { sb.append(c); i++ }
        }
        return sb.toString()
    }

    companion object {
        const val HELP = "PING STATUS HELP QUIT | KEY DOWN UP RELEASEALL TYPE TYPEDELAY | MOVE MOVEN MOVEREL CLICK DCLICK " +
            "MDOWN MUP DRAG SCROLL HSCROLL SCREEN | WAIT | MACRO LIST|START|STOP|STOPALL"
    }
}
