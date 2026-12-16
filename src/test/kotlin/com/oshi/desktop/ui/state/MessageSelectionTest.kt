package com.oshi.desktop.ui.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** __MULTI_SELECT_2026_12_15__ selection clicks, the copied text, and what Delete may offer. */
class MessageSelectionTest {

    private fun msg(
        id: String, fromMe: Boolean = false, who: String = "Camille", body: String = "text $id", stamp: String = "10:0$id",
        attachment: String? = null, deleted: Boolean = false, notice: Boolean = false,
    ) = MessageRow(
        id = id, fromMe = fromMe, who = if (fromMe) "me" else who, body = body, attachment = attachment, stamp = stamp,
        status = null, failed = false, edited = false, deleted = deleted, reactions = "",
        advancedPrivacy = if (notice) AdvancedPrivacyNoticeRow(true, "Camille") else null,
    )

    private val labels = object : MessageSelection.Labels {
        override val you = "You"
        override val unknownSender = "?"
        override fun placeholder(row: MessageRow) = if (row.attachment != null) "Photo" else ""
    }

    private val order = listOf("1", "2", "3", "4", "5")

    @Test fun `Select starts the mode on that message and anchors it`() {
        val s = MessageSelection.start("2")
        assertTrue(s.active)
        assertEquals(setOf("2"), s.ids)
        assertEquals("2", s.anchor)
    }

    @Test fun `a click toggles one row, and deselecting the last one leaves the mode`() {
        val s = MessageSelection.start("2").click("4", shift = false, order = order)
        assertEquals(setOf("2", "4"), s.ids)
        val back = s.click("4", false, order).click("2", false, order)
        assertFalse(back.active)
    }

    @Test fun `Shift-click selects the whole range from the anchor, in either direction`() {
        val down = MessageSelection.start("2").click("4", shift = true, order = order)
        assertEquals(setOf("2", "3", "4"), down.ids)
        val up = MessageSelection.start("4").click("1", shift = true, order = order)
        assertEquals(setOf("1", "2", "3", "4"), up.ids)
    }

    @Test fun `a range only adds, and keeps its anchor for the next Shift-click`() {
        val s = MessageSelection.start("1").click("5", false, order) // {1,5}, anchor 5
            .click("3", shift = true, order = order)                  // + 3..5
        assertEquals(setOf("1", "3", "4", "5"), s.ids)
        assertEquals("5", s.anchor)
    }

    @Test fun `Shift-click with no usable anchor is a plain toggle`() {
        val s = MessageSelection(setOf("2"), anchor = "gone").click("4", shift = true, order = order)
        assertEquals(setOf("2", "4"), s.ids)
    }

    @Test fun `rows that left the thread drop out of the selection`() {
        val s = MessageSelection(setOf("1", "2", "3"), anchor = "3").retain(listOf("1", "2"))
        assertEquals(setOf("1", "2"), s.ids)
        assertEquals(null, s.anchor)
    }

    @Test fun `one message copies as its text alone`() {
        val rows = listOf(msg("1"), msg("2"))
        assertEquals("text 2", MessageSelection.copyText(rows, setOf("2"), labels))
    }

    @Test fun `several messages copy in thread order with time and sender, whatever the click order`() {
        val rows = listOf(msg("1"), msg("2", fromMe = true), msg("3", who = "Inès"))
        val text = MessageSelection.copyText(rows, linkedSetOf("3", "1", "2"), labels)
        assertEquals("[10:01] Camille: text 1\n[10:02] You: text 2\n[10:03] Inès: text 3", text)
    }

    @Test fun `media without a caption copies its placeholder, with a caption copies the caption`() {
        val rows = listOf(
            msg("1", body = "", attachment = "image:/tmp/a.jpg"),
            msg("2", body = "the van", attachment = "image:/tmp/b.jpg"),
        )
        assertEquals("[10:01] Camille: Photo\n[10:02] Camille: the van", MessageSelection.copyText(rows, setOf("1", "2"), labels))
        assertEquals("Photo", MessageSelection.copyText(rows, setOf("1"), labels))
    }

    @Test fun `deleted rows and privacy notices are never selectable nor copied`() {
        val rows = listOf(msg("1"), msg("2", deleted = true), msg("3", notice = true))
        assertFalse(MessageSelection.selectable(rows[1]))
        assertFalse(MessageSelection.selectable(rows[2]))
        assertEquals("text 1", MessageSelection.copyText(rows, setOf("1", "2", "3"), labels))
    }

    @Test fun `delete for everyone only when every selected row allows it`() {
        val rows = listOf(msg("1", fromMe = true), msg("2", fromMe = true), msg("3"))
        val own: (MessageRow) -> Boolean = { it.fromMe }
        val mine = MessageSelection.deleteChoice(rows, setOf("1", "2"), own) { true }
        assertTrue(mine.forEveryone); assertTrue(mine.forMe); assertEquals(listOf("1", "2"), mine.ids)
        val mixed = MessageSelection.deleteChoice(rows, setOf("1", "3"), own) { true }
        assertFalse(mixed.forEveryone); assertTrue(mixed.forMe); assertTrue(mixed.possible)
    }

    @Test fun `delete ids come out in thread order and skip unselectable rows`() {
        val rows = listOf(msg("1"), msg("2", deleted = true), msg("3"))
        val c = MessageSelection.deleteChoice(rows, linkedSetOf("3", "2", "1"), { false }) { true }
        assertEquals(listOf("1", "3"), c.ids)
        assertFalse(MessageSelection.deleteChoice(rows, setOf("2"), { true }) { true }.possible)
    }
}
