package com.oshi.desktop.ui.state

import com.oshi.desktop.ui.state.VoicePress.Op
import org.junit.Assert.assertEquals
import org.junit.Test

/** __N6_VOICE_PRESS_2026_12_02__ click-to-toggle and press-and-hold on the mic button. */
class VoicePressTest {
    @Test
    fun aClickStartsAndTheNextClickStops() {
        assertEquals(Op.START, VoicePress.onDown(recording = false))
        assertEquals("a short click leaves it recording", Op.NONE, VoicePress.onUp(wasRecordingAtDown = false, heldMs = 120))
        assertEquals(Op.NONE, VoicePress.onDown(recording = true))
        assertEquals(Op.STOP, VoicePress.onUp(wasRecordingAtDown = true, heldMs = 80))
    }

    @Test
    fun aHoldRecordsWhileHeldAndStopsOnRelease() {
        assertEquals(Op.START, VoicePress.onDown(recording = false))
        assertEquals(Op.STOP, VoicePress.onUp(wasRecordingAtDown = false, heldMs = VoicePress.HOLD_MS))
        assertEquals(Op.STOP, VoicePress.onUp(wasRecordingAtDown = false, heldMs = 4_000))
    }

    @Test
    fun theElapsedLabel() {
        assertEquals("0:00", VoicePress.elapsedLabel(-3))
        assertEquals("0:07", VoicePress.elapsedLabel(7_999))
        assertEquals("5:00", VoicePress.elapsedLabel(300_000))
    }
}
