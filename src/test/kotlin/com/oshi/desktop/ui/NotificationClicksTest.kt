package com.oshi.desktop.ui

import com.oshi.desktop.ui.NotificationClicks.Action
import com.oshi.desktop.ui.NotificationClicks.Target
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** __N5_NOTIFICATION_CLICK_2026_12_02__ what a click on a call / missed-call notification opens. */
class NotificationClicksTest {
    @After fun reset() = NotificationClicks.clear()

    @Test
    fun aRingingCallClickShowsTheCallScreen() {
        NotificationClicks.posted(Target.Call("alice"), nowMs = 1_000)
        val t = NotificationClicks.take(nowMs = 2_000)!!
        assertEquals(Action.ShowCall, NotificationClicks.resolve(t, activeCallPeer = "ALICE"))
    }

    @Test
    fun aCallThatEndedMeanwhileOpensTheCallersChat() {
        assertEquals(Action.OpenChat("alice"), NotificationClicks.resolve(Target.Call("alice"), activeCallPeer = null))
        assertEquals(Action.OpenChat("alice"), NotificationClicks.resolve(Target.Call("alice"), activeCallPeer = "bob"))
    }

    @Test
    fun aMissedCallOpensTheChat() {
        assertEquals(Action.OpenChat("alice"), NotificationClicks.resolve(Target.Chat("alice"), activeCallPeer = null))
    }

    @Test
    fun theTargetIsConsumedOnceAndExpires() {
        NotificationClicks.posted(Target.Chat("alice"), nowMs = 0)
        assertEquals(Target.Chat("alice"), NotificationClicks.take(nowMs = 10))
        assertNull("a second activation does not replay it", NotificationClicks.take(nowMs = 20))
        NotificationClicks.posted(Target.Chat("bob"), nowMs = 0)
        assertNull("stale after FRESH_MS", NotificationClicks.take(nowMs = NotificationClicks.FRESH_MS + 1))
    }

    @Test
    fun theNewestNotificationWins() {
        NotificationClicks.posted(Target.Chat("alice"), nowMs = 0)
        NotificationClicks.posted(Target.Call("bob"), nowMs = 5)
        assertEquals(Target.Call("bob"), NotificationClicks.take(nowMs = 10))
    }
}
