package com.virtus.macroblue.hid

import java.util.concurrent.Executors

/** Klavye ve kumanda ekranından gelen tuşları sırayla, normal yazış hızında gönderir. */
class Typer(private val kb: DeviceLink, private val layout: () -> HostLayout) {
    private val ex = Executors.newSingleThreadExecutor()
    @Volatile private var gen = 0

    /** Bekleyen yazıyı at (cihaz değişti). */
    fun cancel() { gen++ }
    private fun run(f: (() -> Boolean) -> Unit) { val g = gen; ex.execute { if (g == gen) f { g == gen } } }

    /** Metni yazar; düzende karşılığı olmayan karakterler atlanır. */
    fun type(text: String) = run { ok ->
        for (c in text) if (!ok()) break else if (kb.isTv) kb.tv.type(c) else KeyNames.charStroke(c, layout())?.let { tap(it.usage, it.mods) }
    }

    fun key(usage: Int, mods: Int = 0, fromText: Boolean = false) = run {
        // TV'de yazarken Enter, seçme (Tamam) değil "gönder" olmalı.
        if (kb.isTv && usage == 0x28 && fromText) kb.tv.tap(66) else tap(usage, mods)
    }

    fun backspace(n: Int) = run { ok -> repeat(n) { if (ok()) tap(0x2A, 0) } }

    fun media(usage: Int) = run { kb.consumer(usage, true); Thread.sleep(40); kb.consumer(usage, false); Thread.sleep(20) }

    private fun tap(usage: Int, mods: Int) {
        kb.press(usage, mods)
        Thread.sleep(25)
        kb.release(usage, mods)
        Thread.sleep(15)
    }
}
