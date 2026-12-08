package com.oshi.desktop.feed

import org.json.JSONArray
import org.json.JSONObject

/**
 * __FEED_V2_2026_12_08__ Everything the public Feed keeps on THIS computer: the interest profile,
 * the location choice, hidden channels, blocked comment authors, the one-time notices already
 * shown, and the comment outbox. Never synced, never sent. Sealed at rest by the caller's
 * [Persistence] (the profile's local-data key, like the channel-web outbox).
 */
data class FeedLocal(
    val profile: InterestProfile = InterestProfile(),
    /** The "What do you like?" sheet has been offered (answered or skipped). */
    val starterAsked: Boolean = false,
    val location: FeedLocation = FeedLocation.OFF,
    /** Hidden channels (handles), §B.3 "Hide this channel (local)". */
    val hiddenChannels: Set<String> = emptySet(),
    /** §B.4 "Block author": author ids hidden everywhere on this device. */
    val blockedAuthors: Set<String> = emptySet(),
    /** One-time notices already shown ([Notice]). */
    val notices: Set<String> = emptySet(),
    val outbox: List<PendingComment> = emptyList(),
) {
    fun toJson(): String = JSONObject()
        .put("v", 1)
        .put("profile", profile.toJson())
        .put("starterAsked", starterAsked)
        .put("location", location.toJson())
        .put("hiddenChannels", JSONArray(hiddenChannels.sorted()))
        .put("blockedAuthors", JSONArray(blockedAuthors.sorted()))
        .put("notices", JSONArray(notices.sorted()))
        .put("outbox", JSONArray().also { a -> outbox.forEach { a.put(it.toJson()) } })
        .toString()

    companion object {
        private fun set(a: JSONArray?): Set<String> = a?.let { arr -> (0 until arr.length()).mapNotNull { arr.opt(it) as? String }.toSet() }.orEmpty()

        fun fromJson(json: String?): FeedLocal {
            val o = json?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return FeedLocal()
            return FeedLocal(
                profile = runCatching { InterestProfile.fromJson(o.optJSONObject("profile")) }.getOrDefault(InterestProfile()),
                starterAsked = o.optBoolean("starterAsked", false),
                location = FeedLocation.fromJson(o.optJSONObject("location")),
                hiddenChannels = set(o.optJSONArray("hiddenChannels")),
                blockedAuthors = set(o.optJSONArray("blockedAuthors")),
                notices = set(o.optJSONArray("notices")),
                outbox = o.optJSONArray("outbox")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(PendingComment::fromJson) } }.orEmpty(),
            )
        }
    }
}

/** One-time plain-language notices (privacy principle 2). */
object Notice {
    const val COMMENTS_PUBLIC = "comments-public"
    const val NEARBY_EXPLAINED = "nearby-explained"
    const val PUBLISH_PUBLIC = "publish-public"
}

/**
 * §B.5 where "near" is measured from. The desktop has no GPS (PARITY row 0.19): the choices are
 * Off (default) and a city picked by hand. The point is rounded to ~1 km when stored.
 */
data class FeedLocation(val name: String?, val lat: Double?, val lon: Double?) {
    val point: FeedGeo.Point? get() = if (lat != null && lon != null) FeedGeo.Point(lat, lon) else null
    val on: Boolean get() = point != null

    /** The only thing ever sent: the 3-char cell (~156 km), when the Nearby chip is tapped. */
    val geohash3: String? get() = point?.let { FeedGeo.encode(it.lat, it.lon, 3) }

    fun toJson(): JSONObject = JSONObject().put("name", name ?: JSONObject.NULL)
        .put("lat", lat ?: JSONObject.NULL).put("lon", lon ?: JSONObject.NULL)

    companion object {
        val OFF = FeedLocation(null, null, null)

        fun of(name: String?, lat: Double, lon: Double): FeedLocation =
            FeedLocation(name?.trim()?.take(40)?.takeIf { it.isNotEmpty() }, round2(lat.coerceIn(-90.0, 90.0)), round2(lon.coerceIn(-180.0, 180.0)))

        private fun round2(v: Double) = Math.round(v * 100.0) / 100.0

        fun fromJson(o: JSONObject?): FeedLocation {
            if (o == null) return OFF
            val lat = (o.opt("lat") as? Number)?.toDouble()
            val lon = (o.opt("lon") as? Number)?.toDouble()
            if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite()) return OFF
            return of(if (o.isNull("name")) null else o.optString("name"), lat, lon)
        }
    }
}

/** A comment written here and not yet confirmed by the server (§B.4 optimistic send with retry). */
data class PendingComment(
    val clientId: String,
    val handle: String,
    val n: Int,
    val text: String,
    val name: String,
    val replyTo: String?,
    val createdAt: Long,
    val attempts: Int = 0,
    val notBeforeMs: Long = 0L,
    /** null = still trying; otherwise the server's refusal (`comments-off`, `banned`, `thread-full`, …). */
    val failed: String? = null,
) {
    val postKey: String get() = "$handle/$n"

    fun toJson(): JSONObject = JSONObject().put("clientId", clientId).put("handle", handle).put("n", n)
        .put("text", text).put("name", name).put("replyTo", replyTo ?: JSONObject.NULL).put("createdAt", createdAt)
        .put("attempts", attempts).put("notBefore", notBeforeMs).put("failed", failed ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject): PendingComment? {
            val id = o.optString("clientId", "").takeIf { it.isNotEmpty() } ?: return null
            val h = o.optString("handle", "").takeIf { it.isNotEmpty() } ?: return null
            val n = o.optInt("n", 0).takeIf { it > 0 } ?: return null
            val text = o.optString("text", "").takeIf { it.isNotEmpty() } ?: return null
            return PendingComment(
                id, h, n, text, o.optString("name", ""), if (o.isNull("replyTo")) null else o.optString("replyTo").takeIf { it.isNotEmpty() },
                o.optLong("createdAt"), o.optInt("attempts"), o.optLong("notBefore"),
                if (o.isNull("failed")) null else o.optString("failed").takeIf { it.isNotEmpty() },
            )
        }
    }
}

class FeedStore(private val persistence: Persistence) {
    interface Persistence {
        fun load(): String?
        fun save(json: String)

        companion object {
            fun memory(initial: String? = null): Persistence = object : Persistence {
                @Volatile var s: String? = initial
                override fun load(): String? = s
                override fun save(json: String) { s = json }
            }
        }
    }

    private val lock = Any()
    private var state: FeedLocal = FeedLocal.fromJson(runCatching { persistence.load() }.getOrNull())

    val value: FeedLocal get() = synchronized(lock) { state }

    fun update(change: (FeedLocal) -> FeedLocal): FeedLocal = synchronized(lock) {
        val next = change(state)
        if (next != state) {
            state = next
            runCatching { persistence.save(next.toJson()) }
        }
        next
    }
}
