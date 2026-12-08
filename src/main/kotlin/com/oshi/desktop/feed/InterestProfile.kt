package com.oshi.desktop.feed

import org.json.JSONArray
import org.json.JSONObject

/**
 * __FEED_V2_2026_12_08__ FEED_V2_SPEC §B.2 local interest profile — `weights[tag]`, NEVER sent.
 *
 *  - a followed tag / starter pick: 3.0, fixed while followed (never decays);
 *  - tags + topics of a channel the user joined: +1.5 each;
 *  - tags of a post whose comments were opened / commented on / shared: +0.5;
 *  - every LEARNED weight is capped at 5.0, decays ×0.9 per WHOLE elapsed day
 *    (floor((now − lastDecay) / 1 day), lastDecay then advances by those whole days) and is dropped
 *    under 0.05. The effective weight of a followed tag is 3.0 whatever it learned.
 *
 * Same rules as Android (`FEED_V2_FOR_YOU_FIXTURE.json` → "profile"). Immutable value; [FeedStore]
 * persists it.
 */
data class InterestProfile(
    val followed: Set<String> = emptySet(),
    val learned: Map<String, Double> = emptyMap(),
    /** ms; 0 = never decayed (the first [decayTo] only starts the clock). */
    val lastDecay: Long = 0L,
) {
    /** What the ranker reads: learned weights, followed tags at 3.0. */
    fun weights(): Map<String, Double> {
        val out = HashMap<String, Double>(learned)
        for (t in followed) out[t] = FOLLOWED
        return out
    }

    fun follow(tag: String): InterestProfile = copy(followed = followed + tag)
    fun unfollow(tag: String): InterestProfile = copy(followed = followed - tag)
    fun setFollowed(tags: Set<String>): InterestProfile = copy(followed = tags)

    private fun add(tags: Collection<String>, w: Double): InterestProfile {
        if (tags.isEmpty()) return this
        val m = HashMap(learned)
        for (t in tags.toSet()) m[t] = minOf(LEARNED_CAP, (m[t] ?: 0.0) + w)
        return copy(learned = m)
    }

    fun joined(tagsAndTopics: Collection<String>) = add(tagsAndTopics, JOIN)
    fun engaged(postTags: Collection<String>) = add(postTags, ENGAGE)

    /** ×0.9 per whole day since [lastDecay]; learned weights under 0.05 are dropped. */
    fun decayTo(nowMs: Long): InterestProfile {
        if (lastDecay == 0L) return copy(lastDecay = nowMs)
        val days = Math.floorDiv(nowMs - lastDecay, DAY_MS)
        if (days <= 0) return this
        val f = Math.pow(DECAY, days.toDouble())
        val m = learned.mapValues { it.value * f }.filterValues { it >= DROP_BELOW }
        return copy(learned = m, lastDecay = lastDecay + days * DAY_MS)
    }

    fun toJson(): JSONObject = JSONObject()
        .put("followed", JSONArray(followed.sorted()))
        .put("learned", JSONObject().also { o -> for ((k, v) in learned.toSortedMap()) o.put(k, v) })
        .put("lastDecay", lastDecay)

    companion object {
        const val FOLLOWED = 3.0
        const val JOIN = 1.5
        const val ENGAGE = 0.5
        const val LEARNED_CAP = 5.0
        const val DECAY = 0.9
        const val DROP_BELOW = 0.05
        const val DAY_MS = 86_400_000L

        fun fromJson(o: JSONObject?): InterestProfile {
            if (o == null) return InterestProfile()
            val f = o.optJSONArray("followed")?.let { a -> (0 until a.length()).mapNotNull { (a.opt(it) as? String)?.takeIf(FeedTags::isValid) } }.orEmpty().toSet()
            val l = o.optJSONObject("learned")?.let { lo ->
                lo.keySet().mapNotNull { k -> (lo.opt(k) as? Number)?.toDouble()?.takeIf { it.isFinite() && it > 0 }?.let { k to it.coerceAtMost(LEARNED_CAP) } }.toMap()
            }.orEmpty()
            return InterestProfile(f, l, o.optLong("lastDecay", 0L))
        }
    }
}
