package com.virtus.macroblue.hid

import java.util.concurrent.Executors

/** Klavye ve kumanda ekranından gelen tuşları sırayla, normal yazış hızında gönderir. */
class Typer(private val kb: HidKeyboard, private val layout: () -> HostLayout) {
    private val ex = Executors.newSingleThreadExecutor()

    /** Metni yazar; düzende karşılığı olmayan karakterler atlanır. */
    fun type(text: String) = ex.execute {
        for (c in text) KeyNames.charStroke(c, layout())?.let { tap(it.usage, it.mods) }
    }

    fun key(usage: Int, mods: Int = 0) = ex.execute { tap(usage, mods) }

    fun backspace(n: Int) = ex.execute { repeat(n) { tap(0x2A, 0) } }

    fun media(usage: Int) = ex.execute { kb.consumer(usage, true); Thread.sleep(40); kb.consumer(usage, false); Thread.sleep(20) }

    private fun tap(usage: Int, mods: Int) {
        kb.press(usage, mods)
        Thread.sleep(25)
        kb.release(usage, mods)
        Thread.sleep(15)
    }
}
