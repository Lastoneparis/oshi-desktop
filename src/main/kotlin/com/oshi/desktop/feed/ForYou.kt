package com.oshi.desktop.feed

/**
 * __FEED_V2_2026_12_08__ FEED_V2_SPEC §B.2 "For you" — ranked ON THIS COMPUTER from two public
 * pages (trending + new) and the local interest profile, which never leaves the device.
 *
 * A pure function: the same inputs give the same order on Android, iOS and here
 * (`FEED_V2_FOR_YOU_FIXTURE.json`, checked by `ForYouFixtureTest`).
 *
 *   base     = 1/(1+trendingRank) if in the trending page, else 0.3/(1+newRank)   (0-based ranks)
 *   interest = min(6, 1 + Σ weights[t] over the distinct post.tags ∪ channel.topics)
 *   near     = 1.5 when the channel is near the user (§B.5), else 1
 *   fresh    = 1/(1 + ageHours/48), age from the post's Feed time (listedAt, else createdAt)
 *   score    = base · interest · near · fresh, highest first; ties: newer Feed time, handle asc, n asc.
 *   Diversity: never three in a row from the same channel (the next different one is pulled up).
 */
object ForYou {
    const val INTEREST_CAP = 6.0
    const val NEAR_FACTOR = 1.5
    const val MAX_RUN = 2

    data class Scored(val post: FeedPost, val score: Double)

    fun interest(post: FeedPost, weights: Map<String, Double>): Double =
        minOf(INTEREST_CAP, 1.0 + post.allTags.sumOf { weights[it] ?: 0.0 })

    fun score(
        post: FeedPost,
        trendingRank: Int?,
        newRank: Int?,
        weights: Map<String, Double>,
        nearby: Boolean,
        nowMs: Long,
    ): Double {
        val base = when {
            trendingRank != null -> 1.0 / (1 + trendingRank)
            newRank != null -> 0.3 / (1 + newRank)
            else -> 0.0
        }
        val ageHours = ((nowMs - post.feedTime).coerceAtLeast(0L)) / 3_600_000.0
        val fresh = 1.0 / (1.0 + ageHours / 48.0)
        return base * interest(post, weights) * (if (nearby) NEAR_FACTOR else 1.0) * fresh
    }

    /** Candidates = trending ∪ new, de-duplicated by (handle, n), scored and ordered, then diversified. */
    fun rank(
        trending: List<FeedPost>,
        newest: List<FeedPost>,
        weights: Map<String, Double>,
        nearby: (FeedPost) -> Boolean,
        nowMs: Long,
    ): List<Scored> {
        val tRank = HashMap<String, Int>()
        trending.forEachIndexed { i, p -> tRank.putIfAbsent(p.key, i) }
        val nRank = HashMap<String, Int>()
        newest.forEachIndexed { i, p -> nRank.putIfAbsent(p.key, i) }
        val seen = LinkedHashMap<String, FeedPost>()
        for (p in trending + newest) seen.putIfAbsent(p.key, p)
        val scored = seen.values.map { p -> Scored(p, score(p, tRank[p.key], nRank[p.key], weights, nearby(p), nowMs)) }
            .sortedWith(
                compareByDescending<Scored> { it.score }
                    .thenByDescending { it.post.feedTime }
                    .thenBy { it.post.handle }
                    .thenBy { it.post.n },
            )
        return diversify(scored) { it.post.handle }
    }

    /**
     * Never more than [MAX_RUN] consecutive items of the same channel: when the next one would make
     * a third, the first later item of another channel is pulled up in front of it. When none is
     * left, the rest follows in order (nothing is dropped).
     */
    fun <T> diversify(items: List<T>, channel: (T) -> String): List<T> {
        val rest = items.toMutableList()
        val out = ArrayList<T>(items.size)
        while (rest.isNotEmpty()) {
            val runChannel = out.lastOrNull()?.let(channel)
            val run = if (runChannel == null) 0 else out.takeLastWhile { channel(it) == runChannel }.size
            val pick = if (run >= MAX_RUN) rest.indexOfFirst { channel(it) != runChannel }.takeIf { it >= 0 } ?: 0 else 0
            out.add(rest.removeAt(pick))
        }
        return out
    }
}
