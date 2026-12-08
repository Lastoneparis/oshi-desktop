package com.oshi.desktop.ui.components

import com.oshi.desktop.ui.components.ComposerEnterKey.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposerEnterKeyTest {

    private fun d(
        isEnter: Boolean = true, down: Boolean = true,
        shift: Boolean = false, alt: Boolean = false, ctrl: Boolean = false, meta: Boolean = false,
        composing: Boolean = false, popup: Boolean = false, canSend: Boolean = true,
    ) = ComposerEnterKey.decide(isEnter, down, shift, alt, ctrl, meta, composing, popup, canSend)

    @Test fun plainEnterSends() = assertEquals(Action.SEND, d())

    @Test fun plainEnterWithNothingToSendIsSwallowedNotANewline() = assertEquals(Action.SWALLOW, d(canSend = false))

    @Test fun shiftEnterIsANewline() = assertEquals(Action.NEWLINE, d(shift = true))

    @Test fun altOptionEnterIsANewline() = assertEquals(Action.NEWLINE, d(alt = true))

    @Test fun newlineEvenWhenNothingToSend() = assertEquals(Action.NEWLINE, d(shift = true, canSend = false))

    @Test fun cmdOrCtrlEnterSends() {
        assertEquals(Action.SEND, d(meta = true))
        assertEquals(Action.SEND, d(ctrl = true))
        assertEquals(Action.SEND, d(ctrl = true, shift = true))
        assertEquals(Action.SWALLOW, d(meta = true, canSend = false))
    }

    @Test fun imeCompositionIsLeftToTheIme() {
        assertEquals(Action.PASS_THROUGH, d(composing = true))
        assertEquals(Action.PASS_THROUGH, d(composing = true, shift = true))
        assertEquals(Action.PASS_THROUGH, d(composing = true, meta = true))
    }

    @Test fun openSuggestionListKeepsPlainEnter() {
        assertEquals(Action.PASS_THROUGH, d(popup = true))
        // Shift+Enter was never routed to the list: still a newline.
        assertEquals(Action.NEWLINE, d(popup = true, shift = true))
    }

    @Test fun keyUpAndOtherKeysAreNotTouched() {
        assertEquals(Action.PASS_THROUGH, d(down = false))
        assertEquals(Action.PASS_THROUGH, d(down = false, shift = true))
        assertEquals(Action.PASS_THROUGH, d(isEnter = false))
        assertEquals(Action.PASS_THROUGH, d(isEnter = false, meta = true))
    }

    @Test fun strayLineBreakDetection() {
        assertTrue(ComposerEnterKey.isOnlyAnInsertedLineBreak("", "\n"))
        assertTrue(ComposerEnterKey.isOnlyAnInsertedLineBreak("hello", "hello\n"))
        assertTrue(ComposerEnterKey.isOnlyAnInsertedLineBreak("hello", "he\nllo"))
        assertTrue(ComposerEnterKey.isOnlyAnInsertedLineBreak("hello", "\rhello"))
        assertFalse(ComposerEnterKey.isOnlyAnInsertedLineBreak("hello", "hellox"))
        assertFalse(ComposerEnterKey.isOnlyAnInsertedLineBreak("hello", "hello\n\n"))
        assertFalse(ComposerEnterKey.isOnlyAnInsertedLineBreak("hello", "hello"))
        assertFalse(ComposerEnterKey.isOnlyAnInsertedLineBreak("hello", "hell\n"))
    }
}
