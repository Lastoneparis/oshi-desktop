package com.oshi.desktop.feed

/**
 * __FEED_V2_2026_12_08__ A public post's text as drawn (v1 §5 + FEED_V2 §A.3): `**bold**`,
 * `_italic_` / `*italic*`, http(s)/www links, #hashtags. Markers inside a link stay literal;
 * `snake_case` and `2*3*4` stay literal (a marker must touch text and not sit inside a word).
 * Pure: the UI turns [Rich] into an AnnotatedString with clickable spans.
 */
object FeedRichText {
    enum class Kind { BOLD, ITALIC, LINK, TAG }

    data class Span(val start: Int, val end: Int, val kind: Kind, val value: String = "")

    data class Rich(val text: String, val spans: List<Span>)

    private val URL = Regex("""(?:https?://|www\.)[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private val BOLD = Regex("""\*\*(\S(?:[\s\S]*?\S)?)\*\*""")
    private val ITALIC = Regex("""(?<![\p{L}\p{N}_*])([_*])(\S(?:[^\n]*?\S)?)\1(?![\p{L}\p{N}_*])""")
    private const val TRAILING = ".,;:!?'\")]"

    private fun links(s: String): List<IntRange> = URL.findAll(s).map { m ->
        var end = m.range.last
        val v = m.value
        var cut = v.length
        while (cut > 0 && v[cut - 1] in TRAILING) {
            // A ')' closing a '(' inside the URL stays.
            if (v[cut - 1] == ')' && v.substring(0, cut - 1).count { it == '(' } > v.substring(0, cut - 1).count { it == ')' }) break
            cut--
        }
        end = m.range.first + cut - 1
        m.range.first..end
    }.filter { it.last >= it.first }.toList()

    fun parse(raw: String): Rich {
        val urls = links(raw)
        fun inUrl(a: Int, b: Int) = urls.any { a <= it.last && b >= it.first }
        // (start, end exclusive, inner start, inner end exclusive, kind)
        data class Mark(val s: Int, val e: Int, val ins: Int, val ine: Int, val kind: Kind)
        val marks = ArrayList<Mark>()
        for (m in BOLD.findAll(raw)) {
            if (inUrl(m.range.first, m.range.last) || marks.any { m.range.first < it.e && m.range.last >= it.s }) continue
            marks += Mark(m.range.first, m.range.last + 1, m.range.first + 2, m.range.last - 1, Kind.BOLD)
        }
        for (m in ITALIC.findAll(raw)) {
            if (inUrl(m.range.first, m.range.last)) continue
            if (marks.any { it.kind == Kind.ITALIC && m.range.first < it.e && m.range.last >= it.s }) continue
            // Inside a bold run is fine; straddling one is not.
            if (marks.any { it.kind == Kind.BOLD && (m.range.first < it.ins || m.range.last >= it.ine) && m.range.first < it.e && m.range.last >= it.s &&
                    !(m.range.first >= it.ins && m.range.last < it.ine) }) continue
            marks += Mark(m.range.first, m.range.last + 1, m.range.first + 1, m.range.last, Kind.ITALIC)
        }
        val drop = BooleanArray(raw.length)
        for (m in marks) { for (i in m.s until m.ins) drop[i] = true; for (i in m.ine until m.e) drop[i] = true }
        val map = IntArray(raw.length + 1)
        val sb = StringBuilder(raw.length)
        for (i in raw.indices) { map[i] = sb.length; if (!drop[i]) sb.append(raw[i]) }
        map[raw.length] = sb.length
        val text = sb.toString()
        val spans = ArrayList<Span>()
        for (m in marks) spans += Span(map[m.ins], map[m.ine], m.kind)
        for (r in links(text)) {
            val v = text.substring(r.first, r.last + 1)
            spans += Span(r.first, r.last + 1, Kind.LINK, if (v.startsWith("www.", true)) "https://$v" else v)
        }
        for ((r, tag) in FeedTags.spans(text)) {
            if (spans.any { it.kind == Kind.LINK && r.first < it.end && r.last >= it.start }) continue
            spans += Span(r.first, r.last + 1, Kind.TAG, tag)
        }
        return Rich(text, spans.sortedBy { it.start })
    }
}
