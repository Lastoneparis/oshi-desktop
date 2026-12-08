package com.oshi.desktop.feed

import com.oshi.desktop.group.ChannelFeedConfig
import com.oshi.desktop.group.ChannelWebContent
import com.oshi.desktop.group.ChannelWebPostSource
import com.oshi.desktop.group.ChannelWebProfile
import com.oshi.desktop.group.ChannelWebPublisher
import com.oshi.desktop.group.ChannelWebState
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** __FEED_V2_2026_12_08__ FEED_V2_SPEC §B.8 unit tests: A.3 vectors, B.2 fixture, geo, comments, JSON v1/v2, B.6 bodies. */
class FeedV2Test {

    // ------------------------------------------------------------------ A.3 hashtags

    @Test
    fun `hashtag extraction follows the A3 vectors`() {
        assertEquals(listOf("btc", "crypto_news"), FeedTags.extract("Weekly #BTC and #btc, #Crypto_News!"))
        assertEquals(listOf("ab", "x2"), FeedTags.extract("#a #ab #2026 #x2 https://x.com/#frag mail#tag"))
        assertEquals(listOf("café", "été"), FeedTags.extract("#Ｃａｆé #ÉTÉ"))
        assertEquals(listOf("privacy"), FeedTags.extract("(#privacy)"))
    }

    @Test
    fun `server vectors FEED_V2_VECTORS json (hashtags, topics, authorId, geohash)`() {
        val v = JSONObject(javaClass.getResourceAsStream("/feed-v2/FEED_V2_VECTORS.json")!!.use { String(it.readBytes(), Charsets.UTF_8) })
        val h = v.getJSONArray("hashtags")
        for (i in 0 until h.length()) {
            val o = h.getJSONObject(i)
            assertEquals(o.getString("text"), keys(o.getJSONArray("tags")), FeedTags.extract(o.getString("text")))
        }
        val t = v.getJSONArray("topics")
        for (i in 0 until t.length()) {
            val o = t.getJSONObject(i)
            assertEquals(o.getString("input"), if (o.isNull("normalized")) null else o.getString("normalized"), FeedTags.fromInput(o.getString("input")))
        }
        val a = v.getJSONObject("authorId")
        assertEquals(a.getString("authorId"), FeedApi.authorId(a.getString("userKey")))
        assertEquals(v.getJSONObject("geohash").getString("encode_46.52_6.63_p4"), FeedGeo.encode(46.52, 6.63, 4))
    }

    @Test
    fun `hashtags cap at ten, skip URLs and over-long runs`() {
        val many = (1..14).joinToString(" ") { "#tag$it" }
        assertEquals((1..10).map { "tag$it" }, FeedTags.extract(many))
        assertEquals(emptyList<String>(), FeedTags.extract("see https://example.com/page#section and http://a.b/#cd"))
        assertEquals(emptyList<String>(), FeedTags.extract("#" + "a".repeat(33)))
        assertEquals(listOf("a".repeat(32)), FeedTags.extract("#" + "a".repeat(32)))
        assertEquals(emptyList<String>(), FeedTags.extract("&#amp; ##double /#path"))
        assertEquals(listOf("btc"), FeedTags.spans("Buy #BTC now").map { it.second })
        assertEquals(4..7, FeedTags.spans("Buy #BTC now").single().first)
    }

    @Test
    fun `typed tags are normalised or refused`() {
        assertEquals("crypto_news", FeedTags.fromInput(" #Crypto_News "))
        assertEquals("café", FeedTags.fromInput("Ｃａｆé"))
        assertNull(FeedTags.fromInput("#2026"))
        assertNull(FeedTags.fromInput("a"))
        assertNull(FeedTags.fromInput("two words"))
        assertEquals(16, FeedTags.STARTER_TOPICS.toSet().size)
    }

    // ------------------------------------------------------------------ B.2 For you (shared fixture)

    private fun fixture(): JSONObject {
        val res = javaClass.getResourceAsStream("/feed-v2/FEED_V2_FOR_YOU_FIXTURE.json")!!.use { String(it.readBytes(), Charsets.UTF_8) }
        return JSONObject(res)
    }

    private fun posts(a: JSONArray): List<FeedPost> = (0 until a.length()).map { FeedJson.post(a.getJSONObject(it))!! }

    private fun keys(a: JSONArray): List<String> = (0 until a.length()).map { a.getString(it) }

    private fun rankFixture(f: JSONObject): Pair<List<String>, List<String>> {
        val now = f.getLong("now")
        val u = f.getJSONObject("user")
        val user = FeedGeo.Point(u.getDouble("lat"), u.getDouble("lon"))
        val w = f.getJSONObject("weights").let { o -> o.keySet().associateWith { o.getDouble(it) } }
        val trending = posts(f.getJSONArray("trending"))
        val newest = posts(f.getJSONArray("new"))
        val near = { p: FeedPost -> FeedGeo.nearKm(user, p.channel.geo) != null }
        val ranked = ForYou.rank(trending, newest, w, near, now).map { it.post.key.replace('/', ':') }
        // Before diversity: the same scores, the same order rule, no reordering.
        val tRank = trending.withIndex().associate { it.value.key to it.index }
        val nRank = newest.withIndex().associate { it.value.key to it.index }
        val before = (trending + newest).distinctBy { it.key }
            .map { it to ForYou.score(it, tRank[it.key], nRank[it.key], w, near(it), now) }
            .sortedWith(compareByDescending<Pair<FeedPost, Double>> { it.second }.thenByDescending { it.first.feedTime }
                .thenBy { it.first.handle }.thenBy { it.first.n })
            .map { it.first.key.replace('/', ':') }
        return before to ranked
    }

    @Test
    fun `For you ranks the shared fixture exactly as Android and iOS`() {
        val f = fixture()
        val (before, ranked) = rankFixture(f)
        assertEquals(keys(f.getJSONArray("expectedRankedBeforeDiversity")), before)
        assertEquals(keys(f.getJSONArray("expected")), ranked)
        // Component scores, to 1e-6.
        val now = f.getLong("now")
        val u = f.getJSONObject("user")
        val user = FeedGeo.Point(u.getDouble("lat"), u.getDouble("lon"))
        val w = f.getJSONObject("weights").let { o -> o.keySet().associateWith { o.getDouble(it) } }
        val trending = posts(f.getJSONArray("trending"))
        val newest = posts(f.getJSONArray("new"))
        val dbg = f.getJSONObject("debugScores")
        for (p in (trending + newest).distinctBy { it.key }) {
            val d = dbg.optJSONObject(p.key.replace('/', ':')) ?: continue
            val tr = trending.indexOfFirst { it.key == p.key }.takeIf { it >= 0 }
            val nr = newest.indexOfFirst { it.key == p.key }.takeIf { it >= 0 }
            val s = ForYou.score(p, tr, nr, w, FeedGeo.nearKm(user, p.channel.geo) != null, now)
            assertEquals(p.key, d.getDouble("score"), s, 1e-6)
            assertEquals(p.key, d.getDouble("interest"), ForYou.interest(p, w), 1e-6)
        }
    }

    @Test
    fun `the shared fixture file on this machine is the one the tests carry`() {
        val shared = File(System.getProperty("user.home"), "oshi-wt/FEED_V2_FOR_YOU_FIXTURE.json")
        assumeTrue(shared.isFile)
        val (_, ranked) = rankFixture(JSONObject(shared.readText()))
        assertEquals(keys(JSONObject(shared.readText()).getJSONArray("expected")), ranked)
    }

    @Test
    fun `interest profile decays by whole days and learns with caps (fixture profile)`() {
        val pf = fixture().getJSONObject("profile")
        val start = pf.getJSONObject("start")
        var p = InterestProfile(
            followed = (0 until start.getJSONArray("followed").length()).map { start.getJSONArray("followed").getString(it) }.toSet(),
            learned = start.getJSONObject("learned").let { o -> o.keySet().associateWith { o.getDouble(it) } },
            lastDecay = start.getLong("lastDecay"),
        ).decayTo(pf.getLong("now"))
        val events = pf.getJSONArray("events")
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            val tags = (0 until e.getJSONArray("tags").length()).map { e.getJSONArray("tags").getString(it) }
            p = if (e.getString("type") == "join") p.joined(tags) else p.engaged(tags)
        }
        val exp = pf.getJSONObject("expectedAfterDecayThenEvents")
        assertEquals(exp.keySet(), p.learned.keys)
        for (k in exp.keySet()) assertEquals(k, exp.getDouble(k), p.learned.getValue(k), 1e-9)
        val eff = pf.getJSONObject("expectedEffective")
        val w = p.weights()
        for (k in eff.keySet()) assertEquals(k, eff.getDouble(k), w.getValue(k), 1e-9)
        assertEquals(pf.getLong("expectedLastDecay"), p.lastDecay)
        // Caps and the round trip.
        val capped = InterestProfile().engaged(List(20) { "x" }).let { q -> (1..20).fold(q) { a, _ -> a.engaged(listOf("x")) } }
        assertEquals(5.0, capped.learned.getValue("x"), 0.0)
        assertEquals(p, InterestProfile.fromJson(p.toJson()))
    }

    @Test
    fun `diversity never shows three in a row from one channel`() {
        val out = ForYou.diversify(listOf("a1", "a2", "a3", "a4", "b1", "a5", "c1")) { it.take(1) }
        assertEquals(listOf("a1", "a2", "b1", "a3", "a4", "c1", "a5"), out)
        assertEquals(listOf("a1", "a2", "a3"), ForYou.diversify(listOf("a1", "a2", "a3")) { it.take(1) })
    }

    // ------------------------------------------------------------------ B.5 geo

    @Test
    fun `geohash decode, encode, haversine and the 50 km threshold (fixture)`() {
        val f = fixture()
        val u = f.getJSONObject("user")
        val user = FeedGeo.Point(u.getDouble("lat"), u.getDouble("lon"))
        val g = f.getJSONArray("geohash")
        for (i in 0 until g.length()) {
            val o = g.getJSONObject(i)
            if (o.has("encode")) {
                val e = o.getJSONObject("encode")
                assertEquals(o.getString("geohash"), FeedGeo.encode(e.getDouble("lat"), e.getDouble("lon"), e.getInt("precision")))
            } else {
                val c = FeedGeo.decode(o.getString("geohash"))!!
                assertEquals(o.getJSONArray("centre").getDouble(0), c.lat, 1e-9)
                assertEquals(o.getJSONArray("centre").getDouble(1), c.lon, 1e-9)
                assertEquals(o.getDouble("distanceKmFromUser"), FeedGeo.haversineKm(user, c), 1e-3)
                assertEquals(o.getBoolean("near"), FeedGeo.nearKm(user, o.getString("geohash")) != null)
            }
        }
        assertNull(FeedGeo.decode("u0a8"))          // 'a' is not geohash base32
        assertNull(FeedGeo.nearKm(null, "u0k8"))    // location off: nothing is near
        assertEquals("< 1 km", FeedGeo.distanceLabel(0.4, false))
        assertEquals("12 km", FeedGeo.distanceLabel(12.2, false))
        assertEquals("8 mi", FeedGeo.distanceLabel(12.2, true))
        assertTrue(FeedGeo.usesMiles(java.util.Locale.US))
        assertFalse(FeedGeo.usesMiles(java.util.Locale.FRANCE))
        // Only the 3-char cell ever leaves the device.
        assertEquals("u0k", FeedLocation.of("Lausanne", 46.5197, 6.6323).geohash3)
        assertNull(FeedLocation.OFF.geohash3)
    }

    // ------------------------------------------------------------------ JSON with and without v2 fields

    private val v1Feed = """{"posts":[{"handle":"swiss_quant","n":25,"text":"Weekly #BTC","html":"x","media":[{"url":"https://oshi-messenger.com/c/swiss_quant/media/ab","type":"image/jpeg","width":1600,"height":1000}],
        "createdAt":1795708790000,"editedAt":null,"views":1234,"url":"https://oshi-messenger.com/c/swiss_quant/25","embedUrl":"e",
        "channel":{"handle":"swiss_quant","title":"Swiss Quant Notes","description":null,"avatar":null,"url":"u","joinUrl":"j","postCount":25}},
        {"handle":"broken"}],"next":"MTc5"}"""

    private val v2Feed = """{"posts":[{"handle":"swiss_quant","n":26,"text":"old","html":"x","media":[],"createdAt":1790000000000,"editedAt":null,"views":3,
        "url":"u","tags":["markets"],"commentCount":4,"listedAt":1795708790000,
        "channel":{"handle":"swiss_quant","title":"Swiss Quant Notes","topics":["finance","Crypto"],"geo":"u0k8","place":"Lausanne","commentsEnabled":true,"avatar":{"url":"a","width":1,"height":1}}}],
        "next":null,"reset":true,"futureField":{"x":1}}"""

    @Test
    fun `feed JSON parses with and without v2 fields`() {
        val p1 = FeedJson.page(v1Feed)!!
        assertEquals(1, p1.posts.size)                  // the malformed element is skipped, not the page
        assertFalse(p1.v2)
        val a = p1.posts.single()
        assertEquals(listOf("btc"), a.tags)              // v1: derived locally with the A.3 rules
        assertNull(a.commentCount); assertNull(a.listedAt); assertNull(a.channel.commentsEnabled)
        assertEquals(emptyList<String>(), a.channel.topics)
        assertEquals("MTc5", p1.next)
        assertEquals(1600, a.media.single().width)
        assertEquals(a.createdAt, a.feedTime)

        val p2 = FeedJson.page(v2Feed)!!
        assertTrue(p2.v2); assertTrue(p2.reset); assertNull(p2.next)
        val b = p2.posts.single()
        assertEquals(listOf("markets"), b.tags)
        assertEquals(listOf("finance", "crypto"), b.channel.topics)
        assertEquals(4, b.commentCount)
        assertEquals("u0k8", b.channel.geo)
        assertEquals(true, b.channel.commentsEnabled)
        assertTrue(b.sharedLater)                       // createdAt < listedAt − 1 day
        assertTrue(b.matches("crypto")); assertTrue(b.matches("markets")); assertFalse(b.matches("btc"))
        assertEquals(1795708790000, b.feedTime)
        assertNull(FeedJson.page("<html>"))
        assertEquals(listOf(TrendingTag("btc", 12, 3)), FeedJson.tags("""{"tags":[{"tag":"BTC","posts":12,"channels":3},{"tag":"#"}]}"""))
    }

    @Test
    fun `comments JSON keeps hidden and deleted placeholders so threads stay intact`() {
        val page = FeedJson.comments("""{"comments":[
            {"id":"c_1","text":"Great call","html":"Great call","author":{"id":"g7iT9uFHBKKK1H8u","name":"Hugo","admin":true},"createdAt":1,"replyTo":null,"hidden":false},
            {"id":"c_2","hidden":true,"replyTo":null},
            {"id":"c_3","hidden":true,"deleted":true,"replyTo":null},
            {"id":"c_4","text":"agree","author":{"id":"x","name":"Ann"},"createdAt":3,"replyTo":"c_3","hidden":false}],"next":null,"count":2,"enabled":true}""")!!
        assertEquals(4, page.comments.size)
        assertTrue(page.comments[0].admin)
        assertTrue(page.comments[1].hidden); assertFalse(page.comments[1].deleted)
        assertTrue(page.comments[2].placeholder)
        assertEquals("c_3", page.comments[3].replyTo)
        assertFalse(FeedJson.comments("""{"comments":[],"enabled":false}""")!!.enabled)
        assertEquals("c_9", FeedJson.postedComment("""{"ok":true,"created":true,"comment":{"id":"c_9","text":"t","author":{"id":"a","name":"n"},"createdAt":5,"replyTo":null,"hidden":false}}""")!!.id)
    }

    // ------------------------------------------------------------------ A.6 author id, comment idempotency + outbox

    @Test
    fun `author id matches the server vector`() {
        // feat/feed-v2-server ServerVPS/v2/channel_posts_v2.test.js
        assertEquals("g7iT9uFHBKKK1H8u", FeedApi.authorId("yZcNt4M3EIV0xx1kg9wVDviHNLdfCr/BiINE+xA6BgY="))
    }

    private fun pending(id: String = "11111111-1111-1111-1111-111111111111") =
        PendingComment(id, "swiss_quant", 25, "Great \"call\"", "Hugo", null, 1000L)

    @Test
    fun `a comment is sent with its clientId and a retry reuses it`() {
        val sent = ArrayList<String>()
        var answer = -1 to "IOException"
        val api = FeedApi { method, path, _, body, _, signed ->
            assertTrue(signed); assertEquals("POST", method); assertEquals("/v2/c/swiss_quant/25/comments", path)
            sent.add(String(body!!, Charsets.UTF_8)); answer
        }
        val c = pending()
        var box = listOf(c)
        val first = api.postComment(c)
        box = CommentOutbox.after(box, c, first, nowMs = 10_000)
        assertEquals(1, box.single().attempts)
        assertEquals(15_000L, box.single().notBeforeMs)
        assertNull(CommentOutbox.due(box, 14_999))
        answer = 200 to """{"ok":true,"created":false,"comment":{"id":"c_1","text":"Great \"call\"","author":{"id":"a","name":"Hugo"},"createdAt":1,"replyTo":null,"hidden":false}}"""
        val due = CommentOutbox.due(box, 15_000)!!
        box = CommentOutbox.after(box, due, api.postComment(due), 15_000)
        assertTrue(box.isEmpty())
        assertEquals(2, sent.size)
        assertEquals(sent[0], sent[1])                  // same clientId, same bytes: idempotent server-side
        assertEquals("""{"clientId":"11111111-1111-1111-1111-111111111111","text":"Great \"call\"","name":"Hugo","replyTo":null}""", sent[0])
    }

    @Test
    fun `refusals fail the comment, 429 honours retryAfter, retry puts it back`() {
        val c = pending()
        val off = CommentOutbox.after(listOf(c), c, FeedApi.Result.Failed(403, "comments-off"), 0)
        assertEquals("comments-off", off.single().failed)
        assertNull(CommentOutbox.due(off, Long.MAX_VALUE))
        val back = CommentOutbox.retry(off, c.clientId)
        assertEquals(c.clientId, CommentOutbox.due(back, 0)!!.clientId)
        val limited = CommentOutbox.after(listOf(c), c, FeedApi.Result.Failed(429, "rate-limited", retryAfterSec = 60), 0)
        assertEquals(60_000L, limited.single().notBeforeMs)
        assertEquals(CommentOutbox.Step.RETRY, CommentOutbox.classify(FeedApi.Result.Failed(503, null)))
        assertEquals(CommentOutbox.Step.FAILED, CommentOutbox.classify(FeedApi.Result.Unavailable))
        // The outbox survives a restart.
        val store = FeedStore(FeedStore.Persistence.memory())
        store.update { it.copy(outbox = listOf(c.copy(replyTo = "c_1"))) }
        val json = FeedLocal().copy(outbox = listOf(c.copy(replyTo = "c_1"))).toJson()
        assertEquals(c.copy(replyTo = "c_1"), FeedLocal.fromJson(json).outbox.single())
    }

    // ------------------------------------------------------------------ degrade on a v1 server

    @Test
    fun `a v1 server hides comments, tags and trending instead of failing`() {
        val api = FeedApi { _, path, query, _, _, _ ->
            when {
                path == "/v2/c-feed" -> 200 to v1Feed
                path == "/v2/c-feed/tags" -> 404 to """{"error":"not found"}"""
                path.endsWith("/comments") -> 404 to """{"error":"not found"}"""
                else -> error("unexpected $path?$query")
            }
        }
        assertEquals(FeedApi.Result.Unavailable, api.trendingTags())
        assertEquals(false, api.caps.tags)
        assertEquals(FeedApi.Result.Unavailable, api.comments("swiss_quant", 25))
        assertEquals(false, api.caps.comments)
        val page = api.feed(FeedApi.Sort.TRENDING).ok!!
        assertFalse(page.v2)
        assertEquals(false, api.caps.v2)
        val unavailable = FeedApi { _, _, _, _, _, _ -> 404 to """{"error":"not found"}""" }
        assertEquals(FeedApi.Result.Unavailable, unavailable.feed())
        assertEquals(false, unavailable.caps.feed)
    }

    @Test
    fun `feed queries carry only what was asked, never a position finer than geohash3`() {
        val queries = ArrayList<String?>()
        val api = FeedApi { _, _, q, _, _, signed -> assertFalse(signed); queries.add(q); 200 to """{"posts":[],"next":null}""" }
        api.feed()
        api.feed(FeedApi.Sort.TRENDING, tag = "café", geo = "u0k", before = "a b", limit = 50)
        assertEquals("limit=30", queries[0])
        assertEquals("sort=trending&tag=caf%C3%A9&geo=u0k&before=a+b&limit=50", queries[1])
    }

    // ------------------------------------------------------------------ B.6 bodies + outbox

    @Test
    fun `feed flag and feed profile bodies`() {
        assertEquals("""{"text":"t","media":[],"createdAt":5}""", String(ChannelWebContent.postBody("t", emptyList(), 5)))
        assertEquals("""{"text":"t","media":["m"],"createdAt":5,"feed":true}""", String(ChannelWebContent.postBody("t", listOf("m"), 5, true)))
        assertEquals("""{"text":"t","media":[],"createdAt":5,"feed":false}""", String(ChannelWebContent.postBody("t", emptyList(), 5, false)))
        val cfg = ChannelFeedConfig(ChannelFeedConfig.Mode.SELECTED, listOf("#Crypto", "finance", "crypto", "2026", "a", "x1", "x2", "x3", "x4"), "U0K8", "Lausanne\nCentre", false).normalized()
        assertEquals(listOf("crypto", "finance", "x1", "x2", "x3"), cfg.topics)
        assertEquals("u0k8", cfg.geo)
        assertEquals("Lausanne Centre", cfg.place)
        assertEquals(
            """{"kind":"channel","feedMode":"selected","topics":["crypto","finance","x1","x2","x3"],"geo":"u0k8","place":"Lausanne Centre","comments":"off"}""",
            String(ChannelWebContent.feedProfileBody(cfg)),
        )
        assertEquals(cfg, ChannelFeedConfig.fromJson(cfg.toJson()))
    }

    @Test
    fun `post to feed puts an older co-admin post through the durable outbox with feed true, then removes it`() {
        val now = 1_800_000_000_000L
        val calls = ArrayList<Triple<String, String, String>>()
        val src = object : ChannelWebPublisher.Source {
            override fun post(groupId: String, postId: String): ChannelWebPostSource? = null                 // not ours
            override fun feedPost(groupId: String, postId: String) = ChannelWebPostSource("Old post #btc", false, now - 100 * 86_400_000L)
            override fun imageBytes(groupId: String, postId: String): ByteArray? = null
            override fun profile(groupId: String): ChannelWebProfile? = null
            override fun avatarBytes(groupId: String): ByteArray? = null
            override fun channels() = emptyList<ChannelWebPublisher.Channel>()
            override fun sentTimes(groupId: String) = emptyList<Pair<String, Long>>()
            override fun reRegisterHandle(groupId: String) = false
        }
        val pub = ChannelWebPublisher(
            transport = { m, p, _, b, _, _ -> calls.add(Triple(m, p, b?.let { String(it) } ?: "")); 200 to """{"ok":true,"n":7,"listed":true}""" },
            source = src, persistence = ChannelWebPublisher.Persistence.memory(), clock = { now }, jitter = { 0.5 },
        )
        val id = "7f3c0000-0000-0000-0000-000000000001"
        assertFalse(pub.postToFeed("g", id, "swiss_quant", false))     // never on the web: nothing to remove
        assertTrue(pub.postToFeed("g", id, "swiss_quant", true))
        pub.drain()
        assertEquals("PUT", calls.single().first)
        assertEquals("/v2/c/swiss_quant/posts/7F3C0000-0000-0000-0000-000000000001", calls.single().second)
        assertTrue(calls.single().third.endsWith(""","feed":true}"""))
        assertTrue(pub.inFeed(id, "swiss_quant"))
        assertEquals(7, pub.n(id, "swiss_quant"))
        assertTrue(pub.postToFeed("g", id, "swiss_quant", false))
        pub.drain()
        assertTrue(calls.last().third.endsWith(""","feed":false}"""))
        assertFalse(pub.inFeed(id, "swiss_quant"))
        // Older than 365 days: refused.
        val tooOld = object : ChannelWebPublisher.Source by src {
            override fun feedPost(groupId: String, postId: String) = ChannelWebPostSource("x", false, now - 400 * 86_400_000L)
        }
        val pub2 = ChannelWebPublisher({ _, _, _, _, _, _ -> 200 to "{}" }, tooOld, ChannelWebPublisher.Persistence.memory(), clock = { now })
        assertFalse(pub2.postToFeed("g", id, "swiss_quant", true))
        // Channel settings: a FEED job PUTs the Feed fields; "all" puts every published post in the Feed.
        pub.setFeedConfig("g", "swiss_quant", ChannelFeedConfig(ChannelFeedConfig.Mode.ALL, listOf("finance")))
        assertEquals(ChannelWebState.Kind.FEED, pub.jobs().single().kind)
        pub.drain()
        assertEquals("""{"kind":"channel","feedMode":"all","topics":["finance"],"geo":null,"place":null,"comments":"on"}""", calls.last().third)
        assertFalse(pub.inFeed(id, "swiss_quant"))      // explicitly removed stays removed
        val st = ChannelWebState.fromJson(ChannelWebState().apply {
            posts["P"] = ChannelWebState.PostRecord("h", "g", 3, feed = true)
            channels["h"] = ChannelWebState.ChannelRecord("g", feed = ChannelFeedConfig(ChannelFeedConfig.Mode.SELECTED))
        }.toJson())
        assertEquals(true, st.posts["P"]!!.feed)
        assertEquals(ChannelFeedConfig.Mode.SELECTED, st.channels["h"]!!.feed!!.mode)
    }
}
