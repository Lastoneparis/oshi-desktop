package com.oshi.desktop.ui.state

/**
 * __NEXT_UNREAD_CHAT_2026_12_02__ Telegram's "keep scrolling past the newest message to land
 * in the next unread chat", on a computer: the mouse wheel / trackpad instead of a pull.
 *
 * Which conversation is "next" is decided here, free of Compose, so the rule is tested
 * (`NextUnreadChatTest`) and is the same for the pill, its click, the menu item and the
 * Alt+Shift+↓ chord. It follows the phones' rule (Android `NextUnreadChat`):
 *
 *  - the order is the sidebar's own order — [ChatShellModel] publishes `conversations`
 *    already arranged (pinned first, then newest activity first), so nothing is re-sorted;
 *  - with the two-half sidebar (`Messages | Groups`, i.e. not merged) the candidates are the
 *    current half's only — a group leads to a group, a 1:1 (or bot / radio thread) to one of
 *    those — exactly as the sidebar groups them ([sameHalf]); merged, everything;
 *  - "next" = the first row AFTER the current one with unread messages, wrapping round to the
 *    top; the open conversation itself never qualifies;
 *  - muted conversations are skipped: they are the ones the user said can wait. (The desktop
 *    has no archived chats in its list, so there is nothing else to leave out.)
 *  - nothing unread → null, and the pill, the gesture and the chord are all off.
 */
object NextUnreadChat {

    /**
     * @param rows the published conversation list, in sidebar order.
     * @param currentId the conversation on screen, or null when none is open.
     * @param merged whether the sidebar is the merged list (Settings › Appearance).
     */
    fun pick(rows: List<ConversationRow>, currentId: String?, merged: Boolean): ConversationRow? {
        val current = currentId?.let { id -> rows.firstOrNull { it.id == id } }
        val candidates = if (merged || current == null) rows else rows.filter { sameHalf(it, current) }
        if (candidates.isEmpty()) return null
        val at = current?.let { c -> candidates.indexOfFirst { it.id == c.id } } ?: -1
        // Rows after the current one, then the ones before it (wrap round).
        val ordered = if (at < 0) candidates else candidates.drop(at + 1) + candidates.take(at)
        return ordered.firstOrNull { qualifies(it, currentId) }
    }

    /** Unread, not muted, not the open one. */
    fun qualifies(row: ConversationRow, currentId: String?): Boolean =
        row.id != currentId && row.unread > 0 && !row.muted

    /** Same `Messages | Groups` half as `ConversationFilter.ofKind` draws them. */
    fun sameHalf(a: ConversationRow, b: ConversationRow): Boolean =
        (a.kind == ConversationKind.GROUP) == (b.kind == ConversationKind.GROUP)
}

/**
 * __NEXT_UNREAD_CHAT_2026_12_02__ The overscroll that opens the next chat, as a small state
 * machine fed with wheel/trackpad deltas and wall-clock times (no Compose, so it is tested
 * with made-up timelines in `OverscrollAdvanceTest`).
 *
 * A desktop has no "pull and release", so the two phone ideas are mapped like this:
 *
 *  - **Pull** = scrolling DOWN while the list is already at its newest message. The deltas
 *    accumulate into [progress] (0 → 1 over [threshold] wheel units; scrolling back up
 *    drains it).
 *  - **Release** = the wheel going quiet. Once [progress] is full, the switch happens
 *    [releaseMs] after the last event — never in the middle of a gesture.
 *
 * **A single fling never jumps.** Wheel / trackpad events closer together than [gestureGapMs]
 * are ONE gesture, and a gesture only counts if the list was already at the end when it
 * STARTED. So the spin (or the trackpad's inertia) that carries the reader down to the newest
 * message can never also carry them into the next chat: they have to stop, then scroll again.
 * A gesture that does not fill the bar fades back to zero after [releaseMs].
 */
class OverscrollAdvance(
    val threshold: Float = DEFAULT_THRESHOLD,
    val gestureGapMs: Long = DEFAULT_GESTURE_GAP_MS,
    val releaseMs: Long = DEFAULT_RELEASE_MS,
) {
    private var accumulated = 0f
    private var lastEventMs = Long.MIN_VALUE
    private var gestureStartedAtEnd = false

    /** 0 (nothing) → 1 (armed: the next quiet moment opens the next chat). */
    val progress: Float get() = (accumulated / threshold).coerceIn(0f, 1f)

    val armed: Boolean get() = progress >= 1f

    /**
     * One wheel / trackpad event. [deltaY] > 0 is scrolling DOWN (towards newer messages),
     * as Compose reports `scrollDelta.y`; [atEnd] = the list cannot scroll any further down.
     */
    fun onScroll(deltaY: Float, atEnd: Boolean, nowMs: Long) {
        val newGesture = lastEventMs == Long.MIN_VALUE || nowMs - lastEventMs > gestureGapMs
        if (newGesture) gestureStartedAtEnd = atEnd
        lastEventMs = nowMs
        when {
            deltaY < 0f -> {
                // Scrolling back up: drain, and the next downward run must start a fresh gesture
                // at the end to count again.
                accumulated = (accumulated + deltaY).coerceAtLeast(0f)
                if (!atEnd || accumulated == 0f) gestureStartedAtEnd = false
            }
            !atEnd -> { accumulated = 0f; gestureStartedAtEnd = false }
            gestureStartedAtEnd && deltaY > 0f -> accumulated += deltaY
        }
    }

    enum class Idle { WAIT, ADVANCE, RESET }

    /**
     * Ask, at [nowMs], what the quiet since the last event means: [Idle.ADVANCE] (armed and
     * quiet for [releaseMs] — open the next chat; the state is cleared), [Idle.RESET] (quiet
     * but not armed — the bar empties), or [Idle.WAIT] (not quiet long enough yet).
     */
    fun onIdle(nowMs: Long): Idle {
        if (accumulated == 0f) return Idle.RESET
        if (lastEventMs != Long.MIN_VALUE && nowMs - lastEventMs < releaseMs) return Idle.WAIT
        val advance = armed
        reset()
        return if (advance) Idle.ADVANCE else Idle.RESET
    }

    fun reset() {
        accumulated = 0f
        gestureStartedAtEnd = false
    }

    companion object {
        /**
         * Wheel units to fill the bar. A mouse notch is 1.0; a macOS trackpad reports small
         * fractions (Compose scrolls ~10 dp per unit there), so 6 is six notches or a short,
         * deliberate two-finger swipe.
         */
        const val DEFAULT_THRESHOLD = 6f
        const val DEFAULT_GESTURE_GAP_MS = 180L
        const val DEFAULT_RELEASE_MS = 350L
    }
}
