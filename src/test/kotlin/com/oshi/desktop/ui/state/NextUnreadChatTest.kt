package com.oshi.desktop.ui.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** __NEXT_UNREAD_CHAT_2026_12_02__ Which chat the pill names, and when the wheel opens it. */
class NextUnreadChatTest {

    private fun row(id: String, unread: Int = 0, kind: ConversationKind = ConversationKind.DIRECT, muted: Boolean = false) =
        ConversationRow(
            id = id, label = id.uppercase(), kind = kind, messageCount = 1, lastActivityMs = 0L,
            lastActivity = "", preview = "", unread = unread, muted = muted,
        )

    @Test fun `the first unread row after the open one, in list order`() {
        val rows = listOf(row("a", 2), row("b"), row("c"), row("d", 1), row("e", 5))
        assertEquals("d", NextUnreadChat.pick(rows, "b", merged = true)?.id)
    }

    @Test fun `wraps round to the top when nothing below is unread`() {
        val rows = listOf(row("a", 2), row("b"), row("c"), row("d"))
        assertEquals("a", NextUnreadChat.pick(rows, "c", merged = true)?.id)
    }

    @Test fun `the open conversation never names itself, even when it still counts unread`() {
        val rows = listOf(row("a"), row("b", 3), row("c"))
        assertNull(NextUnreadChat.pick(rows, "b", merged = true))
    }

    @Test fun `muted conversations are skipped`() {
        val rows = listOf(row("a"), row("b", 4, muted = true), row("c", 1))
        assertEquals("c", NextUnreadChat.pick(rows, "a", merged = true)?.id)
        assertNull(NextUnreadChat.pick(listOf(row("a"), row("b", 4, muted = true)), "a", merged = true))
    }

    @Test fun `nothing unread means nothing to offer`() {
        assertNull(NextUnreadChat.pick(listOf(row("a"), row("b"), row("c")), "a", merged = true))
        assertNull(NextUnreadChat.pick(emptyList(), null, merged = true))
    }

    @Test fun `with no open conversation the first unread row from the top`() {
        val rows = listOf(row("a"), row("b", 1), row("c", 1))
        assertEquals("b", NextUnreadChat.pick(rows, null, merged = false)?.id)
        assertEquals("b", NextUnreadChat.pick(rows, "gone", merged = false)?.id)
    }

    @Test fun `two-half sidebar - a group leads to a group, a 1-1 to a 1-1`() {
        val rows = listOf(
            row("dm1"), row("g1", kind = ConversationKind.GROUP), row("dm2", 2),
            row("g2", 3, kind = ConversationKind.GROUP), row("bot", 1, kind = ConversationKind.BOT),
        )
        assertEquals("g2", NextUnreadChat.pick(rows, "g1", merged = false)?.id)
        assertEquals("dm2", NextUnreadChat.pick(rows, "dm1", merged = false)?.id)
        // Bots and radio threads sit in the Messages half, as the sidebar draws them.
        assertEquals("bot", NextUnreadChat.pick(rows, "dm2", merged = false)?.id)
        // Merged: everything is one list.
        assertEquals("dm2", NextUnreadChat.pick(rows, "g1", merged = true)?.id)
    }

    @Test fun `pinned order is respected because the published order is used as is`() {
        // The model publishes pinned rows first; a pinned unread row near the top is "after"
        // nothing, so it is reached by wrapping.
        val rows = listOf(row("pinned", 1), row("x"), row("y", 1))
        assertEquals("y", NextUnreadChat.pick(rows, "x", merged = true)?.id)
        assertEquals("pinned", NextUnreadChat.pick(rows, "y", merged = true)?.id)
    }

    @Test fun `qualifies is unread, unmuted and not open`() {
        assertTrue(NextUnreadChat.qualifies(row("a", 1), "b"))
        assertFalse(NextUnreadChat.qualifies(row("a", 1), "a"))
        assertFalse(NextUnreadChat.qualifies(row("a", 0), "b"))
        assertFalse(NextUnreadChat.qualifies(row("a", 1, muted = true), "b"))
    }
}

class OverscrollAdvanceTest {

    private fun a() = OverscrollAdvance(threshold = 6f, gestureGapMs = 180, releaseMs = 350)

    @Test fun `a deliberate scroll at the end fills the bar, and the pause after it opens the next chat`() {
        val o = a()
        var t = 1_000L
        repeat(6) { o.onScroll(1f, atEnd = true, nowMs = t); t += 60 }
        assertTrue(o.armed)
        assertEquals(OverscrollAdvance.Idle.WAIT, o.onIdle(t - 60 + 100))
        assertEquals(OverscrollAdvance.Idle.ADVANCE, o.onIdle(t - 60 + 400))
        assertEquals(0f, o.progress, 0f)
    }

    @Test fun `the fling that reaches the end never carries on into the next chat`() {
        val o = a()
        var t = 0L
        // Ten quick notches: the list scrolls for the first four, then sits at the end.
        repeat(10) { i -> o.onScroll(1f, atEnd = i >= 4, nowMs = t); t += 40 }
        assertEquals(0f, o.progress, 0f)
        assertEquals(OverscrollAdvance.Idle.RESET, o.onIdle(t + 500))
        // After a pause, a NEW gesture at the end counts.
        t += 600
        repeat(3) { o.onScroll(1f, atEnd = true, nowMs = t); t += 40 }
        assertEquals(0.5f, o.progress, 0.0001f)
    }

    @Test fun `trackpad inertia is one gesture - small fractions keep it alive`() {
        val o = a()
        var t = 0L
        o.onScroll(2f, atEnd = false, nowMs = t)
        // Inertia at the end: many tiny deltas 16 ms apart, never a gap.
        repeat(100) { t += 16; o.onScroll(0.3f, atEnd = true, nowMs = t) }
        assertEquals(0f, o.progress, 0f)
    }

    @Test fun `not enough scroll fades back`() {
        val o = a()
        o.onScroll(1f, atEnd = true, nowMs = 0)
        o.onScroll(1f, atEnd = true, nowMs = 50)
        assertTrue(o.progress > 0f)
        assertEquals(OverscrollAdvance.Idle.WAIT, o.onIdle(200))
        assertEquals(OverscrollAdvance.Idle.RESET, o.onIdle(500))
        assertEquals(0f, o.progress, 0f)
    }

    @Test fun `scrolling back up drains the bar, and leaving the end empties it`() {
        val o = a()
        repeat(4) { o.onScroll(1f, atEnd = true, nowMs = it * 50L) }
        o.onScroll(-2f, atEnd = true, nowMs = 250)
        assertEquals(2f / 6f, o.progress, 0.0001f)
        o.onScroll(1f, atEnd = false, nowMs = 300)
        assertEquals(0f, o.progress, 0f)
    }

    @Test fun `progress is clamped and a reset clears it`() {
        val o = a()
        o.onScroll(50f, atEnd = true, nowMs = 0)
        assertEquals(1f, o.progress, 0f)
        o.reset()
        assertFalse(o.armed)
    }
}
