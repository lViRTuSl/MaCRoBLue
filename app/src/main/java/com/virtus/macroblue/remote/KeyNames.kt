package com.virtus.macroblue.remote

import com.virtus.macroblue.hid.HostLayout
import com.virtus.macroblue.hid.Mod

/** Tuş + değiştirici birleşimi (HID usage kodu ve değiştirici maskesi). */
data class Stroke(val usage: Int, val mods: Int = 0)

/**
 * Komut protokolündeki tuş adlarını ve yazılacak karakterleri HID koduna çevirir.
 * Tuş adları fiziksel ABD (US) konumlarını anlatır; tek karakterler ise seçili bilgisayar düzenine göre çözülür.
 */
object KeyNames {
    val modifiers: Map<String, Int> = mapOf(
        "CTRL" to Mod.LCTRL, "LCTRL" to Mod.LCTRL, "CONTROL" to Mod.LCTRL, "RCTRL" to Mod.RCTRL,
        "SHIFT" to Mod.LSHIFT, "LSHIFT" to Mod.LSHIFT, "RSHIFT" to Mod.RSHIFT,
        "ALT" to Mod.LALT, "LALT" to Mod.LALT, "RALT" to Mod.RALT, "ALTGR" to Mod.RALT,
        "WIN" to Mod.LGUI, "LWIN" to Mod.LGUI, "GUI" to Mod.LGUI, "META" to Mod.LGUI, "CMD" to Mod.LGUI,
        "SUPER" to Mod.LGUI, "RWIN" to Mod.RGUI,
    )

    val keys: Map<String, Int> = buildMap {
        ('A'..'Z').forEachIndexed { i, c -> put(c.toString(), 0x04 + i) }
        (1..9).forEach { put(it.toString(), 0x1D + it) }
        put("0", 0x27)
        (1..12).forEach { put("F$it", 0x39 + it) }
        (13..24).forEach { put("F$it", 0x68 + it - 13) }
        listOf("ENTER", "RETURN").forEach { put(it, 0x28) }
        listOf("ESC", "ESCAPE").forEach { put(it, 0x29) }
        listOf("BACKSPACE", "BKSP").forEach { put(it, 0x2A) }
        put("TAB", 0x2B); put("SPACE", 0x2C)
        put("MINUS", 0x2D); put("EQUAL", 0x2E); put("LBRACKET", 0x2F); put("RBRACKET", 0x30)
        put("BACKSLASH", 0x31); put("SEMICOLON", 0x33); put("QUOTE", 0x34); put("GRAVE", 0x35)
        put("COMMA", 0x36); listOf("PERIOD", "DOT").forEach { put(it, 0x37) }; put("SLASH", 0x38)
        put("NONUSBACKSLASH", 0x64); put("CAPSLOCK", 0x39)
        listOf("PRINTSCREEN", "PRTSC").forEach { put(it, 0x46) }
        put("SCROLLLOCK", 0x47); put("PAUSE", 0x48)
        listOf("INSERT", "INS").forEach { put(it, 0x49) }
        put("HOME", 0x4A); listOf("PAGEUP", "PGUP").forEach { put(it, 0x4B) }
        listOf("DELETE", "DEL").forEach { put(it, 0x4C) }
        put("END", 0x4D); listOf("PAGEDOWN", "PGDN").forEach { put(it, 0x4E) }
        put("RIGHT", 0x4F); put("LEFT", 0x50); put("DOWN", 0x51); put("UP", 0x52)
        put("NUMLOCK", 0x53); put("KPSLASH", 0x54); put("KPSTAR", 0x55); put("KPMINUS", 0x56)
        put("KPPLUS", 0x57); put("KPENTER", 0x58)
        (1..9).forEach { put("KP$it", 0x58 + it); put("NUM$it", 0x58 + it) }
        put("KP0", 0x62); put("NUM0", 0x62); put("KPDOT", 0x63)
        listOf("MENU", "APP", "APPLICATION").forEach { put(it, 0x65) }
    }

    /** "CTRL+SHIFT+ESC", "ALT+F4", "a", "0x2C", "SHIFT" gibi birleşimleri çözer. */
    fun parseCombo(text: String, layout: HostLayout): Stroke? {
        var mods = 0
        var usage = 0
        val parts = if (text == "+") listOf("+") else text.split('+').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        for ((i, raw) in parts.withIndex()) {
            val up = raw.uppercase(java.util.Locale.ROOT)
            val m = modifiers[up]
            if (m != null) { mods = mods or m; continue }
            if (usage != 0 || i != parts.lastIndex) return null
            usage = when {
                up.startsWith("0X") -> up.substring(2).toIntOrNull(16)?.takeIf { it in 1..0xE7 } ?: return null
                keys.containsKey(up) && raw.length > 1 -> keys.getValue(up)
                raw.length == 1 -> {
                    val c = raw[0]
                    if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9') keys.getValue(c.uppercaseChar().toString())
                    else charStroke(c, layout)?.let { mods = mods or it.mods; it.usage } ?: return null
                }
                else -> return null
            }
        }
        return Stroke(usage, mods)
    }

    /** Yazılacak bir karakterin, seçili düzende hangi tuşla basılacağı. */
    fun charStroke(c: Char, layout: HostLayout): Stroke? = when (c) {
        '\n' -> Stroke(0x28)
        '\t' -> Stroke(0x2B)
        ' ' -> Stroke(0x2C)
        else -> (if (layout == HostLayout.TR_Q) TR else US)[c]
    }

    private const val S = Mod.LSHIFT
    private const val G = Mod.RALT

    private val US: Map<Char, Stroke> = buildMap {
        ('a'..'z').forEachIndexed { i, c -> put(c, Stroke(0x04 + i)); put(c.uppercaseChar(), Stroke(0x04 + i, S)) }
        "1234567890".forEachIndexed { i, c -> put(c, Stroke(0x1E + i)) }
        "!@#$%^&*()".forEachIndexed { i, c -> put(c, Stroke(0x1E + i, S)) }
        listOf('-' to 0x2D, '=' to 0x2E, '[' to 0x2F, ']' to 0x30, '\\' to 0x31, ';' to 0x33, '\'' to 0x34,
            '`' to 0x35, ',' to 0x36, '.' to 0x37, '/' to 0x38).forEach { (c, u) -> put(c, Stroke(u)) }
        listOf('_' to 0x2D, '+' to 0x2E, '{' to 0x2F, '}' to 0x30, '|' to 0x31, ':' to 0x33, '"' to 0x34,
            '~' to 0x35, '<' to 0x36, '>' to 0x37, '?' to 0x38).forEach { (c, u) -> put(c, Stroke(u, S)) }
    }

    /** Windows "Türkçe Q" düzeni. */
    private val TR: Map<Char, Stroke> = buildMap {
        ('a'..'z').forEachIndexed { i, c -> put(c, Stroke(0x04 + i)); put(c.uppercaseChar(), Stroke(0x04 + i, S)) }
        put('i', Stroke(0x34)); put('İ', Stroke(0x34, S))
        put('ı', Stroke(0x0C)); put('I', Stroke(0x0C, S))
        listOf('ğ' to 0x2F, 'ü' to 0x30, 'ş' to 0x33, 'ö' to 0x36, 'ç' to 0x37).forEach { (c, u) ->
            put(c, Stroke(u)); put(c.uppercaseChar(), Stroke(u, S))
        }
        "1234567890".forEachIndexed { i, c -> put(c, Stroke(0x1E + i)) }
        "!'^+%&/()=".forEachIndexed { i, c -> put(c, Stroke(0x1E + i, S)) }
        put('"', Stroke(0x35)); put('é', Stroke(0x35, S))
        put('*', Stroke(0x2D)); put('?', Stroke(0x2D, S)); put('\\', Stroke(0x2D, G))
        put('-', Stroke(0x2E)); put('_', Stroke(0x2E, S)); put('|', Stroke(0x2E, G))
        put(',', Stroke(0x31)); put(';', Stroke(0x31, S)); put('`', Stroke(0x31, G))
        put('.', Stroke(0x38)); put(':', Stroke(0x38, S))
        put('<', Stroke(0x64)); put('>', Stroke(0x64, S))
        put('@', Stroke(0x14, G)); put('€', Stroke(0x08, G))
        put('£', Stroke(0x1F, G)); put('#', Stroke(0x20, G)); put('$', Stroke(0x21, G)); put('½', Stroke(0x22, G))
        put('{', Stroke(0x24, G)); put('[', Stroke(0x25, G)); put(']', Stroke(0x26, G)); put('}', Stroke(0x27, G))
        put('~', Stroke(0x30, G))
    }
}
