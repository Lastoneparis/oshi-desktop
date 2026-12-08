package com.oshi.desktop.ui.components

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.event.InputEvent
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * __ENTER_SENDS_2026_12_02__ The real composer field, driven with the AWT key events a window
 * delivers (KEY_PRESSED, KEY_TYPED '\n', KEY_RELEASED), through Compose's own conversion.
 *
 * Before the fix, numpad Enter (fn+Return on a MacBook) was not matched and the text field
 * turned it into a newline: "hello" became "\nhello" and nothing was sent.
 */
class DraftFieldEnterTest {

    private class Harness(initial: String) : AutoCloseable {
        var draft = initial
        var sent = 0
        private var frame = 0L
        private val src = java.awt.Canvas()
        val scene = ImageComposeScene(400, 200, Density(1f)) {
            var d by remember { mutableStateOf(draft) }
            val fr = remember { FocusRequester() }
            // Like the real composer: sending clears the draft.
            DraftField(d, false, { d = it; draft = it }, { sent++; d = ""; draft = "" }, focusRequester = fr)
            LaunchedEffect(Unit) { fr.requestFocus() }
        }

        init { pump(5) }

        fun pump(n: Int = 3) = repeat(n) { scene.render(frame++ * 16_000_000L) }

        private fun send(id: Int, code: Int, ch: Char, loc: Int, mods: Int) {
            // `toComposeEvent` is internal to Compose; it is the exact conversion a window uses.
            val compose = Class.forName("androidx.compose.ui.input.key.KeyEvent_desktopKt")
                .getMethod("toComposeEvent", AwtKeyEvent::class.java)
                .invoke(null, AwtKeyEvent(src, id, 0L, mods, code, ch, loc))!!
            scene.sendKeyEvent(KeyEvent(compose))
        }

        fun enter(numpad: Boolean = false, mods: Int = 0) {
            val loc = if (numpad) AwtKeyEvent.KEY_LOCATION_NUMPAD else AwtKeyEvent.KEY_LOCATION_STANDARD
            send(AwtKeyEvent.KEY_PRESSED, AwtKeyEvent.VK_ENTER, '\n', loc, mods)
            send(AwtKeyEvent.KEY_TYPED, AwtKeyEvent.VK_UNDEFINED, '\n', AwtKeyEvent.KEY_LOCATION_UNKNOWN, mods)
            send(AwtKeyEvent.KEY_RELEASED, AwtKeyEvent.VK_ENTER, '\n', loc, mods)
            pump()
        }

        override fun close() = scene.close()
    }

    @Test fun enterSends() = Harness("hello").use { h ->
        h.enter()
        assertEquals(1, h.sent)
        assertEquals("", h.draft)
    }

    @Test fun numpadEnterSendsInsteadOfInsertingANewline() = Harness("hello").use { h ->
        h.enter(numpad = true)
        assertEquals(1, h.sent)
        assertEquals("", h.draft)
    }

    @Test fun cmdAndCtrlEnterSend() {
        Harness("a").use { h -> h.enter(mods = InputEvent.META_DOWN_MASK); assertEquals(1, h.sent) }
        Harness("a").use { h -> h.enter(mods = InputEvent.CTRL_DOWN_MASK); assertEquals(1, h.sent) }
    }

    @Test fun shiftEnterIsANewlineAndDoesNotSend() = Harness("hello").use { h ->
        h.enter(mods = InputEvent.SHIFT_DOWN_MASK)
        assertEquals(0, h.sent)
        assertEquals(1, h.draft.count { it == '\n' })
        assertEquals("hello", h.draft.replace("\n", ""))
    }

    @Test fun optionEnterIsANewlineAndDoesNotSend() = Harness("hello").use { h ->
        h.enter(mods = InputEvent.ALT_DOWN_MASK)
        assertEquals(0, h.sent)
        assertEquals(1, h.draft.count { it == '\n' })
    }

    @Test fun enterOnAnEmptyComposerDoesNothing() = Harness("").use { h ->
        h.enter()
        h.enter(numpad = true)
        h.enter()
        assertEquals(0, h.sent)
        assertEquals("", h.draft)
    }
}
