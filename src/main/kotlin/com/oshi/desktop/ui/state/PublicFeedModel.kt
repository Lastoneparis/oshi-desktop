package com.oshi.desktop.ui.state

import com.oshi.desktop.i18n.catalogKey

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oshi.desktop.feed.CommentOutbox
import com.oshi.desktop.feed.FeedApi
import com.oshi.desktop.feed.FeedComment
import com.oshi.desktop.feed.FeedGeo
import com.oshi.desktop.feed.FeedLocal
import com.oshi.desktop.feed.FeedLocation
import com.oshi.desktop.feed.FeedPost
import com.oshi.desktop.feed.FeedStore
import com.oshi.desktop.feed.ForYou
import com.oshi.desktop.feed.Notice
import com.oshi.desktop.feed.PendingComment
import com.oshi.desktop.feed.TrendingTag
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * __FEED_V2_2026_12_08__ The "Discover" half of the Feed (FEED_V2_SPEC §B.1–B.5, B.7): sort, chips,
 * the post list with paging and the "New posts" pill, the comments side panel, the one-time
 * notices. Compose snapshot state, written on the UI thread only (network on [worker], results
 * posted back through [ui]).
 *
 * Privacy: the only things sent are the public read parameters (`sort`, `tag`, a 3-char `geo`
 * when Nearby is ON) and, for comments, the comment itself. Interests, city and ranking stay here.
 */
class PublicFeedModel(
    private val host: Host,
    private val worker: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "oshi-public-feed").apply { isDaemon = true } },
    private val ui: (() -> Unit) -> Unit = { f -> androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot { f() } },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** What the model needs from the live client (a fake one draws the screenshots). */
    interface Host {
        val api: FeedApi
        val store: FeedStore
        val authorId: String
        fun displayName(): String
        /** Handles of the public groups/channels we are in (Join vs Open). */
        fun memberHandles(): Set<String>
        /** Handles where we are an admin (controller): comment moderation. */
        fun adminHandles(): Set<String>
        fun join(handle: String)
        fun open(handle: String, n: Int?)
        fun copy(text: String)
        fun openUrl(url: String)
    }

    enum class Sort { FOR_YOU, NEW, TRENDING }
    enum class Phase { LOADING, READY, OFFLINE, UNAVAILABLE }

    var sort by mutableStateOf(Sort.FOR_YOU); private set
    var tag by mutableStateOf<String?>(null); private set
    var nearby by mutableStateOf(false); private set
    var phase by mutableStateOf(Phase.LOADING); private set
    var posts by mutableStateOf<List<FeedPost>>(emptyList()); private set
    var exhausted by mutableStateOf(false); private set
    var loadingMore by mutableStateOf(false); private set
    var refreshing by mutableStateOf(false); private set
    /** Newer posts a background refresh found while the reader was scrolled down (§B.1 pill). */
    var pending by mutableStateOf<List<FeedPost>?>(null); private set
    var trendingTags by mutableStateOf<List<TrendingTag>>(emptyList()); private set
    var local by mutableStateOf(host.store.value); private set
    var members by mutableStateOf<Set<String>>(emptySet()); private set
    var admins by mutableStateOf<Set<String>>(emptySet()); private set
    /** The server speaks v2 (null = not known yet). False hides Trending, tag chips, Nearby, comments. */
    var v2 by mutableStateOf<Boolean?>(null); private set
    var toast by mutableStateOf<String?>(null)

    // one-time sheets
    var interestsOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var nearbyNoticeOpen by mutableStateOf(false)
    var commentNoticeOpen by mutableStateOf(false)

    val comments = CommentsState()

    private var generation = 0
    private var cursor: String? = null
    /** For you: posts ranked but not shown yet, then `sort=new` pages beyond them. */
    private var forYouQueue: List<FeedPost> = emptyList()
    private val shown = HashSet<String>()

    val weights: Map<String, Double> get() = local.profile.weights()

    fun nearKm(p: FeedPost): Double? = FeedGeo.nearKm(local.location.point, p.channel.geo)

    fun isMember(handle: String) = handle in members

    // ------------------------------------------------------------------ lifecycle

    /** First display: decay the profile, offer the starter sheet once, load. */
    private var started = false

    fun start() {
        if (started) { refreshMembership(); return }
        started = true
        update { it.copy(profile = it.profile.decayTo(clock())) }
        members = runCatching { host.memberHandles() }.getOrDefault(emptySet())
        admins = runCatching { host.adminHandles() }.getOrDefault(emptySet())
        if (!local.starterAsked) interestsOpen = true
        reload()
        drainOutbox()
    }

    private fun update(change: (FeedLocal) -> FeedLocal) { local = host.store.update(change) }

    // ------------------------------------------------------------------ filters

    fun chooseSort(s: Sort) { if (s != sort) { sort = s; reload() } }

    fun filterTag(t: String?) {
        if (t == tag) return
        tag = t
        reload()
    }

    /** Nearby chip: explained once; needs a city; the only position sent is geohash3. */
    fun toggleNearby() {
        if (nearby) { nearby = false; reload(); return }
        if (local.location.point == null) { settingsOpen = true; toast = catalogKey("desktop.fv2.nearby_needs_city"); return }
        if (Notice.NEARBY_EXPLAINED !in local.notices) { nearbyNoticeOpen = true; return }
        nearby = true
        reload()
    }

    fun confirmNearbyNotice() {
        nearbyNoticeOpen = false
        update { it.copy(notices = it.notices + Notice.NEARBY_EXPLAINED) }
        toggleNearby()
    }

    fun followTag(t: String, on: Boolean) = update { it.copy(profile = if (on) it.profile.follow(t) else it.profile.unfollow(t)) }

    fun saveInterests(tags: Set<String>) {
        update { it.copy(starterAsked = true, profile = it.profile.setFollowed(tags)) }
        interestsOpen = false
        if (sort == Sort.FOR_YOU) reload()
    }

    fun skipInterests() { update { it.copy(starterAsked = true) }; interestsOpen = false }

    fun setLocation(l: FeedLocation) {
        update { it.copy(location = l) }
        if (l.point == null && nearby) nearby = false
        reload()
    }

    fun hideChannel(handle: String, hidden: Boolean) {
        update { it.copy(hiddenChannels = if (hidden) it.hiddenChannels + handle else it.hiddenChannels - handle) }
        posts = posts.filterNot { it.handle in local.hiddenChannels }
    }

    fun unblockAll() = update { it.copy(blockedAuthors = emptySet()) }

    // ------------------------------------------------------------------ loading

    fun reload() {
        val gen = ++generation
        phase = Phase.LOADING
        pending = null
        exhausted = false
        cursor = null
        forYouQueue = emptyList()
        shown.clear()
        load(gen, first = true)
        if (trendingTags.isEmpty()) loadTags()
    }

    /** Pull to refresh / the Refresh button: keeps the list; newer posts at the top. */
    fun refresh(scrolledDown: Boolean) {
        if (refreshing) return
        refreshing = true
        val gen = generation
        val s = sort; val t = tag; val g = geo()
        worker.execute {
            val r = host.api.feed(if (s == Sort.TRENDING) FeedApi.Sort.TRENDING else FeedApi.Sort.NEW, t, g, null, 30)
            ui {
                refreshing = false
                if (gen != generation) return@ui
                val page = r.ok ?: return@ui
                noteCaps(page.v2)
                val fresh = visible(page.posts).filter { it.key !in shown }
                if (fresh.isEmpty()) return@ui
                if (scrolledDown) pending = fresh
                else { posts = fresh + posts; shown.addAll(fresh.map { it.key }) }
            }
        }
    }

    fun showPending() {
        val p = pending ?: return
        pending = null
        posts = p + posts.filterNot { o -> p.any { it.key == o.key } }
        shown.addAll(p.map { it.key })
    }

    fun loadMore() {
        if (loadingMore || exhausted || phase != Phase.READY) return
        load(generation, first = false)
    }

    private fun geo(): String? = if (nearby) local.location.geohash3 else null

    private fun visible(list: List<FeedPost>): List<FeedPost> =
        list.filterNot { it.handle in local.hiddenChannels }.distinctBy { it.key }

    private fun noteCaps(pageV2: Boolean) {
        if (pageV2) v2 = true else if (v2 == null) v2 = host.api.caps.v2
    }

    private fun load(gen: Int, first: Boolean) {
        loadingMore = !first
        val s = sort; val t = tag; val g = geo(); val c = cursor; val queue = forYouQueue
        val weights = weights; val now = clock(); val loc = local.location
        worker.execute {
            var result: Triple<List<FeedPost>, String?, List<FeedPost>>? = null
            var failure: FeedApi.Result<*>? = null
            if (s == Sort.FOR_YOU && first) {
                // §B.2 candidates: first page of trending (50) ∪ first page of new (50).
                val tr = host.api.feed(FeedApi.Sort.TRENDING, t, g, null, 50)
                val nw = host.api.feed(FeedApi.Sort.NEW, t, g, null, 50)
                val newPage = nw.ok
                if (newPage == null) failure = nw
                else {
                    val trending = tr.ok?.posts?.takeIf { tr.ok?.v2 == true }.orEmpty()
                    val ranked = ForYou.rank(trending, newPage.posts, weights, { p -> FeedGeo.nearKm(loc.point, p.channel.geo) != null }, now)
                        .map { it.post }
                    result = Triple(ranked.take(PAGE), newPage.next, ranked.drop(PAGE))
                }
            } else if (s == Sort.FOR_YOU && queue.isNotEmpty()) {
                result = Triple(queue.take(PAGE), c, queue.drop(PAGE))
            } else {
                // New, Trending, or For you past its candidates (continues with sort=new, §B.2).
                var cur = c
                val out = ArrayList<FeedPost>()
                var hops = 0
                do {
                    val r = host.api.feed(if (s == Sort.TRENDING) FeedApi.Sort.TRENDING else FeedApi.Sort.NEW, t, g, cur, PAGE)
                    val page = r.ok ?: run { failure = r; null } ?: break
                    out.addAll(page.posts)
                    cur = page.next
                    hops++
                } while (out.isEmpty() && cur != null && hops < 3)
                if (failure == null || out.isNotEmpty()) result = Triple(out, cur, emptyList())
            }
            ui {
                if (gen != generation) return@ui
                loadingMore = false
                val r = result
                if (r == null) {
                    if (first) phase = when {
                        failure == FeedApi.Result.Unavailable -> Phase.UNAVAILABLE
                        else -> Phase.OFFLINE
                    }
                    else exhausted = true
                    return@ui
                }
                noteCaps(host.api.caps.v2 == true)
                val fresh = visible(r.first).filter { it.key !in shown }
                shown.addAll(fresh.map { it.key })
                posts = if (first) fresh else posts + fresh
                cursor = r.second
                forYouQueue = r.third
                exhausted = r.second == null && r.third.isEmpty()
                phase = Phase.READY
            }
        }
    }

    private fun loadTags() {
        worker.execute {
            val r = host.api.trendingTags(20)
            ui { r.ok?.let { trendingTags = it }; if (host.api.caps.tags == false && v2 == null) v2 = false }
        }
    }

    // ------------------------------------------------------------------ Join / Open (§B.7)

    fun join(p: FeedPost) {
        // Never auto-join: this opens the existing join-by-handle flow, which asks first.
        update { it.copy(profile = it.profile.joined(p.allTags)) }
        host.join(p.handle)
    }

    fun open(p: FeedPost) = host.open(p.handle, p.n)

    fun refreshMembership() {
        members = runCatching { host.memberHandles() }.getOrDefault(members)
        admins = runCatching { host.adminHandles() }.getOrDefault(admins)
    }

    fun openUrlFromPost(url: String) = host.openUrl(url)
    fun copyText(text: String) { host.copy(text) }
    fun commenterName(): String = FeedApi.cleanName(host.displayName())
    fun myAuthorId(): String = host.authorId

    fun share(p: FeedPost) {
        p.url?.let { host.copy(it); toast = catalogKey("desktop.fv2.link_copied") }
        update { it.copy(profile = it.profile.engaged(p.allTags)) }
    }

    // ------------------------------------------------------------------ comments (§B.4)

    inner class CommentsState {
        var post by mutableStateOf<FeedPost?>(null); internal set
        var list by mutableStateOf<List<FeedComment>>(emptyList()); internal set
        var loading by mutableStateOf(false); internal set
        var enabled by mutableStateOf(true); internal set
        var available by mutableStateOf(true); internal set
        var count by mutableStateOf<Int?>(null); internal set
        var draft by mutableStateOf("")
        var replyTo by mutableStateOf<FeedComment?>(null)
        var error by mutableStateOf<String?>(null)
        var next: String? = null
        var reporting by mutableStateOf<FeedComment?>(null)
        var banning by mutableStateOf<FeedComment?>(null)
        val open: Boolean get() = post != null
    }

    /** "Comments are off" vs "not on this server": a v1 server has no comments at all. */
    fun commentsAvailable(p: FeedPost): Boolean = v2 != false && p.commentCount != null || v2 == true

    fun openComments(p: FeedPost) {
        comments.post = p
        comments.list = emptyList()
        comments.replyTo = null
        comments.error = null
        comments.count = p.commentCount
        comments.enabled = p.channel.commentsEnabled != false
        comments.available = commentsAvailable(p)
        update { it.copy(profile = it.profile.engaged(p.allTags)) }
        if (!comments.available) return
        loadComments(p)
    }

    /**
     * One comment count for the card and the panel (server `commentCount` = visible comments):
     * once the panel has the real figure, the card in the list shows it too.
     */
    fun syncCount(key: String, n: Int) {
        comments.count = n
        posts = posts.map { if (it.key == key && it.commentCount != n) it.copy(commentCount = n) else it }
        comments.post?.takeIf { it.key == key && it.commentCount != n }?.let { comments.post = it.copy(commentCount = n) }
    }

    fun closeComments() { comments.post = null; comments.replyTo = null }

    private fun loadComments(p: FeedPost) {
        comments.loading = true
        worker.execute {
            val all = ArrayList<FeedComment>()
            var after: String? = null
            var res: FeedApi.Result<*>? = null
            var enabled = true
            var count: Int? = null
            for (i in 0 until 10) {
                val r = host.api.comments(p.handle, p.n, after, 100)
                res = r
                val page = r.ok ?: break
                all.addAll(page.comments); enabled = page.enabled; count = page.count
                after = page.next ?: break
            }
            ui {
                if (comments.post?.key != p.key) return@ui
                comments.loading = false
                when (val r = res) {
                    is FeedApi.Result.Ok<*> -> {
                        comments.list = all; comments.enabled = enabled
                        syncCount(p.key, count ?: all.count { !it.hidden && !it.placeholder })
                    }
                    FeedApi.Result.Unavailable -> if (v2 != true) comments.available = false else comments.error = catalogKey("desktop.fv2.err_generic")
                    is FeedApi.Result.Failed -> comments.error = catalogKey("desktop.fv2.err_generic")
                    null -> Unit
                }
            }
        }
    }

    /** The comments of [p] that are drawn: blocked authors out, our pending ones in. */
    fun visibleComments(): List<FeedComment> = comments.list.filterNot { c -> c.authorId != null && c.authorId in local.blockedAuthors }

    fun pendingFor(p: FeedPost): List<PendingComment> = local.outbox.filter { it.postKey == p.key }

    fun isMine(c: FeedComment) = c.authorId == host.authorId

    fun canModerate(p: FeedPost) = p.handle in admins

    /** Enter in the composer. The first comment ever asks once (privacy principle 2). */
    fun send() {
        val p = comments.post ?: return
        val text = comments.draft.trim()
        if (text.isEmpty() || !comments.enabled) return
        if (Notice.COMMENTS_PUBLIC !in local.notices) { commentNoticeOpen = true; return }
        val c = PendingComment(
            clientId = UUID.randomUUID().toString(), handle = p.handle, n = p.n,
            text = com.oshi.desktop.group.ChannelWebText.truncate(text, FeedApi.MAX_COMMENT).removeSuffix("…").ifEmpty { text.take(1) },
            name = FeedApi.cleanName(host.displayName()), replyTo = comments.replyTo?.let { it.replyTo ?: it.id }, createdAt = clock(),
        )
        comments.draft = ""
        comments.replyTo = null
        update { it.copy(outbox = it.outbox + c, profile = it.profile.engaged(p.allTags)) }
        drainOutbox()
    }

    fun confirmCommentNotice() {
        commentNoticeOpen = false
        update { it.copy(notices = it.notices + Notice.COMMENTS_PUBLIC) }
        send()
    }

    fun retryPending(id: String) { update { it.copy(outbox = CommentOutbox.retry(it.outbox, id)) }; drainOutbox() }
    fun discardPending(id: String) = update { it.copy(outbox = it.outbox.filterNot { c -> c.clientId == id }) }

    @Volatile private var draining = false

    /** Sends the due outbox entries one by one (re-signed by the transport on each attempt). */
    fun drainOutbox() {
        if (draining) return
        draining = true
        worker.execute {
            try {
                while (true) {
                    val due = CommentOutbox.due(host.store.value.outbox, clock()) ?: break
                    val r = host.api.postComment(due)
                    val after = host.store.update { it.copy(outbox = CommentOutbox.after(it.outbox, due, r, clock())) }
                    ui {
                        local = after
                        val posted = r.ok
                        if (posted != null && comments.post?.key == due.postKey && comments.list.none { it.id == posted.id }) {
                            comments.list = comments.list + posted
                            syncCount(due.postKey, (comments.count ?: 0) + 1)
                        }
                    }
                    if (CommentOutbox.classify(r) == CommentOutbox.Step.RETRY) break
                }
            } finally { draining = false }
            val nextAt = host.store.value.outbox.filter { it.failed == null }.minOfOrNull { it.notBeforeMs }
            if (nextAt != null) Thread { Thread.sleep((nextAt - clock()).coerceIn(1_000, 600_000)); drainOutbox() }.apply { isDaemon = true }.start()
        }
    }

    fun errorKey(code: String?): String = when (code) {
        "comments-off" -> catalogKey("desktop.fv2.err_comments_off")
        "banned" -> catalogKey("desktop.fv2.err_banned")
        "thread-full" -> catalogKey("desktop.fv2.err_thread_full")
        "rate-limited" -> catalogKey("desktop.fv2.err_rate")
        else -> catalogKey("desktop.fv2.err_generic")
    }

    fun deleteComment(c: FeedComment) = moderate { p -> host.api.deleteComment(p.handle, p.n, c.id) }
    fun restoreComment(c: FeedComment) = moderate { p -> host.api.restoreComment(p.handle, p.n, c.id) }
    fun reportComment(c: FeedComment, reason: String) {
        comments.reporting = null
        moderate(toastOk = catalogKey("desktop.fv2.reported")) { p -> host.api.reportComment(p.handle, p.n, c.id, reason) }
    }
    fun banAuthor(c: FeedComment) {
        comments.banning = null
        val id = c.authorId ?: return
        moderate { p -> host.api.ban(p.handle, id, true) }
    }
    fun blockAuthor(c: FeedComment) { c.authorId?.let { id -> update { it.copy(blockedAuthors = it.blockedAuthors + id) } } }

    private fun moderate(toastOk: String? = null, call: (FeedPost) -> FeedApi.Result<Unit>) {
        val p = comments.post ?: return
        worker.execute {
            val r = call(p)
            ui {
                if (r is FeedApi.Result.Ok) { toastOk?.let { toast = it } } else toast = errorKey((r as? FeedApi.Result.Failed)?.error)
                if (comments.post?.key == p.key) loadComments(p)
            }
        }
    }

    // ------------------------------------------------------------------ fixtures (screenshots, tests)

    /** Put the model in a drawn state without any network (screenshots). */
    fun preview(
        posts: List<FeedPost>, sort: Sort = Sort.FOR_YOU, tag: String? = null, nearby: Boolean = false,
        tags: List<TrendingTag> = emptyList(), members: Set<String> = emptySet(), v2: Boolean = true,
    ) {
        this.posts = posts; this.sort = sort; this.tag = tag; this.nearby = nearby; trendingTags = tags
        this.members = members; this.v2 = v2; phase = Phase.READY; exhausted = true; started = true
    }

    fun previewComments(post: FeedPost, list: List<FeedComment>, admins: Set<String> = emptySet()) {
        comments.post = post; comments.list = list; syncCount(post.key, list.count { !it.hidden && !it.placeholder })
        comments.enabled = post.channel.commentsEnabled != false; comments.available = true; this.admins = admins
    }

    companion object { const val PAGE = 20 }
}
