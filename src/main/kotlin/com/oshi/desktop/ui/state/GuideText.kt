package com.oshi.desktop.ui.state

/**
 * __FIRST_RUN_GUIDE_2026_12_02__ A guide step names a real button ("Click **New** at the top of
 * the window"). The button's name is never retyped in the step's sentence: the step is a
 * format string (`"Click %@ at the top of the window."`) filled with the button's OWN catalog
 * string, wrapped in two private-use markers, so the dialog can draw it in bold and a renamed
 * button renames the guide with it. This is the pure half: wrap, and split back into spans.
 */
object GuideText {
    const val OPEN = ''
    const val CLOSE = ''

    /** A button name, marked for bold. */
    fun bold(label: String): String = "$OPEN$label$CLOSE"

    data class Span(val text: String, val bold: Boolean)

    /**
     * Split [s] into plain and bold runs. An unmatched marker is dropped rather than shown;
     * empty runs are not emitted.
     */
    fun spans(s: String): List<Span> {
        val out = ArrayList<Span>()
        val sb = StringBuilder()
        var bold = false
        fun flush() { if (sb.isNotEmpty()) { out += Span(sb.toString(), bold); sb.clear() } }
        for (c in s) when (c) {
            OPEN -> { flush(); bold = true }
            CLOSE -> { flush(); bold = false }
            else -> sb.append(c)
        }
        flush()
        return out
    }

    /** The text with the markers removed (what a screen reader is given). */
    fun plain(s: String): String = s.filter { it != OPEN && it != CLOSE }
}
