package com.oshi.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.oshi.desktop.feed.FeedApi
import com.oshi.desktop.feed.FeedChannel
import com.oshi.desktop.feed.FeedComment
import com.oshi.desktop.feed.FeedLocal
import com.oshi.desktop.feed.FeedLocation
import com.oshi.desktop.feed.FeedMedia
import com.oshi.desktop.feed.FeedPost
import com.oshi.desktop.feed.FeedStore
import com.oshi.desktop.feed.InterestProfile
import com.oshi.desktop.feed.PendingComment
import com.oshi.desktop.feed.TrendingTag
import com.oshi.desktop.group.ChannelFeedConfig
import com.oshi.desktop.group.GroupSettings
import com.oshi.desktop.group.GroupType
import com.oshi.desktop.ui.components.ConversationListPane
import com.oshi.desktop.ui.components.DestinationStrip
import com.oshi.desktop.ui.components.FeedArea
import com.oshi.desktop.ui.components.FeedImages
import com.oshi.desktop.ui.components.GroupSettingsActions
import com.oshi.desktop.ui.components.Hairline
import com.oshi.desktop.ui.components.LocalThreadChromePreview
import com.oshi.desktop.ui.components.PublishFeedForm
import com.oshi.desktop.ui.components.PublishInFeedDialog
import com.oshi.desktop.ui.components.ThreadChromePreview
import com.oshi.desktop.ui.components.ThreadPane
import com.oshi.desktop.ui.components.ViewOnceFacts
import com.oshi.desktop.ui.components.WallpaperId
import com.oshi.desktop.ui.state.ChannelWebView
import com.oshi.desktop.ui.state.ComposerState
import com.oshi.desktop.ui.state.ConversationKind
import com.oshi.desktop.ui.state.ConversationRow
import com.oshi.desktop.ui.state.Destination
import com.oshi.desktop.ui.state.FeedBridge
import com.oshi.desktop.ui.state.FeedRowMark
import com.oshi.desktop.ui.state.GroupMemberRow
import com.oshi.desktop.ui.state.GroupSettingsView
import com.oshi.desktop.ui.state.MessageRow
import com.oshi.desktop.ui.state.Pane
import com.oshi.desktop.ui.state.PublicFeedModel
import com.oshi.desktop.ui.state.Reach
import com.oshi.desktop.ui.state.ShellState
import com.oshi.desktop.ui.state.ThreadView
import java.io.File
import java.time.LocalDate
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * __FEED_V2_2026_12_08__ FEED_V2_SPEC §B.8 screenshots from the REAL panes with fixture data (no
 * client, no network, no profile on disk). A TOOL, gated:
 *
 *     OSHI_RENDER_FEEDV2=1 OSHI_SHOTS_DIR=/some/dir ./gradlew test --tests 'com.oshi.desktop.ui.FeedV2Screens'
 */
class FeedV2Screens {
    private val W = 1280
    private val H = 820
    private val SCALE = 2f
    private val now = System.currentTimeMillis()
    private val hour = 3_600_000L

    @Test
    fun render() {
        assumeTrue(System.getenv("OSHI_RENDER_FEEDV2") == "1")
        val out = File(System.getenv("OSHI_SHOTS_DIR") ?: "build/screens/feedv2").apply { mkdirs() }
        com.oshi.desktop.i18n.Strings.activeTag = System.getenv("OSHI_RENDER_LANG") ?: "en"
        FeedImages.autoLoadOverride = true
        FeedImages.fetcher = { url -> picture(url) }
        FeedBridge.tab = FeedBridge.Tab.DISCOVER

        for (dark in listOf(false, true)) {
            OshiTheme.appearance = if (dark) Appearance(ThemeMode.DARK, oledBlack = false) else Appearance(ThemeMode.LIGHT, oledBlack = false)
            val sfx = if (dark) "dark" else "light"
            // 1. Feed — For you (a nearby card, an image grid, a shared old post).
            shot(File(out, "01-feed-for-you-$sfx.png")) { Window { FeedArea(model { preview(posts(), tags = tags(), members = setOf("geneva_food")) }) {} } }
            // 2. Tag filter (#btc header + Follow).
            shot(File(out, "02-tag-filter-$sfx.png")) {
                Window { FeedArea(model { preview(posts().filter { it.matches("btc") }, sort = PublicFeedModel.Sort.NEW, tag = "btc", tags = tags()) }) {} }
            }
            // 3. Nearby cards (Nearby chip on).
            shot(File(out, "03-nearby-$sfx.png")) {
                Window { FeedArea(model { preview(posts().filter { it.channel.geo != null }, nearby = true, tags = tags()) }) {} }
            }
            // 4. Comments side panel.
            shot(File(out, "04-comments-$sfx.png")) {
                Window(sidebar = false) {
                    FeedArea(model(pending = true) { val p = posts()[0]; preview(posts(), tags = tags()); previewComments(p, comments(), admins = emptySet()) }) {}
                }
            }
            // 5. Publish in Feed sheet.
            shot(File(out, "05-publish-in-feed-$sfx.png"), w = 1000, h = 1000) {
                PublishInFeedDialog(publishForm(), busy = false, error = null, onPublish = { _, _ -> }, onDismiss = {}, initialChosen = setOf("p2"))
            }
            // 5b. Its "Also post my last messages" picker.
            shot(File(out, "05b-publish-pick-messages-$sfx.png"), w = 1000, h = 1000) {
                PublishInFeedDialog(publishForm(), busy = false, error = null, onPublish = { _, _ -> }, onDismiss = {},
                    initialPicking = true, initialChosen = setOf("p2"))
            }
            // 6. Message menu "Post to Feed" + an "In Feed" badge.
            shot(File(out, "06-post-to-feed-menu-$sfx.png"), w = 1180, h = 900) {
                CompositionLocalProvider(LocalThreadChromePreview provides ThreadChromePreview(contextMenuMessageId = "p2")) { channelPane() }
            }
        }
        OshiTheme.appearance = Appearance(ThemeMode.LIGHT, oledBlack = false)
        FeedImages.fetcher = null
        FeedImages.autoLoadOverride = null
    }

    // ------------------------------------------------------------------------ the model with fixture data

    private fun model(pending: Boolean = false, setup: PublicFeedModel.() -> Unit): PublicFeedModel {
        val local = FeedLocal(
            profile = InterestProfile(followed = setOf("privacy", "crypto")),
            starterAsked = true,
            location = FeedLocation.of("Lausanne", 46.5197, 6.6323),
            notices = setOf(com.oshi.desktop.feed.Notice.COMMENTS_PUBLIC),
            outbox = if (pending) listOf(PendingComment("c-pending", "lausanne_mesh", 12, "Count me in for Saturday!", "Hugo", null, now)) else emptyList(),
        )
        val host = object : PublicFeedModel.Host {
            override val api = FeedApi { _, _, _, _, _, _ -> -1 to "offline" }
            override val store = FeedStore(FeedStore.Persistence.memory(local.toJson()))
            override val authorId = "g7iT9uFHBKKK1H8u"
            override fun displayName() = "Hugo"
            override fun memberHandles() = setOf("geneva_food")
            override fun adminHandles() = emptySet<String>()
            override fun join(handle: String) {}
            override fun open(handle: String, n: Int?) {}
            override fun copy(text: String) {}
            override fun openUrl(url: String) {}
        }
        return PublicFeedModel(host, worker = { }, ui = { it() }, clock = { now }).apply(setup)
    }

    private fun ch(handle: String, title: String, topics: List<String>, geo: String? = null, place: String? = null, comments: Boolean = true) =
        FeedChannel(handle, title, null, null, "https://oshi-messenger.com/c/$handle", "https://oshi-messenger.com/g/$handle", 40, topics, geo, place, comments)

    private fun post(ch: FeedChannel, n: Int, text: String, agoH: Double, views: Int, comments: Int, media: Int = 0, createdDaysAgo: Int? = null): FeedPost {
        val listed = now - (agoH * hour).toLong()
        return FeedPost(
            handle = ch.handle, n = n, text = text, html = null,
            media = (1..media).map { FeedMedia("https://oshi-messenger.com/c/${ch.handle}/media/m$it", "image/jpeg", 1600, 1000) },
            createdAt = createdDaysAgo?.let { now - it * 24 * hour } ?: listed, editedAt = null, views = views,
            url = "https://oshi-messenger.com/c/${ch.handle}/$n", channel = ch,
            tags = com.oshi.desktop.feed.FeedTags.extract(text), commentCount = comments, listedAt = listed,
        )
    }

    private fun posts(): List<FeedPost> {
        val mesh = ch("lausanne_mesh", "Lausanne Mesh", listOf("local", "tech"), geo = "u0k8", place = "Lausanne")
        val btc = ch("btc_daily", "BTC Daily", listOf("crypto", "finance"))
        val privacy = ch("privacy_lab", "Privacy Lab", listOf("privacy", "tech"))
        val food = ch("geneva_food", "Geneva Food", listOf("food"), geo = "u0hq", place = "Geneva")
        return listOf(
            post(mesh, 12, "**Meetup Saturday** at the Flon, 14:00 — bring your LoRa node and we flash the new firmware together. #lora #meshtastic", 0.7, 312, 4, media = 1),
            post(btc, 40, "Weekly #BTC note: funding flat, open interest up 6 %. _Not advice._ Full chart on https://oshi-messenger.com/c/btc_daily", 1.5, 12_400, 18),
            post(privacy, 15, "We tested 9 messengers for metadata leaks. Thread below, and the full report on the web. #privacy #metadata", 5.0, 3_100, 42, createdDaysAgo = 40),
            post(btc, 39, "Rates steady; watch the 10-year. #btc #markets", 9.0, 8_200, 3),
            post(food, 3, "New dumpling place near Plainpalais — 5 photos from the opening night. #food", 20.0, 640, 7, media = 5),
        )
    }

    private fun tags() = listOf(TrendingTag("btc", 12, 3), TrendingTag("lora", 6, 2), TrendingTag("metadata", 4, 2), TrendingTag("events", 3, 2))

    private fun comments() = listOf(
        FeedComment("c1", "See you there! Is the RAK board supported?", "a1b2c3d4e5f6g7h8", "Inès", false, now - 50 * 60_000, null, false),
        FeedComment("c2", "Yes, RAK4631 works with the new build.", "z9y8x7w6v5u4t3s2", "Lausanne Mesh", true, now - 40 * 60_000, "c1", false),
        FeedComment("c3", "", null, null, false, now - 30 * 60_000, null, true),
        FeedComment("c4", "Great initiative 👏", "q1w2e3r4t5y6u7i8", "Marco", false, now - 10 * 60_000, null, false),
    )

    private fun publishForm() = PublishFeedForm(
        groupId = "G", handle = "swiss_quant", title = "Swiss Quant",
        config = ChannelFeedConfig(ChannelFeedConfig.Mode.SELECTED, listOf("crypto", "finance"), "u0k8", "Lausanne", true),
        candidates = listOf(
            Triple("p1", "Weekly position — long BTC, see the chart", now - 2 * hour),
            Triple("p2", "Rates steady, watch the 10-year.", now - 26 * hour),
            Triple("p3", "📷", now - 50 * hour),
        ),
    )

    // ------------------------------------------------------------------------ the window around it

    @Composable
    private fun Window(sidebar: Boolean = true, right: @Composable () -> Unit) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().padding(vertical = OshiTheme.sm)) {
                DestinationStrip(options = destinationLabels(), selectedIndex = 0, onSelect = {})
            }
            Hairline()
            Row(Modifier.fillMaxSize()) {
                if (sidebar) {
                    ConversationListPane(state = demoState(), query = "", onQuery = {}, half = com.oshi.desktop.ui.components.ConversationFilter.Half.MESSAGES,
                        onHalf = {}, onSelect = {}, onShow = {}, today = LocalDate.now(), feedMode = true, onFeedMode = {})
                    Box(Modifier.width(1.dp).fillMaxHeight().background(OshiTheme.separator))
                }
                Box(Modifier.weight(1f).fillMaxSize()) { right() }
            }
        }
    }

    private val me = "3q2+7wAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="

    private fun demoState() = ShellState(
        selfAddress = me, selfAddressShort = "3q2+7w…", displayName = "Hugo", relayUrl = "https://oshi-messenger.com",
        gateOpen = true, gateAnswered = true, deliveryReceiptsEnabled = true, readReceiptsEnabled = true, syncNotice = null,
        destination = Destination.MESSAGES, contacts = emptyList(), scheduled = emptyList(), shareText = "", pane = Pane.CONVERSATION,
        conversations = listOf(
            ConversationRow(id = "g1", label = "Swiss Quant", kind = ConversationKind.GROUP, messageCount = 4, lastActivityMs = now - 600_000,
                lastActivity = "11:12", preview = "Rates steady", unread = 0),
            ConversationRow(id = addr('a'), label = "Alice", kind = ConversationKind.DIRECT, messageCount = 4, lastActivityMs = now - 900_000,
                lastActivity = "11:02", preview = "See you at 6", unread = 2),
        ),
        selectedId = null, thread = null, draft = "", busy = false, notice = null,
    )

    private fun addr(c: Char) = c.toString().repeat(43) + "="

    @Composable
    private fun channelPane() {
        val members = listOf(GroupMemberRow(addr('m'), "Desk A", isAdmin = true, isCreator = true, self = true))
        val s = GroupSettings(visibility = GroupSettings.Visibility.PUBLIC, handle = "swiss_quant", showPreview = true,
            postPolicy = GroupSettings.PostPolicy.ADMINS, webPreview = true)
        val v = GroupSettingsView(isAdmin = true, type = GroupType.ADMIN_ONLY, settings = s, publicLink = "https://oshi-messenger.com/g/swiss_quant",
            canPost = true, dissolved = false, admins = members, banned = emptyList(), events = emptyList(), welcomeShown = null, web = ChannelWebView())
        fun msg(id: String, body: String, feed: FeedRowMark) = MessageRow(
            id = id, fromMe = true, who = "Desk A", body = body, attachment = null, stamp = "09:02", status = null, failed = false,
            edited = false, deleted = false, reactions = "", sentAtMs = now - hour, webLink = true, feed = feed,
        )
        ThreadPane(
            thread = ThreadView(
                conversationId = "G", title = "Swiss Quant", address = "G", kind = ConversationKind.GROUP, groupAdmin = true, groupCanEditInfo = true,
                groupInviteLink = null, groupDescription = "Quant research, daily notes.", groupMembers = members, groupCandidates = emptyList(),
                safetyNumber = "", verified = false, reach = Reach.NOT_APPLICABLE, reachLabel = "", peerTyping = false,
                messages = listOf(
                    msg("p1", "*Weekly position* — long BTC. #btc", FeedRowMark(inFeed = true, supported = true)),
                    msg("p2", "Rates steady, watch the 10-year. #markets", FeedRowMark(inFeed = false, supported = true)),
                ),
                composer = ComposerState(true, null, true, null), groupSettings = v,
            ),
            notice = null, busy = false, wallpaper = WallpaperId.NONE, onPickWallpaper = {},
            draft = "", onDraft = {}, onSend = {}, onAttach = {}, onVoiceNote = {},
            onRenameGroup = {}, onReact = { _, _ -> }, onEditMessage = { _, _ -> }, onDeleteMessage = {},
            onAddGroupMember = {}, onRemoveGroupMember = {}, onSetGroupMemberAdmin = { _, _ -> },
            viewOnce = ViewOnceFacts.NONE, revealed = emptySet(), onReveal = {}, today = LocalDate.now(),
            groupSettingsActions = GroupSettingsActions(
                onSetType = {}, onSetPublic = { _, _ -> }, onSetPrivate = {}, onResetLink = {}, onSetPostPolicy = {},
                onSetReactions = { _, _ -> }, onSetWelcome = {}, onSetAdminDMs = {}, onUnban = {}, onMessageAdmin = {},
                onDissolve = {}, onDeleteForMe = {}, onLinkEditorClosed = {}, onCopy = {}, onOpenFeed = {}, feedMode = ChannelFeedConfig.Mode.SELECTED,
            ),
            onWebLink = {}, onFeedPost = { _, _ -> },
        )
    }

    // ------------------------------------------------------------------------ rendering

    /** A gradient "photo" per URL, generated (no file, no network). */
    private fun picture(url: String): ByteArray {
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(800, 500)
        val c = surface.canvas
        val h = (url.hashCode() and 0xffffff)
        val p = org.jetbrains.skia.Paint().apply {
            shader = org.jetbrains.skia.Shader.makeLinearGradient(0f, 0f, 800f, 500f,
                intArrayOf((0xff shl 24) or h, (0xff shl 24) or (h xor 0x5a3cf0)))
        }
        c.drawRect(org.jetbrains.skia.Rect.makeWH(800f, 500f), p)
        return surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
    }

    private fun shot(target: File, w: Int = W, h: Int = H, content: @Composable () -> Unit) {
        val scene = ImageComposeScene((w * SCALE).toInt(), (h * SCALE).toInt(), Density(SCALE)) {
            OshiMaterialTheme {
                Surface(Modifier.fillMaxSize(), color = OshiTheme.background) { Box(Modifier.fillMaxSize()) { content() } }
            }
        }
        try {
            for (f in 1 until 12) { scene.render(f * 50_000_000L); Thread.sleep(40) }
            val image = scene.render(12 * 50_000_000L + 2_000_000_000L)
            target.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally {
            scene.close()
        }
    }
}
