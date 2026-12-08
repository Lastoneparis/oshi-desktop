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
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.oshi.desktop.ui.components.ChannelFeedContent
import com.oshi.desktop.ui.components.ConversationFilter
import com.oshi.desktop.ui.components.ConversationListPane
import com.oshi.desktop.ui.components.DestinationStrip
import com.oshi.desktop.ui.components.FirstRunGuide
import com.oshi.desktop.ui.components.Hairline
import com.oshi.desktop.ui.components.NewPane
import com.oshi.desktop.ui.components.NoConversationPane
import com.oshi.desktop.ui.components.Tour
import com.oshi.desktop.ui.components.TourLayer
import com.oshi.desktop.ui.components.TourLessonPickerDialog
import com.oshi.desktop.ui.components.tourTarget
import com.oshi.desktop.ui.state.ChannelFeed
import com.oshi.desktop.ui.state.ContactRow
import com.oshi.desktop.ui.state.ConversationKind
import com.oshi.desktop.ui.state.ConversationRow
import com.oshi.desktop.ui.state.Destination
import com.oshi.desktop.ui.state.FeedCard
import com.oshi.desktop.ui.state.FeedChannelInfo
import com.oshi.desktop.ui.state.FeedSnapshot
import com.oshi.desktop.ui.state.Lesson
import com.oshi.desktop.ui.state.MessageRow
import com.oshi.desktop.ui.state.Pane
import com.oshi.desktop.ui.state.QuoteRow
import com.oshi.desktop.ui.state.ReactorGroup
import com.oshi.desktop.ui.state.ShellState
import com.oshi.desktop.ui.state.TourTarget
import java.io.File
import java.time.LocalDate
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * __INTERACTIVE_TOUR_DESKTOP_2026_12_04__ / __CHANNEL_FEED_DESKTOP_2026_12_04__ Contact sheets of
 * the "Show me" tour (the coach mark over the REAL panes, driven through [Tour.tick] exactly as the
 * window drives it) and of the Feed. A TOOL, gated like `MascotScreens`:
 *
 *     OSHI_RENDER_TOURFEED=1 OSHI_SHOTS_DIR=/some/dir ./gradlew test --tests 'com.oshi.desktop.ui.TourFeedScreens'
 *
 * The rows are fabricated demo data; no account is touched.
 */
class TourFeedScreens {
    private val W = 1180
    private val H = 780
    private val SCALE = 2f

    @Test
    fun render() {
        assumeTrue(System.getenv("OSHI_RENDER_TOURFEED") == "1")
        val out = File(System.getenv("OSHI_SHOTS_DIR") ?: "build/screens/tourfeed").apply { mkdirs() }
        com.oshi.desktop.i18n.Strings.activeTag = System.getenv("OSHI_RENDER_LANG") ?: "en"

        // ---------------------------------------------------------------- tour
        FirstRunGuide.completedLessons.value = setOf(Lesson.ADD_SOMEONE)
        shot(File(out, "tour-01-lesson-picker.png")) { Shell(Destination.MESSAGES); TourLessonPickerDialog(onDismiss = {}) }

        ChatListSettings.overrideForRender(true)
        tour(File(out, "tour-02-price-open-a-chat.png"), Lesson.SEND_PRICE) { Shell(Destination.MESSAGES) }
        tour(File(out, "tour-03-add-new-pane.png"), Lesson.ADD_SOMEONE) { Shell(Destination.NEW) }
        tour(File(out, "tour-04-group-merged-compose.png"), Lesson.CREATE_GROUP) { Shell(Destination.MESSAGES) }
        ChatListSettings.overrideForRender(false)
        tour(File(out, "tour-05-group-split-name.png"), Lesson.CREATE_GROUP, merged = false) { Shell(Destination.MESSAGES, half = ConversationFilter.Half.GROUPS) }
        ChatListSettings.overrideForRender(true)
        tour(File(out, "tour-06-ai-tab.png"), Lesson.USE_AI) { Shell(Destination.MESSAGES) }
        // A nudge (a click outside the spotlight) and the finish card.
        tour(File(out, "tour-07-nudged.png"), Lesson.SEND_PRICE, nudge = true) { Shell(Destination.MESSAGES) }
        tour(File(out, "tour-08-finish.png"), Lesson.ADD_SOMEONE, nexts = 3) { Shell(Destination.NEW) }
        tour(File(out, "tour-09-needs-a-chat.png"), Lesson.SHARE_CONTACT, late = true) { Shell(Destination.MESSAGES, conversations = emptyList()) }
        Tour.resetForTest()

        // ---------------------------------------------------------------- feed
        shot(File(out, "feed-01-window.png")) {
            Shell(Destination.MESSAGES, feed = true) { ChannelFeedContent(feedSnapshot(), feedCards(), exhausted = true, today = LocalDate.now()) }
        }
        shot(File(out, "feed-02-empty.png")) {
            Shell(Destination.MESSAGES, feed = true) {
                ChannelFeedContent(FeedSnapshot.EMPTY, emptyList(), exhausted = true, today = LocalDate.now())
            }
        }
        shot(File(out, "feed-03-no-posts-some-muted.png")) {
            Shell(Destination.MESSAGES, feed = true) {
                ChannelFeedContent(FeedSnapshot.EMPTY.copy(anyChannel = true, muted = listOf("g1" to "OSHI News")), emptyList(), exhausted = true, today = LocalDate.now())
            }
        }
    }

    // ------------------------------------------------------------------------ the window

    @Composable
    private fun Shell(
        destination: Destination,
        half: ConversationFilter.Half = ConversationFilter.Half.MESSAGES,
        feed: Boolean = false,
        conversations: List<ConversationRow> = demoRows(),
        right: (@Composable () -> Unit)? = null,
    ) {
        val state = demoState(destination, conversations)
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().padding(vertical = OshiTheme.sm)) {
                DestinationStrip(
                    options = destinationLabels(),
                    selectedIndex = listOf(Destination.MESSAGES, Destination.AI, Destination.NEW, Destination.PLACES, Destination.MORE).indexOf(destination),
                    onSelect = {},
                    itemModifier = { i -> when (i) { 1 -> Modifier.tourTarget(TourTarget.DEST_AI); 2 -> Modifier.tourTarget(TourTarget.DEST_NEW); else -> Modifier } },
                )
            }
            Hairline()
            if (destination == Destination.NEW) {
                NewPane(state = state, onStartConversation = {}, onCopy = {}, onPickQrImage = { null })
            } else Row(Modifier.fillMaxSize()) {
                ConversationListPane(
                    state = state, query = "", onQuery = {}, half = half, onHalf = {}, onSelect = {}, onShow = {},
                    today = LocalDate.now(), feedMode = feed, onFeedMode = {},
                )
                Box(Modifier.width(1.dp).fillMaxHeight().background(OshiTheme.separator))
                Box(Modifier.weight(1f).fillMaxSize()) { if (right != null) right() else NoConversationPane(state) }
            }
        }
    }

    private fun tour(
        target: File, lesson: Lesson, merged: Boolean = true, nudge: Boolean = false, nexts: Int = 0, late: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        Tour.resetForTest()
        Tour.start(lesson, merged, now = 0L)
        var clock = 0L
        render(target, frames = 14, between = { f ->
            clock += if (late && f == 3) 10_000L else 150L
            Tour.tick(clock)
            if (f == 5) repeat(nexts) { Tour.next(clock); Tour.tick(clock) }
            if (nudge && f == 6) Tour.nudge()
        }) {
            content()
            TourLayer(onGoToChats = {}, ticking = false)
        }
    }

    private fun shot(target: File, content: @Composable () -> Unit) = render(target, frames = 4, between = {}, content = content)

    private fun render(target: File, frames: Int, between: (Int) -> Unit, content: @Composable () -> Unit) {
        val scene = ImageComposeScene(width = (W * SCALE).toInt(), height = (H * SCALE).toInt(), density = Density(SCALE)) {
            OshiMaterialTheme {
                Surface(Modifier.fillMaxSize(), color = OshiTheme.background) { Box(Modifier.fillMaxSize()) { content() } }
            }
        }
        try {
            for (f in 1 until frames) { scene.render(f * 50_000_000L); between(f); Thread.sleep(20) }
            val image = scene.render(frames * 50_000_000L + 2_000_000_000L)
            target.writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally {
            scene.close()
        }
    }

    // ------------------------------------------------------------------------ fabricated data

    private val me = "3q2+7wAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
    private fun addr(c: Char) = c.toString().repeat(43) + "="
    private val safety = "12345 67890 12345 67890 12345 67890 12345 67890 12345 67890 12345 67890"

    private fun demoRows() = listOf(
        row("grp-news", "OSHI News", "New: the Feed on the desktop", 3, ConversationKind.GROUP),
        row(addr('a'), "Alice", "See you at the station at 6", 2, ConversationKind.DIRECT),
        row(addr('b'), "Bob", "Thanks for the map!", 0, ConversationKind.DIRECT),
        row("grp-weekend", "Weekend plans", "Charlie: bringing the maps", 1, ConversationKind.GROUP),
    )

    private fun row(id: String, label: String, preview: String, unread: Int, kind: ConversationKind) = ConversationRow(
        id = id, label = label, kind = kind, messageCount = 4, lastActivityMs = System.currentTimeMillis() - 600_000,
        lastActivity = "11:12", preview = preview, unread = unread,
    )

    private fun demoState(destination: Destination, conversations: List<ConversationRow>) = ShellState(
        selfAddress = me, selfAddressShort = "3q2+7w…", displayName = "Hugo", relayUrl = "https://oshi-messenger.com",
        gateOpen = true, gateAnswered = true, deliveryReceiptsEnabled = true, readReceiptsEnabled = true, syncNotice = null,
        destination = destination,
        contacts = listOf(
            ContactRow(addr('a'), "aaaa…", "Alice", true, false, safety),
            ContactRow(addr('b'), "bbbb…", "Bob", false, false, safety),
        ),
        scheduled = emptyList(), shareText = "Add me on OSHI: oshi://add?key=$me", pane = Pane.CONVERSATION,
        conversations = conversations, selectedId = null, thread = null, draft = "", busy = false, notice = null,
    )

    private fun channel(id: String, name: String, comments: Boolean, allowed: List<String>? = null) = FeedChannelInfo(
        groupId = id, name = name, pictureBase64 = null, reactionsOff = false, allowedReactions = allowed,
        commentCounts = if (comments) emptyMap() else null,
    )

    private fun post(id: String, body: String, stamp: String, reactions: List<String> = emptyList(), comments: Int? = null, quote: QuoteRow? = null) =
        MessageRow(
            id = id, fromMe = false, who = "Admin", body = body, attachment = null, stamp = stamp, status = null,
            failed = false, edited = false, deleted = false, reactions = reactions.joinToString(""), reactionKeys = reactions,
            reactors = reactions.map { ReactorGroup(it, listOf("Alice", "Bob")) }, comments = comments, quote = quote,
        )

    private fun feedSnapshot() = FeedSnapshot(
        channels = emptyList<ChannelFeed.Channel>(), info = emptyMap(), unreadIds = emptySet(), anyChannel = true,
        muted = listOf("grp-sport" to "Sport scores"),
    )

    private fun feedCards(): List<FeedCard> {
        val news = channel("grp-news", "OSHI News", comments = true)
        val market = channel("grp-market", "Market notes", comments = false, allowed = listOf("👍", "🔥"))
        val city = channel("grp-city", "City hall", comments = true)
        return listOf(
            FeedCard("n1", news, post("n1", "The Feed is here: every channel you follow, newest first, built on this computer. https://oshi-messenger.com", "11:42", listOf("👍", "🔥"), comments = 12), unread = true),
            FeedCard("m1", market, post("m1", "Opening bell: @BTC and @AAPL both up this morning.", "11:30", listOf("🔥")), unread = true),
            FeedCard("c1", city, post("c1", "Road works on the north bridge until Friday. Use the river path.", "10:05", comments = 0,
                quote = QuoteRow("c0", "City hall", "Bridge inspection planned this week")), unread = false),
            FeedCard("n0", news, post("n0", "Desktop 1.6.9 is out with the in-chat QR scanner.", "Yesterday", comments = 3), unread = false),
        )
    }
}
