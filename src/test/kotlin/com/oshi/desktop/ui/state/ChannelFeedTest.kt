package com.oshi.desktop.ui.state

import com.oshi.desktop.group.GroupDefinition
import com.oshi.desktop.group.GroupMember
import com.oshi.desktop.group.GroupSettings
import com.oshi.desktop.group.GroupType
import com.oshi.desktop.store.FeedPreferences
import com.oshi.desktop.store.Message
import com.oshi.desktop.store.TimestampSource
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** __CHANNEL_FEED_DESKTOP_2026_12_04__ The Feed builder: which channels, which posts, in what order, page by page. */
class ChannelFeedTest {

    companion object {
        const val ME = "ME-key"
        const val ADMIN = "ADMIN-key"
        const val MEMBER = "MEMBER-key"
        const val T0 = 1_790_000_000_000L

        fun group(
            id: String,
            post: GroupSettings.PostPolicy = GroupSettings.PostPolicy.ADMINS,
            type: GroupType = GroupType.COLLABORATIVE,
            dissolved: Boolean = false,
            members: List<GroupMember> = listOf(
                GroupMember(ADMIN, joinedAtUnixMillis = T0, isAdmin = true),
                GroupMember(ME, joinedAtUnixMillis = T0),
                GroupMember(MEMBER, joinedAtUnixMillis = T0),
            ),
            evicted: List<String> = emptyList(),
        ) = GroupDefinition(
            groupId = id, name = "Channel $id", type = type, adminPublicKey = ADMIN, members = members,
            createdAtUnixMillis = T0, lastActivityUnixMillis = T0, evictedMemberKeys = evicted,
            settings = GroupSettings(postPolicy = post, dissolved = dissolved),
        )

        fun msg(
            gid: String, id: String, at: Long, seq: Long,
            from: String = ADMIN, content: String? = "post $id",
            commentOn: String? = null, deleted: Boolean = false, hidden: Boolean = false,
        ) = Message(
            id = id, conversationId = gid, senderAddress = if (from == ME) ME else from, recipientAddress = gid,
            fromMe = from == ME, content = content, sentAtMs = at, sentAtSource = TimestampSource.entries.first(),
            commentOn = commentOn, isDeletedForEveryone = deleted, hiddenLocally = hidden, localSeq = seq,
        )
    }

    @Test fun `a channel is an admins-only group we are still in`() {
        assertTrue(ChannelFeed.isChannel(group("a"), ME))
        assertTrue("the older admin_only type counts too", ChannelFeed.isChannel(group("b", post = GroupSettings.PostPolicy.EVERYONE, type = GroupType.ADMIN_ONLY), ME))
        assertFalse("everyone posts: a group, not a channel", ChannelFeed.isChannel(group("c", post = GroupSettings.PostPolicy.EVERYONE), ME))
        assertFalse("dissolved", ChannelFeed.isChannel(group("d", dissolved = true), ME))
        assertFalse("not a member", ChannelFeed.isChannel(group("e", members = listOf(GroupMember(ADMIN, joinedAtUnixMillis = T0, isAdmin = true))), ME))
        assertFalse("evicted", ChannelFeed.isChannel(group("f", evicted = listOf(ME)), ME))
    }

    @Test fun `a post is an admin's timeline row - not a comment, a deletion, a hidden row or a protocol payload`() {
        val g = group("a")
        assertTrue(ChannelFeed.isPost(msg("a", "1", T0, 1), g, ME))
        assertFalse("a member's row (demoted since, or the old type)", ChannelFeed.isPost(msg("a", "2", T0, 2, from = MEMBER), g, ME))
        assertFalse("a comment", ChannelFeed.isPost(msg("a", "3", T0, 3, commentOn = "1"), g, ME))
        assertFalse("deleted for everyone", ChannelFeed.isPost(msg("a", "4", T0, 4, deleted = true), g, ME))
        assertFalse("deleted on this computer", ChannelFeed.isPost(msg("a", "5", T0, 5, hidden = true), g, ME))
        assertFalse("silent protocol payload", ChannelFeed.isPost(msg("a", "6", T0, 6, content = com.oshi.desktop.msg.ControlPrefix.READ_RECEIPT), g, ME))
        assertFalse("nothing to show", ChannelFeed.isPost(msg("a", "7", T0, 7, content = ""), g, ME))
        // Our own post counts when WE are an admin.
        val mine = group("m", members = listOf(GroupMember(ME, joinedAtUnixMillis = T0, isAdmin = true), GroupMember(MEMBER, joinedAtUnixMillis = T0)))
        assertTrue(ChannelFeed.isPost(msg("m", "8", T0, 8, from = ME), mine, ME))
        assertFalse(ChannelFeed.isPost(msg("a", "9", T0, 9, from = ME), g, ME))
    }

    @Test fun `channels leaves out groups, muted channels and channels with no post`() {
        val groups = listOf(group("a"), group("b"), group("c", post = GroupSettings.PostPolicy.EVERYONE), group("empty"))
        val hist = mapOf(
            "a" to listOf(msg("a", "a1", T0, 1)),
            "b" to listOf(msg("b", "b1", T0, 1)),
            "c" to listOf(msg("c", "c1", T0, 1)),
            "empty" to listOf(msg("empty", "x", T0, 1, from = MEMBER)),
        )
        val ch = ChannelFeed.channels(groups, ME, muted = setOf("b")) { hist[it].orEmpty() }
        assertEquals(listOf("a"), ch.map { it.groupId })
    }

    @Test fun `posts of all channels merge newest first, ties broken stably, and pages join without gap or repeat`() {
        val groups = listOf(group("a"), group("b"), group("c"))
        val hist = mapOf(
            "a" to listOf(msg("a", "a1", T0 + 10, 1), msg("a", "a2", T0 + 30, 2), msg("a", "a3", T0 + 30, 3), msg("a", "a4", T0 + 70, 4)),
            "b" to listOf(msg("b", "b1", T0 + 20, 1), msg("b", "b2", T0 + 30, 2), msg("b", "c-comment", T0 + 31, 3, commentOn = "b2"), msg("b", "b3", T0 + 60, 4)),
            "c" to listOf(msg("c", "c1", T0 + 5, 1), msg("c", "c2", T0 + 80, 2)),
        )
        val ch = ChannelFeed.channels(groups, ME, emptySet()) { hist[it].orEmpty() }
        val all = ChannelFeed.page(ch, null, 100).map { it.message.id }
        assertEquals(listOf("c2", "a4", "b3", "a3", "a2", "b2", "b1", "a1", "c1"), all)
        // Every page size reproduces the same stream.
        for (size in 1..5) {
            val out = ArrayList<String>()
            var cursor: ChannelFeed.Cursor? = null
            while (true) {
                val p = ChannelFeed.page(ch, cursor, size)
                if (p.isEmpty()) break
                out += p.map { it.message.id }
                cursor = ChannelFeed.cursorOf(p.last())
            }
            assertEquals("page size $size", all, out)
        }
        assertTrue(ChannelFeed.page(ch, null, 0).isEmpty())
    }

    @Test fun `the newest posts of a channel with unread messages carry the dot, never our own`() {
        val mine = group("m", members = listOf(GroupMember(ME, joinedAtUnixMillis = T0, isAdmin = true), GroupMember(ADMIN, joinedAtUnixMillis = T0, isAdmin = true)))
        val hist = mapOf("m" to listOf(msg("m", "1", T0 + 1, 1), msg("m", "2", T0 + 2, 2), msg("m", "3", T0 + 3, 3, from = ME), msg("m", "4", T0 + 4, 4)))
        val ch = ChannelFeed.channels(listOf(mine), ME, emptySet()) { hist[it].orEmpty() }
        assertEquals(setOf("4"), ChannelFeed.unreadIds(ch) { 2 })
        assertEquals(setOf("2", "4"), ChannelFeed.unreadIds(ch) { 3 })
        assertEquals(setOf("1", "2", "4"), ChannelFeed.unreadIds(ch) { 99 })
        assertTrue(ChannelFeed.unreadIds(ch) { 0 }.isEmpty())
    }

    @Test fun `Mute in Feed is kept on this computer and survives a corrupt file`() {
        val f = Files.createTempDirectory("oshi-feed").toFile().resolve(FeedPreferences.FILE_NAME)
        val p = FeedPreferences(f)
        assertTrue(p.muted().isEmpty())
        p.setMuted("a", true); p.setMuted("b", true); p.setMuted("a", false)
        assertEquals(setOf("b"), FeedPreferences(f).muted())
        f.writeText("{nope")
        assertTrue(FeedPreferences(f).muted().isEmpty())
    }

    @Test fun `50 channels x 2000 posts - building, the first page and paging stay fast`() {
        val n = 50; val per = 2000
        val groups = (0 until n).map { group("g$it") }
        val hist = groups.associate { g ->
            val i = g.groupId.drop(1).toInt()
            // Interleaved times across channels, a few exact ties, one comment in ten.
            g.groupId to (0 until per).map { k ->
                msg(g.groupId, "${g.groupId}-$k", T0 + k * 1_000L + (i * 7L % 1_000L), k.toLong(),
                    commentOn = if (k % 10 == 9) "${g.groupId}-${k - 1}" else null)
            }
        }
        // Warm the JIT once, then measure (wall clock; generous bounds for a loaded CI box).
        repeat(2) { ChannelFeed.page(ChannelFeed.channels(groups, ME, emptySet()) { hist.getValue(it) }, null) }
        val t0 = System.nanoTime()
        val ch = ChannelFeed.channels(groups, ME, emptySet()) { hist.getValue(it) }
        val t1 = System.nanoTime()
        val first = ChannelFeed.page(ch, null)
        val t2 = System.nanoTime()
        assertEquals(ChannelFeed.PAGE_SIZE, first.size)
        var cursor: ChannelFeed.Cursor? = ChannelFeed.cursorOf(first.last())
        var pages = 1; var total = first.size
        var last = first.last().message.sentAtMs
        val t3 = System.nanoTime()
        while (pages < 100) {
            val p = ChannelFeed.page(ch, cursor)
            if (p.isEmpty()) break
            assertTrue(p.first().message.sentAtMs <= last)
            last = p.last().message.sentAtMs
            cursor = ChannelFeed.cursorOf(p.last()); pages++; total += p.size
        }
        val t4 = System.nanoTime()
        val buildMs = (t1 - t0) / 1e6; val firstMs = (t2 - t1) / 1e6; val perPageMs = (t4 - t3) / 1e6 / (pages - 1)
        println("ChannelFeed 50x2000: build ${"%.1f".format(buildMs)} ms, first page ${"%.2f".format(firstMs)} ms, ${pages - 1} more pages at ${"%.3f".format(perPageMs)} ms each")
        assertEquals(100 * ChannelFeed.PAGE_SIZE, total)
        assertTrue("build $buildMs ms", buildMs < 2_000)
        assertTrue("first page $firstMs ms", firstMs < 100)
        assertTrue("a page $perPageMs ms", perPageMs < 50)
        // The whole stream, paged to the end, is every post exactly once.
        val everything = ChannelFeed.page(ch, null, Int.MAX_VALUE)
        assertEquals(n * per * 9 / 10, everything.size)
        assertEquals(everything.size, everything.map { it.groupId to it.message.id }.toSet().size)
    }
}
