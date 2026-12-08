package com.oshi.desktop.feed

import java.text.Normalizer
import java.util.Locale

/**
 * __FEED_V2_2026_12_08__ FEED_V2_SPEC §A.3 — hashtags, normative on every platform: the same text
 * gives the same tags on the server, Android, iOS and here, so a tap on `#BTC` inside a post filters
 * exactly what the server's `tag=btc` returns.
 *
 * Pure: no I/O, no clock, no default locale.
 */
object FeedTags {
    /** `(?<![\p{L}\p{N}_/#&])#([\p{L}\p{N}_]{2,32})(?![\p{L}\p{N}_])` — verbatim from the spec. */
    private val TAG = Regex("(?<![\\p{L}\\p{N}_/#&])#([\\p{L}\\p{N}_]{2,32})(?![\\p{L}\\p{N}_])")
    private val URL = Regex("https?://\\S+")
    private val VALID = Regex("^[\\p{L}\\p{N}_]{2,32}$")
    private val ALL_DIGITS = Regex("^\\p{N}+$")
    const val MAX_PER_POST = 10

    /** The 16 starter topics of B.1 (canonical slugs; labels are localised by the UI). */
    val STARTER_TOPICS = listOf(
        "news", "tech", "privacy", "crypto", "finance", "science", "sport", "music",
        "art", "gaming", "humour", "education", "travel", "food", "events", "local",
    )

    /** NFKC, then a locale-independent lowercase; `_` kept. */
    fun normalize(raw: String): String = Normalizer.normalize(raw, Normalizer.Form.NFKC).lowercase(Locale.ROOT)

    /** A tag (already without `#`) is acceptable: 2–32 letters/digits/`_`, not digits only. */
    fun isValid(tag: String): Boolean = VALID.matches(tag) && !ALL_DIGITS.matches(tag)

    /**
     * A tag typed by a person (chip field, "+ Interests", channel topics): `#` optional, trimmed,
     * normalised. Null when it would not be a valid tag.
     */
    fun fromInput(raw: String): String? {
        val t = normalize(raw.trim().removePrefix("#").removePrefix("＃").trim())
        if (!isValid(t)) return null
        return t
    }

    /** §A.3 extraction: ≤ 10, de-duplicated, order of first appearance. */
    fun extract(text: String?): List<String> {
        if (text.isNullOrEmpty() || text.indexOf('#') < 0) return emptyList()
        val urls = URL.findAll(text).map { it.range }.toList()
        val out = LinkedHashSet<String>()
        for (m in TAG.findAll(text)) {
            val at = m.range.first
            if (urls.any { at in it }) continue
            val t = normalize(m.groupValues[1])
            if (t.isEmpty() || ALL_DIGITS.matches(t)) continue
            out.add(t)
            if (out.size >= MAX_PER_POST) break
        }
        return out.toList()
    }

    /**
     * Where the tags are inside [text], for drawing them as tappable spans: (range, normalised tag).
     * Same rules as [extract] (URLs excluded), without the 10 cap: every visible `#tag` is tappable.
     */
    fun spans(text: String): List<Pair<IntRange, String>> {
        if (text.indexOf('#') < 0) return emptyList()
        val urls = URL.findAll(text).map { it.range }.toList()
        return TAG.findAll(text).mapNotNull { m ->
            if (urls.any { m.range.first in it }) return@mapNotNull null
            val t = normalize(m.groupValues[1])
            if (ALL_DIGITS.matches(t)) null else m.range to t
        }.toList()
    }
}
