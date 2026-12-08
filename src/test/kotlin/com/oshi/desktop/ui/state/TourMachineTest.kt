package com.oshi.desktop.ui.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** __INTERACTIVE_TOUR_DESKTOP_2026_12_04__ The "Show me" state machine: how a lesson moves. */
class TourMachineTest {

    private fun start(l: Lesson, merged: Boolean = true) = TourMachine.start(l, merged, now = 0L)
    private fun vis(vararg t: TourTarget) = t.toSet()

    @Test fun `every lesson starts with a control, ends with a finish card, and both layouts differ only for groups`() {
        for (merged in listOf(true, false)) for (l in TourLessons.order) {
            val steps = TourLessons.steps(l, merged)
            assertTrue("$l starts on a control", steps.first().target != null)
            assertEquals("$l ends on FINISH", StepKind.FINISH, steps.last().kind)
            assertTrue("$l has one finish", steps.dropLast(1).none { it.kind == StepKind.FINISH })
        }
        for (l in TourLessons.order - Lesson.CREATE_GROUP) assertEquals(TourLessons.steps(l, true), TourLessons.steps(l, false))
        assertEquals(TourTarget.NEW_BUTTON, TourLessons.steps(Lesson.CREATE_GROUP, true)[0].target)
        assertEquals(TourTarget.NEW_MENU_GROUP, TourLessons.steps(Lesson.CREATE_GROUP, true)[1].target)
        assertTrue("menu row: tooltip beside", TourLessons.steps(Lesson.CREATE_GROUP, true)[1].beside)
        assertEquals(TourTarget.TAB_GROUPS, TourLessons.steps(Lesson.CREATE_GROUP, false)[0].target)
        // Share a contact is 1:1 only on the desktop: it opens a DIRECT chat.
        assertEquals(TourTarget.CHAT_ROW_DIRECT, TourLessons.steps(Lesson.SHARE_CONTACT, true)[0].target)
    }

    @Test fun `no step ever sends or creates anything - only the price helper types, and only into the box`() {
        for (merged in listOf(true, false)) for (l in TourLessons.order) for (s in TourLessons.steps(l, merged)) {
            if (s.insertTicker) assertEquals(TourTarget.COMPOSER_FIELD, s.target)
        }
        assertEquals("@BTC", TourComposer.insert("", "@BTC"))
        assertEquals("hello @BTC", TourComposer.insert("hello", "@BTC"))
        assertEquals("hello @BTC", TourComposer.insert("hello ", "@BTC"))
        assertEquals("a\n@BTC", TourComposer.insert("a\n", "@BTC"))
    }

    @Test fun `seeking until the control appears, then showing`() {
        var s = start(Lesson.ADD_SOMEONE)
        s = TourMachine.update(s, emptySet(), 100)
        assertEquals(TourPhase.SEEKING, s.phase)
        assertNull(s.shownTarget)
        s = TourMachine.update(s, vis(TourTarget.DEST_NEW, TourTarget.CHAT_LIST), 200)
        assertEquals(TourPhase.SHOWING, s.phase)
        assertEquals(TourTarget.DEST_NEW, s.shownTarget)
    }

    @Test fun `a click step advances when the next control appears - the person did it`() {
        var s = start(Lesson.ADD_SOMEONE)
        s = TourMachine.update(s, vis(TourTarget.DEST_NEW), 100)
        // The New pane opened: its paste field is on screen (the strip still is too).
        s = TourMachine.update(s, vis(TourTarget.DEST_NEW, TourTarget.NEW_PASTE, TourTarget.NEW_SCAN, TourTarget.NEW_SHARE), 300)
        assertEquals(1, s.index)
        assertEquals(TourPhase.SHOWING, s.phase)
        assertEquals(TourTarget.NEW_PASTE, s.shownTarget)
    }

    @Test fun `an info step waits for Next, and Next walks to the finish card, which completes the lesson`() {
        var s = start(Lesson.ADD_SOMEONE)
        val newPane = vis(TourTarget.DEST_NEW, TourTarget.NEW_PASTE, TourTarget.NEW_SCAN, TourTarget.NEW_SHARE)
        s = TourMachine.update(s, newPane, 100)
        assertEquals(1, s.index)
        s = TourMachine.update(s, newPane, 5_000)
        assertEquals("info steps never advance by themselves", 1, s.index)
        s = TourMachine.next(s, 5_100); s = TourMachine.update(s, newPane, 5_200)
        assertEquals(TourTarget.NEW_SCAN, s.shownTarget)
        s = TourMachine.next(s, 5_300); s = TourMachine.update(s, newPane, 5_400)
        assertEquals(TourTarget.NEW_SHARE, s.shownTarget)
        s = TourMachine.next(s, 5_500)
        assertEquals(TourPhase.FINISHED, s.phase)
        assertFalse(s.completed)
        s = TourMachine.next(s, 5_600)
        assertEquals(TourPhase.CLOSED, s.phase)
        assertTrue(s.completed)
        assertFalse(s.active)
    }

    @Test fun `going back to another destination follows the person back`() {
        var s = start(Lesson.ADD_SOMEONE)
        s = TourMachine.update(s, vis(TourTarget.DEST_NEW, TourTarget.NEW_PASTE), 100)
        assertEquals(1, s.index)
        // Back on Messages: only the strip is there.
        s = TourMachine.update(s, vis(TourTarget.DEST_NEW, TourTarget.CHAT_LIST), 300)
        assertEquals("not before the debounce", 1, s.index)
        s = TourMachine.update(s, vis(TourTarget.DEST_NEW, TourTarget.CHAT_LIST), 100 + TourMachine.BACK_AFTER_MS)
        assertEquals(0, s.index)
        assertEquals(TourPhase.SHOWING, s.phase)
    }

    @Test fun `the AI lesson passes over Add a model when a model is already set up`() {
        var s = start(Lesson.USE_AI)
        s = TourMachine.update(s, vis(TourTarget.DEST_AI), 100)
        // The AI pane with a ready model: no setup card, the question box is there.
        s = TourMachine.update(s, vis(TourTarget.DEST_AI, TourTarget.AI_INPUT), 300)
        assertEquals(TourTarget.AI_INPUT, s.shownTarget)
        // Without a model: setup shows; then Next, and the missing question box is skipped after a grace.
        var t = start(Lesson.USE_AI)
        t = TourMachine.update(t, vis(TourTarget.DEST_AI, TourTarget.AI_ADD_MODEL), 100)
        assertEquals(TourTarget.AI_ADD_MODEL, t.shownTarget)
        t = TourMachine.next(t, 200)
        t = TourMachine.update(t, vis(TourTarget.DEST_AI, TourTarget.AI_ADD_MODEL), 300)
        assertEquals(2, t.index)
        t = TourMachine.update(t, vis(TourTarget.DEST_AI, TourTarget.AI_ADD_MODEL), 200 + TourMachine.OPTIONAL_GRACE_MS)
        assertEquals(TourPhase.FINISHED, t.phase)
    }

    @Test fun `share a contact - plus, contact tile, picker, and the picker closing ends it`() {
        var s = start(Lesson.SHARE_CONTACT)
        s = TourMachine.update(s, vis(TourTarget.CHAT_LIST, TourTarget.CHAT_ROW, TourTarget.CHAT_ROW_DIRECT), 100)
        assertEquals(TourTarget.CHAT_ROW_DIRECT, s.shownTarget)
        val chat = arrayOf(TourTarget.CHAT_LIST, TourTarget.CHAT_ROW, TourTarget.CHAT_ROW_DIRECT, TourTarget.COMPOSER_FIELD)
        s = TourMachine.update(s, vis(*chat, TourTarget.COMPOSER_PLUS), 200)
        assertEquals(TourTarget.COMPOSER_PLUS, s.shownTarget)
        s = TourMachine.update(s, vis(*chat, TourTarget.COMPOSER_PLUS, TourTarget.ATTACH_CONTACT), 300)
        assertEquals(TourTarget.ATTACH_CONTACT, s.shownTarget)
        s = TourMachine.update(s, vis(*chat, TourTarget.COMPOSER_PLUS, TourTarget.CONTACT_PICKER), 400)
        assertEquals(TourTarget.CONTACT_PICKER, s.shownTarget)
        // Picked (sent by the person) or cancelled: the picker is gone.
        s = TourMachine.update(s, vis(*chat, TourTarget.COMPOSER_PLUS), 500)
        assertEquals(3, s.index)
        s = TourMachine.update(s, vis(*chat, TourTarget.COMPOSER_PLUS), 400 + TourMachine.BACK_AFTER_MS)
        assertEquals(TourPhase.FINISHED, s.phase)
    }

    @Test fun `a group chat has no plus for this lesson, and a closed panel goes back one step`() {
        var s = start(Lesson.SHARE_CONTACT)
        val chat = arrayOf(TourTarget.CHAT_LIST, TourTarget.CHAT_ROW_DIRECT, TourTarget.COMPOSER_FIELD)
        s = TourMachine.update(s, vis(*chat, TourTarget.COMPOSER_PLUS), 100)
        s = TourMachine.update(s, vis(*chat, TourTarget.COMPOSER_PLUS, TourTarget.ATTACH_CONTACT), 200)
        assertEquals(2, s.index)
        s = TourMachine.update(s, vis(*chat, TourTarget.COMPOSER_PLUS), 300)
        s = TourMachine.update(s, vis(*chat, TourTarget.COMPOSER_PLUS), 300 + TourMachine.BACK_AFTER_MS)
        assertEquals(TourTarget.COMPOSER_PLUS, s.shownTarget)
    }

    @Test fun `no chat to open - this needs a chat, not a lost tour`() {
        var s = start(Lesson.SEND_PRICE)
        s = TourMachine.update(s, vis(TourTarget.CHAT_LIST, TourTarget.DEST_NEW), 100)
        assertEquals(TourPhase.SEEKING, s.phase)
        s = TourMachine.update(s, vis(TourTarget.CHAT_LIST, TourTarget.DEST_NEW), TourMachine.NO_CHAT_AFTER_MS)
        assertEquals(TourPhase.NEEDS_CHAT, s.phase)
        s = TourMachine.update(s, vis(TourTarget.CHAT_LIST), 60_000)
        assertEquals(TourPhase.NEEDS_CHAT, s.phase)
    }

    @Test fun `eight seconds without the control - can't find it, and Show me again rewinds`() {
        var s = start(Lesson.CREATE_GROUP, merged = true)
        s = TourMachine.update(s, vis(TourTarget.NEW_BUTTON), 100)
        s = TourMachine.update(s, vis(TourTarget.NEW_BUTTON, TourTarget.NEW_MENU_GROUP), 200)
        assertEquals(1, s.index)
        s = TourMachine.update(s, emptySet(), 300)
        s = TourMachine.update(s, emptySet(), 300 + TourMachine.LOST_AFTER_MS)
        assertEquals(TourPhase.LOST, s.phase)
        s = TourMachine.restart(s, 9_000)
        assertEquals(0, s.index)
        assertEquals(TourPhase.SEEKING, s.phase)
    }

    @Test fun `create group - the card's controls, optional members, and Create closing the card finishes`() {
        var s = start(Lesson.CREATE_GROUP, merged = false)
        s = TourMachine.update(s, vis(TourTarget.TAB_GROUPS, TourTarget.CHAT_LIST), 100)
        val card = arrayOf(TourTarget.TAB_GROUPS, TourTarget.GROUP_NAME, TourTarget.GROUP_MEMBERS, TourTarget.GROUP_CREATE)
        s = TourMachine.update(s, vis(*card), 200)
        assertEquals(TourTarget.GROUP_NAME, s.shownTarget)
        s = TourMachine.next(s, 300); s = TourMachine.update(s, vis(*card), 310)
        assertEquals(TourTarget.GROUP_MEMBERS, s.shownTarget)
        s = TourMachine.next(s, 400); s = TourMachine.update(s, vis(*card), 410)
        assertEquals(TourTarget.GROUP_CREATE, s.shownTarget)
        // No contacts: no members list and no Create button — both are skipped.
        var t = start(Lesson.CREATE_GROUP, merged = false)
        t = TourMachine.update(t, vis(TourTarget.TAB_GROUPS, TourTarget.GROUP_NAME), 100)
        t = TourMachine.next(t, 200)
        t = TourMachine.update(t, vis(TourTarget.TAB_GROUPS, TourTarget.GROUP_NAME), 200 + TourMachine.OPTIONAL_GRACE_MS)
        t = TourMachine.update(t, vis(TourTarget.TAB_GROUPS, TourTarget.GROUP_NAME), 200 + 2 * TourMachine.OPTIONAL_GRACE_MS + 1)
        assertEquals(TourPhase.FINISHED, t.phase)
    }

    @Test fun `Enter is Next only on an information step that is not a text field`() {
        var s = start(Lesson.ADD_SOMEONE)
        assertFalse(TourMachine.enterIsNext(s))
        s = TourMachine.update(s, vis(TourTarget.DEST_NEW), 10)
        assertFalse("a click step", TourMachine.enterIsNext(s))
        s = TourMachine.update(s, vis(TourTarget.DEST_NEW, TourTarget.NEW_PASTE, TourTarget.NEW_SCAN), 20)
        assertFalse("the paste field: Enter is the field's", TourMachine.enterIsNext(s))
        s = TourMachine.next(s, 30); s = TourMachine.update(s, vis(TourTarget.DEST_NEW, TourTarget.NEW_PASTE, TourTarget.NEW_SCAN), 40)
        assertTrue(TourMachine.enterIsNext(s))
        assertFalse(TourMachine.enterIsNext(null))
        // The price lesson's steps sit on the message box: Enter sends there, the person's choice.
        for (st in TourLessons.steps(Lesson.SEND_PRICE, true).filter { it.target == TourTarget.COMPOSER_FIELD }) assertTrue(st.typing)
    }

    @Test fun `closing ends the lesson without completing it, and the counter counts pointing steps`() {
        val s = start(Lesson.SEND_PRICE)
        assertEquals(3, s.countable)
        val c = TourMachine.close(s)
        assertFalse(c.active)
        assertFalse(c.completed)
        assertEquals(c, TourMachine.update(c, vis(TourTarget.CHAT_ROW), 1_000))
    }
}
