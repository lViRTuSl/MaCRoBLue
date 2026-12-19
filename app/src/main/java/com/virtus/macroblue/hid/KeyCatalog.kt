package com.virtus.macroblue.hid

/** Bilgisayardaki klavye düzeni; yalnızca tuş etiketlerini değiştirir, gönderilen kod aynıdır. */
enum class HostLayout(val title: String) { TR_Q("Türkçe Q"), US("ABD (US)") }

data class KeyDef(val usage: Int, val us: String, val tr: String = us, val group: KeyGroup) {
    fun label(layout: HostLayout) = if (layout == HostLayout.TR_Q) tr else us
}

enum class KeyGroup(val title: String) {
    LETTER("Harfler"), DIGIT("Rakamlar"), FUNCTION("F tuşları"), CONTROL("Kontrol"),
    NAV("Yön ve gezinme"), SYMBOL("Simgeler"), NUMPAD("Sayısal tuş takımı")
}

/** Değiştirici (modifier) bitleri, HID klavye raporunun ilk baytı. */
object Mod {
    const val LCTRL = 0x01
    const val LSHIFT = 0x02
    const val LALT = 0x04
    const val LGUI = 0x08
    const val RCTRL = 0x10
    const val RSHIFT = 0x20
    const val RALT = 0x40
    const val RGUI = 0x80

    val all = listOf(LCTRL to "Ctrl", LSHIFT to "Shift", LALT to "Alt", LGUI to "Win", RALT to "AltGr")

    fun label(mask: Int): String = all.filter { mask and it.first != 0 }.joinToString("+") { it.second }
}

object KeyCatalog {
    val keys: List<KeyDef> = buildList {
        // Harfler (HID 0x04..0x1D). TR-Q'da 'I' konumu ı yazar, 'İ' ise ' konumundadır.
        ('A'..'Z').forEachIndexed { i, c ->
            add(KeyDef(0x04 + i, c.toString(), if (c == 'I') "I" else c.toString(), KeyGroup.LETTER))
        }
        add(KeyDef(0x2F, "[", "Ğ", KeyGroup.LETTER))
        add(KeyDef(0x30, "]", "Ü", KeyGroup.LETTER))
        add(KeyDef(0x33, ";", "Ş", KeyGroup.LETTER))
        add(KeyDef(0x34, "'", "İ", KeyGroup.LETTER))
        add(KeyDef(0x36, ",", "Ö", KeyGroup.LETTER))
        add(KeyDef(0x37, ".", "Ç", KeyGroup.LETTER))

        (1..9).forEach { add(KeyDef(0x1D + it, it.toString(), group = KeyGroup.DIGIT)) }
        add(KeyDef(0x27, "0", group = KeyGroup.DIGIT))

        (1..12).forEach { add(KeyDef(0x39 + it, "F$it", group = KeyGroup.FUNCTION)) }
        (13..24).forEach { add(KeyDef(0x68 + it - 13, "F$it", group = KeyGroup.FUNCTION)) }

        add(KeyDef(0x2C, "Space", "Boşluk", KeyGroup.CONTROL))
        add(KeyDef(0x28, "Enter", group = KeyGroup.CONTROL))
        add(KeyDef(0x29, "Esc", group = KeyGroup.CONTROL))
        add(KeyDef(0x2B, "Tab", group = KeyGroup.CONTROL))
        add(KeyDef(0x2A, "Backspace", "Geri sil", KeyGroup.CONTROL))
        add(KeyDef(0x39, "CapsLock", group = KeyGroup.CONTROL))
        add(KeyDef(0x46, "PrtSc", group = KeyGroup.CONTROL))
        add(KeyDef(0x47, "ScrLock", group = KeyGroup.CONTROL))
        add(KeyDef(0x48, "Pause", group = KeyGroup.CONTROL))
        add(KeyDef(0x65, "Menu", "Menü", KeyGroup.CONTROL))

        add(KeyDef(0x52, "↑", group = KeyGroup.NAV))
        add(KeyDef(0x51, "↓", group = KeyGroup.NAV))
        add(KeyDef(0x50, "←", group = KeyGroup.NAV))
        add(KeyDef(0x4F, "→", group = KeyGroup.NAV))
        add(KeyDef(0x49, "Insert", group = KeyGroup.NAV))
        add(KeyDef(0x4C, "Delete", group = KeyGroup.NAV))
        add(KeyDef(0x4A, "Home", group = KeyGroup.NAV))
        add(KeyDef(0x4D, "End", group = KeyGroup.NAV))
        add(KeyDef(0x4B, "PgUp", group = KeyGroup.NAV))
        add(KeyDef(0x4E, "PgDn", group = KeyGroup.NAV))

        add(KeyDef(0x35, "`", "\"", KeyGroup.SYMBOL))
        add(KeyDef(0x2D, "-", "*", KeyGroup.SYMBOL))
        add(KeyDef(0x2E, "=", "-", KeyGroup.SYMBOL))
        add(KeyDef(0x31, "\\", ",", KeyGroup.SYMBOL))
        add(KeyDef(0x38, "/", ".", KeyGroup.SYMBOL))
        add(KeyDef(0x64, "\\ (ISO)", "<", KeyGroup.SYMBOL))

        add(KeyDef(0x53, "NumLock", group = KeyGroup.NUMPAD))
        (1..9).forEach { add(KeyDef(0x58 + it, "Num $it", group = KeyGroup.NUMPAD)) }
        add(KeyDef(0x62, "Num 0", group = KeyGroup.NUMPAD))
        add(KeyDef(0x63, "Num .", group = KeyGroup.NUMPAD))
        add(KeyDef(0x54, "Num /", group = KeyGroup.NUMPAD))
        add(KeyDef(0x55, "Num *", group = KeyGroup.NUMPAD))
        add(KeyDef(0x56, "Num -", group = KeyGroup.NUMPAD))
        add(KeyDef(0x57, "Num +", group = KeyGroup.NUMPAD))
        add(KeyDef(0x58, "Num Enter", group = KeyGroup.NUMPAD))
    }

    private val byUsage = keys.associateBy { it.usage }

    fun find(usage: Int): KeyDef? = byUsage[usage]

    fun label(usage: Int, modifiers: Int, layout: HostLayout): String {
        val key = find(usage)?.label(layout) ?: if (usage == 0) "" else "0x%02X".format(usage)
        val mod = Mod.label(modifiers)
        return when {
            mod.isEmpty() -> key
            key.isEmpty() -> mod
            else -> "$mod+$key"
        }
    }
}
