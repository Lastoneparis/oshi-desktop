package com.oshi.desktop.feed

import com.oshi.desktop.group.ChannelWebContent
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64

/**
 * __FEED_V2_2026_12_08__ The public Feed's HTTP calls (FEED_V2_SPEC §A.4–A.6 over v1 §4.1).
 *
 * Reads are UNSIGNED (no identity header: reading the Feed says nothing about who reads it) and go
 * through the same `/v2` transport as everything else, so the privacy relay (OHTTP) carries them
 * when it is on. Comment writes are signed exactly like the v1 channel writes (§2), re-signed on
 * every attempt by the transport.
 *
 * Degrades on a v1 server (production today): a `404`/`405` on a v2-only endpoint means "feature
 * unavailable" — [Caps] remembers it, the UI hides comments / Trending / tag chips / Nearby.
 */
class FeedApi(private val transport: Transport) {

    /** Same shape as the channel-web transport: `code` < 100 = no answer (network). */
    fun interface Transport {
        fun send(method: String, path: String, query: String?, body: ByteArray?, contentType: String?, signed: Boolean): Pair<Int, String>
    }

    enum class Sort(val wire: String) { NEW("new"), TRENDING("trending") }

    sealed class Result<out T> {
        data class Ok<T>(val value: T) : Result<T>()
        /** 404/405: this server does not have it (v1), or the Feed is switched off. */
        object Unavailable : Result<Nothing>()
        data class Failed(val code: Int, val error: String?, val retryAfterSec: Int? = null) : Result<Nothing>()

        val ok: T? get() = (this as? Ok<T>)?.value
    }

    /** What the server turned out to support. null = not known yet. */
    class Caps {
        @Volatile var v2: Boolean? = null
        @Volatile var comments: Boolean? = null
        @Volatile var tags: Boolean? = null
        /** The Feed itself answers (v1 §4.1: 404 = feed unavailable). */
        @Volatile var feed: Boolean? = null
    }

    val caps = Caps()

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    private fun call(method: String, path: String, query: String?, body: ByteArray?, signed: Boolean): Pair<Int, String> =
        runCatching { transport.send(method, path, query, body, if (body != null) "application/json" else null, signed) }
            .getOrElse { -1 to it.javaClass.simpleName }

    private fun <T> fail(r: Pair<Int, String>): Result<T> = when (r.first) {
        404, 405 -> Result.Unavailable
        else -> Result.Failed(r.first, FeedJson.errorCode(r.second), retryAfter(r.second))
    }

    /** Some servers echo `retryAfter` in the 429 body; the header is not visible through this transport. */
    private fun retryAfter(body: String): Int? =
        runCatching { (org.json.JSONObject(body).opt("retryAfter") as? Number)?.toInt() }.getOrNull()

    /** `GET /v2/c-feed`. [tag]/[geo]/[sort] are v2: a v1 server ignores them (the answer tells). */
    fun feed(sort: Sort = Sort.NEW, tag: String? = null, geo: String? = null, before: String? = null, limit: Int = 30): Result<FeedPage> {
        val q = buildList {
            if (sort != Sort.NEW) add("sort=${sort.wire}")
            tag?.let { add("tag=${enc(it)}") }
            geo?.let { add("geo=${enc(it)}") }
            before?.let { add("before=${enc(it)}") }
            add("limit=${limit.coerceIn(1, 50)}")
        }.joinToString("&")
        val r = call("GET", PATH_FEED, q, null, signed = false)
        if (r.first !in 200..299) {
            if (r.first == 404 && tag == null && geo == null) caps.feed = false
            return fail(r)
        }
        val page = FeedJson.page(r.second) ?: return Result.Failed(r.first, "bad-json")
        caps.feed = true
        if (page.v2) caps.v2 = true
        else if (page.posts.isNotEmpty() && caps.v2 == null) caps.v2 = false
        return Result.Ok(page)
    }

    /** `GET /v2/c-feed/tags` (A.5). */
    fun trendingTags(limit: Int = 20): Result<List<TrendingTag>> {
        val r = call("GET", "$PATH_FEED/tags", "limit=${limit.coerceIn(1, 50)}", null, signed = false)
        if (r.first !in 200..299) {
            if (r.first == 404 || r.first == 405 || r.first == 400) { caps.tags = false; if (caps.v2 == null) caps.v2 = false }
            return if (r.first == 400) Result.Unavailable else fail(r)
        }
        val tags = FeedJson.tags(r.second) ?: run { caps.tags = false; return Result.Unavailable }
        caps.tags = true; caps.v2 = true
        return Result.Ok(tags)
    }

    fun comments(handle: String, n: Int, after: String? = null, limit: Int = 50): Result<CommentsPage> {
        val q = "limit=${limit.coerceIn(1, 100)}" + (after?.let { "&after=${enc(it)}" } ?: "")
        val r = call("GET", commentsPath(handle, n), q, null, signed = false)
        if (r.first !in 200..299) {
            if (r.first == 404 || r.first == 405) caps.comments = caps.comments.takeIf { it == true } ?: false
            return fail(r)
        }
        val page = FeedJson.comments(r.second) ?: return Result.Failed(r.first, "bad-json")
        caps.comments = true
        return Result.Ok(page)
    }

    fun postComment(c: PendingComment): Result<FeedComment> {
        val r = call("POST", commentsPath(c.handle, c.n), null, commentBody(c), signed = true)
        if (r.first !in 200..299) return fail(r)
        return FeedJson.postedComment(r.second)?.let { Result.Ok(it) } ?: Result.Failed(r.first, "bad-json")
    }

    fun deleteComment(handle: String, n: Int, id: String): Result<Unit> =
        unit(call("DELETE", "${commentsPath(handle, n)}/${enc(id)}", null, null, signed = true), goneIsOk = true)

    fun reportComment(handle: String, n: Int, id: String, reason: String): Result<Unit> =
        unit(call("POST", "${commentsPath(handle, n)}/${enc(id)}/report", null,
            "{\"reason\":${ChannelWebContent.jsonString(reason)}}".toByteArray(Charsets.UTF_8), signed = true))

    fun restoreComment(handle: String, n: Int, id: String): Result<Unit> =
        unit(call("POST", "${commentsPath(handle, n)}/${enc(id)}/restore", null, ByteArray(0), signed = true))

    fun ban(handle: String, authorId: String, deleteExisting: Boolean): Result<Unit> =
        unit(call("POST", "/v2/c/$handle/bans", null,
            "{\"authorId\":${ChannelWebContent.jsonString(authorId)},\"deleteExisting\":$deleteExisting}".toByteArray(Charsets.UTF_8), signed = true))

    private fun unit(r: Pair<Int, String>, goneIsOk: Boolean = false): Result<Unit> = when {
        r.first in 200..299 -> Result.Ok(Unit)
        goneIsOk && r.first == 404 && FeedJson.errorCode(r.second) != null -> Result.Ok(Unit)
        else -> fail(r)
    }

    companion object {
        const val PATH_FEED = "/v2/c-feed"

        fun commentsPath(handle: String, n: Int) = "/v2/c/$handle/$n/comments"

        /** §A.6 POST body: `clientId`, `text`, `name`, `replyTo` in that order. */
        fun commentBody(c: PendingComment): ByteArray = buildString {
            append("{\"clientId\":").append(ChannelWebContent.jsonString(c.clientId))
            append(",\"text\":").append(ChannelWebContent.jsonString(c.text))
            append(",\"name\":").append(ChannelWebContent.jsonString(c.name))
            append(",\"replyTo\":").append(c.replyTo?.let(ChannelWebContent::jsonString) ?: "null")
            append('}')
        }.toByteArray(Charsets.UTF_8)

        /**
         * §A.6 `author.id` = the first 16 chars of base64url (no padding) of
         * SHA-256("OSHI-FEED-AUTHOR|" + userKeyBase64): how "mine" is recognised without the
         * server ever exposing the key.
         */
        fun authorId(userKeyBase64: String): String {
            val d = MessageDigest.getInstance("SHA-256").digest("OSHI-FEED-AUTHOR|$userKeyBase64".toByteArray(Charsets.UTF_8))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(d).take(16)
        }

        /** Comment text rules the server applies (§A.6): 1–1000 code points after trimming. */
        const val MAX_COMMENT = 1000
        const val MAX_NAME = 32

        fun cleanName(raw: String): String {
            val one = raw.replace(Regex("[\\r\\n\\t]+"), " ").trim()
            return com.oshi.desktop.group.ChannelWebText.truncate(one, MAX_NAME).removeSuffix("…").ifEmpty { "OSHI" }
        }
    }
}

/**
 * §B.4 optimistic comment sending with retry. A comment is shown at once (as "mine", pending);
 * the outbox POSTs it with its `clientId` (server idempotency: the same signer + clientId gives the
 * same comment, so a retry after a lost answer never duplicates). Transient failures back off
 * (5 s → 10 min, `Retry-After` honoured); a refusal (`comments-off`, `banned`, `thread-full`, 4xx)
 * marks it failed — the person can retry or discard it. Pure scheduling; the caller runs [step].
 */
object CommentOutbox {
    enum class Step { SENT, RETRY, FAILED }

    fun classify(r: FeedApi.Result<*>): Step = when (r) {
        is FeedApi.Result.Ok -> Step.SENT
        FeedApi.Result.Unavailable -> Step.FAILED
        is FeedApi.Result.Failed -> when {
            r.code < 100 || r.code == 408 || r.code == 425 || r.code == 429 || r.code == 401 || r.code in 500..599 -> Step.RETRY
            else -> Step.FAILED
        }
    }

    fun backoffMs(attempt: Int, retryAfterSec: Int?): Long {
        val base = minOf(600_000L, 5_000L shl (attempt - 1).coerceIn(0, 10))
        return maxOf(base, (retryAfterSec ?: 0) * 1000L)
    }

    /** The outbox after one answer for [c]. */
    fun after(outbox: List<PendingComment>, c: PendingComment, r: FeedApi.Result<*>, nowMs: Long): List<PendingComment> =
        when (classify(r)) {
            Step.SENT -> outbox.filterNot { it.clientId == c.clientId }
            Step.RETRY -> outbox.map {
                if (it.clientId != c.clientId) it else {
                    val a = it.attempts + 1
                    if (a > MAX_ATTEMPTS) it.copy(attempts = a, failed = "network")
                    else it.copy(attempts = a, notBeforeMs = nowMs + backoffMs(a, (r as? FeedApi.Result.Failed)?.retryAfterSec))
                }
            }
            Step.FAILED -> outbox.map {
                if (it.clientId != c.clientId) it
                else it.copy(failed = (r as? FeedApi.Result.Failed)?.error ?: (if (r == FeedApi.Result.Unavailable) "unavailable" else "failed"))
            }
        }

    fun due(outbox: List<PendingComment>, nowMs: Long): PendingComment? =
        outbox.firstOrNull { it.failed == null && it.notBeforeMs <= nowMs }

    /** "Retry" on a failed one: back in the queue, now, same clientId (still idempotent). */
    fun retry(outbox: List<PendingComment>, clientId: String): List<PendingComment> =
        outbox.map { if (it.clientId == clientId) it.copy(failed = null, attempts = 0, notBeforeMs = 0L) else it }

    const val MAX_ATTEMPTS = 20
}
