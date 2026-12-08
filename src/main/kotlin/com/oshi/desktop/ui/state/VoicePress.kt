package com.oshi.desktop.ui.state

/**
 * __N6_VOICE_PRESS_2026_12_02__ The microphone button's two gestures, as on the phones:
 *
 *  - CLICK to toggle: a short press starts a recording, the next click stops it (to the preview).
 *  - PRESS AND HOLD (push-to-talk): a press held for [HOLD_MS] or more stops when released.
 *
 * The desktop only knew the click; holding the button (the gesture both phones teach) started a
 * recording on release of nothing — the press did nothing until the button was let go, then the
 * recording ran on with no sign of it beyond a small red square. Pure, so it is tested.
 */
object VoicePress {
    const val HOLD_MS: Long = 350L

    enum class Op { START, STOP, NONE }

    /** Pointer down. Starts at once when idle, so a hold records from the first instant. */
    fun onDown(recording: Boolean): Op = if (recording) Op.NONE else Op.START

    /**
     * Pointer up. [wasRecordingAtDown]: a recording was already running when the press began
     * (this press is the "stop" click). [heldMs]: how long the press lasted.
     */
    fun onUp(wasRecordingAtDown: Boolean, heldMs: Long): Op = when {
        wasRecordingAtDown -> Op.STOP
        heldMs >= HOLD_MS -> Op.STOP
        else -> Op.NONE
    }

    /** The elapsed label, `m:ss`. */
    fun elapsedLabel(elapsedMs: Long): String {
        val s = (elapsedMs / 1000L).coerceAtLeast(0L)
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }
}
