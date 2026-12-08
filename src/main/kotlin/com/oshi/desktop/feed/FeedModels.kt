package com.oshi.desktop.feed

import org.json.JSONArray
import org.json.JSONObject

/**
 * __FEED_V2_2026_12_08__ The public Feed as the server sends it: v1
 * (`PUBLIC_CHANNEL_WEB_SPEC.md` §4.1) plus the v2 fields of FEED_V2_SPEC §A.4–A.6.
 *
 * Parsing is lenient in both directions: unknown fields are ignored, a v2 field that is absent (a v1
 * server) is null, and a malformed element is skipped rather than the page. Pure.
 */
data class FeedMedia(val url: String, val type: String?, val width: Int?, val height: Int?)

data class FeedChannel(
    val handle: String,
    val title: String?,
    val description: String?,
    val avatarUrl: String?,
    val url: String?,
    val joinUrl: String?,
    val postCount: Int?,
    /** v2: 0–5 normalised tags. Empty on a v1 server. */
    val topics: List<String> = emptyList(),
    /** v2: 4-char geohash or null. */
    val geo: String? = null,
    val place: String? = null,
    /** v2: null = unknown (v1 server). */
    val commentsEnabled: Boolean? = null,
) {
    val displayName: String get() = title?.takeIf { it.isNotBlank() } ?: "@$handle"
}

data class FeedPost(
    val handle: String,
    val n: Int,
    val text: String,
    val html: String?,
    val media: List<FeedMedia>,
    val createdAt: Long,
    val editedAt: Long?,
    val views: Int,
    val url: String?,
    val channel: FeedChannel,
    /** v2 `tags`; on a v1 server derived locally from the text with the same §A.3 rules. */
    val tags: List<String>,
    /** v2; null on a v1 server (no comments there). */
    val commentCount: Int? = null,
    /** v2; null on a v1 server. */
    val listedAt: Long? = null,
) {
    val key: String get() = "$handle/$n"

    /** When the post entered the Feed (v2), else its send time. */
    val feedTime: Long get() = listedAt ?: createdAt

    /** §B.3: "Originally posted <date>" when createdAt < listedAt − 1 day. */
    val sharedLater: Boolean get() = listedAt != null && createdAt < listedAt - DAY_MS

    /** §A.3 "A post MATCHES tag t when t ∈ post.tags ∪ channel.topics". */
    val allTags: Set<String> get() = LinkedHashSet<String>().apply { addAll(tags); addAll(channel.topics) }

    fun matches(tag: String): Boolean = tag in tags || tag in channel.topics

    companion object { const val DAY_MS = 86_400_000L }
}

data class FeedPage(
    val posts: List<FeedPost>,
    val next: String?,
    /** v2 trending: the snapshot is gone, this is a fresh first page. */
    val reset: Boolean = false,
    /** Did the answer carry any v2 field (the server speaks v2)? */
    val v2: Boolean = false,
)

data class TrendingTag(val tag: String, val posts: Int, val channels: Int)

data class FeedComment(
    val id: String,
    val text: String,
    val authorId: String?,
    val authorName: String?,
    val admin: Boolean,
    val createdAt: Long,
    val replyTo: String?,
    val hidden: Boolean,
    /** Deleted, kept only as the parent of replies (A.6: "placeholder stays if it has replies"). */
    val deleted: Boolean = false,
) {
    val placeholder: Boolean get() = deleted || (!hidden && text.isEmpty() && authorId == null)
}

data class CommentsPage(val comments: List<FeedComment>, val next: String?, val count: Int?, val enabled: Boolean)

object FeedJson {
    private fun JSONObject.str(k: String): String? = if (!has(k) || isNull(k)) null else (opt(k) as? String)
    private fun JSONObject.num(k: String): Number? = if (!has(k) || isNull(k)) null else (opt(k) as? Number)
    private fun JSONObject.bool(k: String): Boolean? = if (!has(k) || isNull(k)) null else (opt(k) as? Boolean)

    private fun strings(a: JSONArray?): List<String>? =
        a?.let { arr -> (0 until arr.length()).mapNotNull { arr.opt(it) as? String } }

    fun channel(o: JSONObject?, fallbackHandle: String?): FeedChannel? {
        val handle = o?.str("handle") ?: fallbackHandle ?: return null
        val c = o ?: JSONObject()
        val topics = strings(c.optJSONArray("topics")).orEmpty().map(FeedTags::normalize).filter(FeedTags::isValid).distinct().take(5)
        return FeedChannel(
            handle = handle,
            title = c.str("title"),
            description = c.str("description"),
            avatarUrl = c.optJSONObject("avatar")?.str("url"),
            url = c.str("url"),
            joinUrl = c.str("joinUrl"),
            postCount = c.num("postCount")?.toInt(),
            topics = topics,
            geo = c.str("geo")?.lowercase()?.takeIf { FeedGeo.isValid(it) },
            place = c.str("place")?.takeIf { it.isNotBlank() },
            commentsEnabled = c.bool("commentsEnabled"),
        )
    }

    fun post(o: JSONObject): FeedPost? {
        val handle = o.str("handle") ?: o.optJSONObject("channel")?.str("handle") ?: return null
        val n = o.num("n")?.toInt()?.takeIf { it > 0 } ?: return null
        val createdAt = o.num("createdAt")?.toLong() ?: return null
        val text = o.str("text").orEmpty()
        val media = o.optJSONArray("media")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val m = a.optJSONObject(i) ?: return@mapNotNull null
                val url = m.str("url") ?: return@mapNotNull null
                FeedMedia(url, m.str("type"), m.num("width")?.toInt(), m.num("height")?.toInt())
            }
        }.orEmpty()
        val serverTags = strings(o.optJSONArray("tags"))
        return FeedPost(
            handle = handle,
            n = n,
            text = text,
            html = o.str("html"),
            media = media,
            createdAt = createdAt,
            editedAt = o.num("editedAt")?.toLong(),
            views = o.num("views")?.toInt() ?: 0,
            url = o.str("url"),
            channel = channel(o.optJSONObject("channel"), handle) ?: return null,
            tags = serverTags?.map(FeedTags::normalize)?.filter(FeedTags::isValid)?.distinct()?.take(FeedTags.MAX_PER_POST)
                ?: FeedTags.extract(text),
            commentCount = o.num("commentCount")?.toInt(),
            listedAt = o.num("listedAt")?.toLong(),
        )
    }

    private fun isV2Post(o: JSONObject): Boolean = o.has("listedAt") || o.has("commentCount") || o.has("tags")

    /** `GET /v2/c-feed` (v1 or v2). Null = not a feed answer at all. */
    fun page(body: String?): FeedPage? {
        val o = body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val arr = o.optJSONArray("posts") ?: return null
        val raw = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        return FeedPage(
            posts = raw.mapNotNull { runCatching { post(it) }.getOrNull() },
            next = o.str("next"),
            reset = o.optBoolean("reset", false),
            v2 = o.has("reset") || raw.any(::isV2Post),
        )
    }

    /** `GET /v2/c-feed/tags`. */
    fun tags(body: String?): List<TrendingTag>? {
        val o = body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val arr = o.optJSONArray("tags") ?: return null
        return (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            val tag = t.str("tag")?.let(FeedTags::normalize)?.takeIf(FeedTags::isValid) ?: return@mapNotNull null
            TrendingTag(tag, t.num("posts")?.toInt() ?: 0, t.num("channels")?.toInt() ?: 0)
        }.distinctBy { it.tag }
    }

    fun comment(o: JSONObject): FeedComment? {
        val id = o.str("id") ?: return null
        val author = o.optJSONObject("author")
        return FeedComment(
            id = id,
            text = o.str("text").orEmpty(),
            authorId = author?.str("id"),
            authorName = author?.str("name"),
            admin = author?.bool("admin") == true,
            createdAt = o.num("createdAt")?.toLong() ?: 0L,
            replyTo = o.str("replyTo"),
            hidden = o.bool("hidden") == true,
            deleted = o.bool("deleted") == true,
        )
    }

    /** `GET /v2/c/<h>/<n>/comments`. */
    fun comments(body: String?): CommentsPage? {
        val o = body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val arr = o.optJSONArray("comments") ?: return null
        return CommentsPage(
            comments = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::comment) },
            next = o.str("next"),
            count = o.num("count")?.toInt(),
            enabled = o.bool("enabled") ?: true,
        )
    }

    /** The comment object of a POST answer: the object itself or `{"comment":{…}}`. */
    fun postedComment(body: String?): FeedComment? {
        val o = body?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        return (o.optJSONObject("comment") ?: o).let(::comment)
    }

    fun errorCode(body: String?): String? =
        body?.let { runCatching { JSONObject(it).opt("error") as? String }.getOrNull() }
}
