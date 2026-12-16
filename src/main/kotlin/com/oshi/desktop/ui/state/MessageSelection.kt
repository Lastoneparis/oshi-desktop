package com.oshi.desktop.ui.state

/**
 * __MULTI_SELECT_2026_12_15__ Selecting several messages of one conversation: "Select" in a
 * message's menu enters the mode, then a click toggles a row, Shift-click selects the range
 * from the last clicked row, Ctrl/Cmd-click toggles. Copy / Forward / Delete act on the set.
 *
 * Pure: no Compose, no clipboard, no client. The thread pane holds one value of this type per
 * conversation and replaces it on every click; everything here is unit-tested.
 */
data class MessageSelection(
    val ids: Set<String> = emptySet(),
    /** The row a Shift-click range starts from: the last row clicked without Shift. */
    val anchor: String? = null,
) {
    val active: Boolean get() = ids.isNotEmpty()
    val count: Int get() = ids.size

    operator fun contains(id: String): Boolean = id in ids

    /** A plain click (or Ctrl/Cmd-click): flip one row; it becomes the range anchor. */
    fun toggle(id: String): MessageSelection =
        MessageSelection(if (id in ids) ids - id else ids + id, anchor = id)

    /**
     * Shift-click: add every selectable row between the anchor and [id], both included, in
     * [order] (the thread's chronological ids). No anchor, or an anchor no longer in the
     * thread, = a plain toggle. Never removes: a range only grows the selection.
     */
    fun extendTo(id: String, order: List<String>): MessageSelection {
        val a = anchor?.let { order.indexOf(it) } ?: -1
        val b = order.indexOf(id)
        if (a < 0 || b < 0) return toggle(id)
        val range = order.subList(minOf(a, b), maxOf(a, b) + 1)
        return MessageSelection(ids + range, anchor = anchor)
    }

    /** One click, whatever modifiers it carried. */
    fun click(id: String, shift: Boolean, order: List<String>): MessageSelection =
        if (shift) extendTo(id, order) else toggle(id)

    /** Rows that disappeared from the thread (deleted elsewhere, conversation reloaded) drop out. */
    fun retain(present: Collection<String>): MessageSelection {
        val keep = ids.filterTo(LinkedHashSet()) { it in present }
        return if (keep.size == ids.size) this else MessageSelection(keep, anchor?.takeIf { it in present })
    }

    companion object {
        /** Enter the mode on [id] ("Select" in the message menu). */
        fun start(id: String) = MessageSelection(setOf(id), anchor = id)

        /** Advanced-privacy notices and messages already deleted for everyone are not messages to act on. */
        fun selectable(row: MessageRow): Boolean = !row.deleted && row.advancedPrivacy == null

        /**
         * The clipboard text for the selected rows, in thread (chronological) order whatever
         * order they were clicked in. One row = its text alone (the single-message Copy).
         * Several = one line each, `[time] Sender: text`. A row without text (a photo with no
         * caption, a voice note, a poll…) contributes [Labels.placeholder].
         */
        fun copyText(rows: List<MessageRow>, selected: Set<String>, labels: Labels): String {
            val picked = rows.filter { it.id in selected && selectable(it) }
            if (picked.isEmpty()) return ""
            if (picked.size == 1) return textOf(picked.single(), labels)
            return picked.joinToString("\n") { r ->
                val who = if (r.fromMe) labels.you else r.who.ifBlank { labels.unknownSender }
                "[${r.stamp}] $who: ${textOf(r, labels)}"
            }
        }

        /** The row's text: the body (or caption), else what it is. */
        fun textOf(row: MessageRow, labels: Labels): String =
            row.body.takeIf { it.isNotBlank() } ?: labels.placeholder(row)

        /**
         * What Delete may offer for the selection. "For everyone" only when EVERY selected row
         * allows it (the single-message rule, per row); "for me" whenever each row allows it.
         */
        fun deleteChoice(
            rows: List<MessageRow>,
            selected: Set<String>,
            canDeleteForEveryone: (MessageRow) -> Boolean,
            canDeleteForMe: (MessageRow) -> Boolean,
        ): DeleteChoice {
            val picked = rows.filter { it.id in selected && selectable(it) }
            return DeleteChoice(
                ids = picked.map { it.id },
                forEveryone = picked.isNotEmpty() && picked.all(canDeleteForEveryone),
                forMe = picked.isNotEmpty() && picked.all(canDeleteForMe),
            )
        }
    }

    data class DeleteChoice(val ids: List<String>, val forEveryone: Boolean, val forMe: Boolean) {
        val possible: Boolean get() = ids.isNotEmpty() && (forEveryone || forMe)
    }

    /** The words copy needs, injected so the rule can be tested without the catalogs. */
    interface Labels {
        val you: String
        val unknownSender: String
        fun placeholder(row: MessageRow): String
    }
}
