package com.oshi.desktop.ui.state

import com.oshi.desktop.group.GroupDefinition
import com.oshi.desktop.group.GroupSettings
import com.oshi.desktop.group.GroupType
import com.oshi.desktop.msg.ControlPrefix
import com.oshi.desktop.store.Message
import java.util.PriorityQueue

/**
 * __CHANNEL_FEED_DESKTOP_2026_12_04__ "OSHI Feed" on the desktop: one chronological stream of the
 * posts of every channel the user is in — the port of Android `ChannelFeed` (aa2b2c437) and iOS
 * `ChannelFeed` (c1b0af702).
 *
 * Built HERE, from the journals this computer already holds: no server change, no ranking, no
 * profile of what is read, and it works offline. This file is the pure half (which groups are
 * channels, which rows are posts, and the newest-first merge with its paging), so every rule is
 * unit-tested without a window (`ChannelFeedTest`).
 *
 * ============================================================ WHAT A CHANNEL IS HERE
 *
 * A group where only admins post. The desktop has two spellings of that and honours both, as
 * [com.oshi.desktop.app.OshiClient.botGroupKind] and the bot screens already do: the §2.4 setting
 * `postPolicy == admins`, and the older group type `admin_only` (whose members cannot send,
 * `OshiClient.sendGroupMessage`). A dissolved channel (§2.9) is left out; so is one we were
 * evicted from or are no longer a member of.
 *
 * ============================================================ WHAT A POST IS
 *
 * A timeline row of that channel written by someone who is an admin IN OUR COPY now: not a
 * comment (§2.12, `commentOn`), not deleted for everyone, not deleted on this computer, not a
 * silent protocol payload. A row from a member demoted since is not a post (the channel's own
 * view still shows it; the Feed is "what the admins publish").
 */
object ChannelFeed {
    const val PAGE_SIZE = 30

    /** Is [g] a channel whose posts go in [self]'s Feed? */
    fun isChannel(g: GroupDefinition, self: String): Boolean =
        !g.isDissolved && g.isMember(self) && !g.isEvicted(self) &&
            (g.type == GroupType.ADMIN_ONLY || g.effectiveSettings.postPolicy == GroupSettings.PostPolicy.ADMINS)

    /** Is [m], a row of [g]'s journal, a post? */
    fun isPost(m: Message, g: GroupDefinition, self: String): Boolean {
        if (m.commentOn != null || m.hiddenLocally || m.isDeletedForEveryone) return false
        val body = m.content
        if (body != null && ControlPrefix.kindOf(body) == ControlPrefix.Kind.SILENT) return false
        if (body.isNullOrEmpty() && m.mediaRef == null) return false
        return g.isAdmin(if (m.fromMe) self else m.senderAddress)
    }

    /** One channel's posts, OLDEST FIRST (the order the journal hands them back in). */
    class Channel(val groupId: String, val posts: List<Message>)

    /** The channels of [groups] in the Feed of [self], minus [muted]; [history] is a group's journal. */
    fun channels(
        groups: List<GroupDefinition>,
        self: String,
        muted: Set<String>,
        history: (String) -> List<Message>,
    ): List<Channel> = groups.asSequence()
        .filter { isChannel(it, self) && it.groupId !in muted }
        .map { g -> Channel(g.groupId, history(g.groupId).filter { isPost(it, g, self) }.sortedWith(JOURNAL_ORDER)) }
        .filter { it.posts.isNotEmpty() }
        .toList()

    /** The journal's order (already what `MessageStore.messages` returns; re-applied, it costs one linear pass). */
    private val JOURNAL_ORDER: Comparator<Message> = compareBy<Message>({ it.sentAtMs }, { it.localSeq }, { it.id })

    data class Entry(val groupId: String, val message: Message)

    /**
     * Where a page stopped: the last entry handed out. Total order, newest first: time, then
     * the channel id, then the journal's own append sequence (two posts of one channel with the
     * same claimed time keep their journal order).
     */
    data class Cursor(val sentAtMs: Long, val groupId: String, val seq: Long, val id: String)

    fun cursorOf(e: Entry) = Cursor(e.message.sentAtMs, e.groupId, e.message.localSeq, e.message.id)

    /** Newest first: negative when [a] comes BEFORE [b] in the Feed. */
    private fun compare(a: Cursor, b: Cursor): Int {
        if (a.sentAtMs != b.sentAtMs) return b.sentAtMs.compareTo(a.sentAtMs)
        if (a.groupId != b.groupId) return a.groupId.compareTo(b.groupId)
        if (a.seq != b.seq) return b.seq.compareTo(a.seq)
        return b.id.compareTo(a.id)
    }

    /**
     * The next [limit] entries after [after] (null = from the newest), newest first.
     *
     * A k-way merge from the END of each channel's list: one binary search per channel to find
     * where the previous page stopped, then [limit] pops of a heap the size of the channel
     * count. A page costs O(channels · log posts + limit · log channels), whatever the history
     * size — the full set is never sorted.
     */
    fun page(channels: List<Channel>, after: Cursor?, limit: Int = PAGE_SIZE): List<Entry> {
        if (limit <= 0) return emptyList()
        class Head(val ch: Channel, var i: Int) {
            val cursor: Cursor get() = Cursor(ch.posts[i].sentAtMs, ch.groupId, ch.posts[i].localSeq, ch.posts[i].id)
        }
        val heap = PriorityQueue<Head> { a, b -> compare(a.cursor, b.cursor) }
        for (ch in channels) {
            val start = if (after == null) ch.posts.lastIndex else lastBefore(ch, after)
            if (start >= 0) heap += Head(ch, start)
        }
        val out = ArrayList<Entry>(minOf(limit, 256))
        while (out.size < limit) {
            val h = heap.poll() ?: break
            out += Entry(h.ch.groupId, h.ch.posts[h.i])
            h.i--
            if (h.i >= 0) heap += h
        }
        return out
    }

    /**
     * Index of the newest post of [ch] that comes strictly AFTER [c] in Feed order (i.e. is
     * older), or -1. The list is the journal's oldest-first order, which is the Feed order
     * reversed for one channel.
     */
    private fun lastBefore(ch: Channel, c: Cursor): Int {
        var lo = 0
        var hi = ch.posts.lastIndex
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val m = ch.posts[mid]
            // "comes after c in the Feed" ⇔ compare(c, mine) < 0.
            if (compare(c, Cursor(m.sentAtMs, ch.groupId, m.localSeq, m.id)) < 0) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    /**
     * Which entries are unread: the newest [unread] posts of each channel (the channel's own
     * unread count, which opening the channel clears — the Feed itself marks nothing read).
     */
    fun unreadIds(channels: List<Channel>, unread: (String) -> Int): Set<String> {
        val out = HashSet<String>()
        for (ch in channels) {
            val n = unread(ch.groupId).coerceAtMost(ch.posts.size)
            for (i in ch.posts.size - n until ch.posts.size) if (!ch.posts[i].fromMe) out += ch.posts[i].id
        }
        return out
    }
}
