package com.oshi.desktop.feed

import com.oshi.desktop.ui.state.PublicFeedModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** __FEED_V2_2026_12_08__ the Discover model and the post text renderer, without a window. */
class FeedV2UiLogicTest {

    @Test
    fun `post text keeps markers inside links and words literal and finds tags and links`() {
        val r = FeedRichText.parse("**Weekly** _note_ on https://x.com/a_b_c and snake_case #BTC (www.oshi.org).")
        assertEquals("Weekly note on https://x.com/a_b_c and snake_case #BTC (www.oshi.org).", r.text)
        val kinds = r.spans.map { it.kind to r.text.substring(it.start, it.end) }
        assertTrue(kinds.contains(FeedRichText.Kind.BOLD to "Weekly"))
        assertTrue(kinds.contains(FeedRichText.Kind.ITALIC to "note"))
        assertTrue(kinds.contains(FeedRichText.Kind.LINK to "https://x.com/a_b_c"))
        assertTrue(kinds.contains(FeedRichText.Kind.LINK to "www.oshi.org"))
        assertEquals("btc", r.spans.single { it.kind == FeedRichText.Kind.TAG }.value)
        assertEquals("https://www.oshi.org", r.spans.single { it.kind == FeedRichText.Kind.LINK && it.value.contains("oshi") }.value)
        assertEquals("2*3*4", FeedRichText.parse("2*3*4").text)
    }

    private val page = """{"posts":[
        {"handle":"a","n":2,"text":"#btc up","createdAt":1795990000000,"listedAt":1795990000000,"views":5,"tags":["btc"],"commentCount":1,"channel":{"handle":"a","topics":["crypto"],"commentsEnabled":true}},
        {"handle":"b","n":1,"text":"hello","createdAt":1795980000000,"listedAt":1795980000000,"views":1,"tags":[],"commentCount":0,"channel":{"handle":"b","topics":[]}}],"next":null}"""

    private class Host(val answers: (String, String?, Boolean) -> Pair<Int, String>) : PublicFeedModel.Host {
        val sent = ArrayList<String>()
        val joined = ArrayList<String>()
        override val api = FeedApi { m, p, q, b, _, signed -> if (m == "POST") sent.add(String(b!!)); answers(p, q, signed) }
        override val store = FeedStore(FeedStore.Persistence.memory())
        override val authorId = "me"
        override fun displayName() = "Hugo\nMoriceau"
        override fun memberHandles() = setOf("b")
        override fun adminHandles() = emptySet<String>()
        override fun join(handle: String) { joined.add(handle) }
        override fun open(handle: String, n: Int?) {}
        override fun copy(text: String) {}
        override fun openUrl(url: String) {}
    }

    private fun model(h: Host) = PublicFeedModel(h, worker = { it.run() }, ui = { it() }, clock = { 1_796_000_000_000L })

    @Test
    fun `For you ranks locally, sends no interests, and hidden channels disappear`() {
        val queries = ArrayList<String?>()
        val h = Host { p, q, _ -> queries.add(q); if (p == "/v2/c-feed/tags") 200 to """{"tags":[]}""" else 200 to page }
        val m = model(h)
        m.start()
        assertTrue(m.interestsOpen)                       // first open offers the starter topics
        m.saveInterests(setOf("crypto"))
        assertEquals(listOf("a/2", "b/1"), m.posts.map { it.key })
        assertTrue(queries.none { it != null && (it.contains("crypto") || it.contains("geo")) })
        m.hideChannel("a", true)
        assertEquals(listOf("b/1"), m.posts.map { it.key })
        assertTrue(m.isMember("b")); assertFalse(m.isMember("a"))
    }

    @Test
    fun `the first comment asks once, then goes out with a clientId and the cleaned name`() {
        val h = Host { p, _, signed ->
            when {
                p.endsWith("/comments") && !signed -> 200 to """{"comments":[],"next":null,"count":0,"enabled":true}"""
                p.endsWith("/comments") -> 200 to """{"ok":true,"created":true,"comment":{"id":"c_1","text":"Nice","author":{"id":"me","name":"Hugo Moriceau"},"createdAt":1,"replyTo":null,"hidden":false}}"""
                p == "/v2/c-feed/tags" -> 200 to """{"tags":[]}"""
                else -> 200 to page
            }
        }
        val m = model(h)
        m.start(); m.skipInterests()
        val post = m.posts.first()
        m.openComments(post)
        assertTrue(m.comments.available && m.comments.enabled)
        // One number for the card and the panel: the panel's server count wins (1 → 0).
        assertEquals(0, m.comments.count)
        assertEquals(0, m.posts.first { it.key == post.key }.commentCount)
        m.comments.draft = "Nice"
        m.send()
        assertTrue(m.commentNoticeOpen)                  // one-time "Comments are public"
        assertTrue(h.sent.isEmpty())
        m.confirmCommentNotice()
        assertEquals(1, h.sent.size)
        assertTrue(h.sent[0].contains("\"name\":\"Hugo Moriceau\""))
        assertTrue(h.sent[0].startsWith("{\"clientId\":\""))
        assertEquals("c_1", m.comments.list.single().id)
        assertEquals(1, m.comments.count)
        assertEquals(1, m.posts.first { it.key == post.key }.commentCount)
        assertEquals(1, m.comments.post!!.commentCount)
        assertTrue(m.local.outbox.isEmpty())
        assertTrue(m.isMine(m.comments.list.single()))
        // A second comment does not ask again.
        m.comments.draft = "Again"; m.send()
        assertFalse(m.commentNoticeOpen)
        // Join is never automatic: it opens the join flow and learns the channel's tags.
        m.join(post)
        assertEquals(listOf("a"), h.joined)
        assertEquals(1.5 + 0.5 * 3, m.local.profile.learned["crypto"]!!, 1e-9)
    }

    @Test
    fun `a v1 server hides Trending, comments and tag chips but still shows posts`() {
        val v1 = """{"posts":[{"handle":"a","n":2,"text":"hi","createdAt":1795990000000,"views":1,"channel":{"handle":"a"}}],"next":null}"""
        val h = Host { p, _, _ -> if (p == "/v2/c-feed") 200 to v1 else 404 to """{"error":"not found"}""" }
        val m = model(h)
        m.start(); m.skipInterests()
        assertEquals(PublicFeedModel.Phase.READY, m.phase)
        assertEquals(1, m.posts.size)
        assertEquals(false, m.v2)
        assertFalse(m.commentsAvailable(m.posts.first()))
        m.openComments(m.posts.first())
        assertFalse(m.comments.available)
    }

    @Test
    fun `offline and unavailable are told apart`() {
        val off = model(Host { _, _, _ -> -1 to "IOException" }).apply { start() }
        assertEquals(PublicFeedModel.Phase.OFFLINE, off.phase)
        val gone = model(Host { _, _, _ -> 404 to """{"error":"not found"}""" }).apply { start() }
        assertEquals(PublicFeedModel.Phase.UNAVAILABLE, gone.phase)
        assertNull(gone.pending)
    }
}
