package com.oshi.desktop.ui.state

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** __N12_LIST_TYPING_2026_12_02__ the shared typing store the chat list and the thread read. */
class TypingStoreTest {
    private var now = 1_000_000L
    private val store = TypingStore { now }

    @Test
    fun aDirectPeerTypesForAboutSixSeconds() {
        store.set("alice", true)
        assertTrue(store.isTyping("alice"))
        now += TypingStore.EXPIRY_MS - 1
        assertTrue(store.isTyping("alice"))
        now += 1
        assertFalse("expired after ~6 s", store.isTyping("alice"))
        assertTrue(store.sweep())
        assertFalse("nothing left to sweep", store.sweep())
    }

    @Test
    fun aRenewedEventExtendsAndAStopClearsAtOnce() {
        store.set("alice", true)
        now += 5_000
        store.set("alice", true)
        now += 5_000
        assertTrue("renewed", store.isTyping("alice"))
        store.set("alice", false)
        assertFalse(store.isTyping("alice"))
    }

    @Test
    fun groupsListMembersButNeverMe() {
        store.set("g1", true, who = "bob")
        store.set("g1", true, who = "me")
        assertEquals(listOf("bob"), store.members("g1") { it == "me" })
        assertTrue(store.isTyping("g1") { it == "me" })
        store.set("g1", false, who = "bob")
        assertFalse("only I am typing: the row says nothing", store.isTyping("g1") { it == "me" })
        assertFalse("other chats are untouched", store.isTyping("alice"))
    }
}
