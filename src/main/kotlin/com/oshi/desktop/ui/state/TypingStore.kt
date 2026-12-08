package com.oshi.desktop.ui.state

/**
 * __N12_LIST_TYPING_2026_12_02__ Who is typing where, in ONE place, so the chat LIST and the
 * open thread read the same thing. Before, typing lived in two private maps of [ChatShellModel]
 * read only while building the open thread: the list's preview row never said "typing…".
 *
 * A typing event lasts [EXPIRY_MS] (~6 s) unless renewed; a "stopped typing" clears it at once.
 * Direct chats key on the conversation; groups key on (group, member). Thread-safe, pure,
 * clock-injected: tested.
 */
class TypingStore(private val clock: () -> Long = System::currentTimeMillis) {
    companion object { const val EXPIRY_MS: Long = 6_000L }

    private val until = HashMap<String, HashMap<String, Long>>()

    /** [who] null = the peer of a direct chat. Returns the expiry when typing, else null. */
    @Synchronized
    fun set(conversationId: String, typing: Boolean, who: String? = null): Long? {
        val key = who ?: ""
        return if (typing) {
            val exp = clock() + EXPIRY_MS
            until.getOrPut(conversationId) { HashMap() }[key] = exp
            exp
        } else {
            until[conversationId]?.let { m -> m.remove(key); if (m.isEmpty()) until.remove(conversationId) }
            null
        }
    }

    /** Anyone (other than [self]) typing in [conversationId] right now. */
    @Synchronized
    fun isTyping(conversationId: String, self: (String) -> Boolean = { false }): Boolean {
        val now = clock()
        return until[conversationId].orEmpty().any { (k, t) -> t > now && !(k.isNotEmpty() && self(k)) }
    }

    /** Group members typing in [conversationId] right now (not the direct-peer slot, not [self]). */
    @Synchronized
    fun members(conversationId: String, self: (String) -> Boolean = { false }): List<String> {
        val now = clock()
        return until[conversationId].orEmpty().filter { (k, t) -> k.isNotEmpty() && t > now && !self(k) }.keys.toList()
    }

    /** Drop expired entries; true when something was dropped (the caller repaints). */
    @Synchronized
    fun sweep(): Boolean {
        val now = clock()
        var dropped = false
        val it = until.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.value.values.removeIf { t -> t <= now }) dropped = true
            if (e.value.isEmpty()) it.remove()
        }
        return dropped
    }
}
