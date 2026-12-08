package com.oshi.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oshi.desktop.i18n.t
import com.oshi.desktop.net.V2ReportClient
import com.oshi.desktop.ui.OshiTheme
import com.oshi.desktop.ui.state.ChannelFeed
import com.oshi.desktop.ui.state.ChatShellModel
import com.oshi.desktop.ui.state.FeedCard
import com.oshi.desktop.ui.state.FeedSnapshot
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * __CHANNEL_FEED_DESKTOP_2026_12_04__ "Feed": the posts of every channel the user is in, newest
 * first, in one stream — beside the chat list, behind its "Chats | Feed" switch.
 *
 * Built on this computer from the journals it already holds ([ChannelFeed] chooses and orders,
 * [ChatShellModel.feedSnapshot] gathers): nothing is sent, nothing is ranked, it works offline.
 * Each card is the channel's OWN post rendering ([MessageBubbleRow] in its channel-card form:
 * quotes, link previews, pictures, polls, reactions), plus the channel's name, "N comments"
 * (the channel's comment thread, when comments are on), "Open channel" and a ⋯ menu (Open
 * channel, Mute in Feed, Report). Reactions offer only what the channel's admins allow (§2.3).
 *
 * Read state is the channel's: opening it marks it read, as the phones do. The Feed itself marks
 * nothing (unread posts carry a dot). Pages of [ChannelFeed.PAGE_SIZE], loaded as the list nears
 * its end, all of it off the UI thread.
 */
@Composable
fun ChannelFeedPane(
    model: ChatShellModel,
    today: LocalDate,
    /** Anything that may have changed the journals (a new state): the Feed is rebuilt from it. */
    revision: Any?,
    onOpenChannel: (groupId: String, postId: String?) -> Unit,
    onDiscover: () -> Unit,
    onReport: (groupId: String, V2ReportClient.Reason, String, Boolean) -> Unit,
    /** __FEED_V2_2026_12_08__ false under the Discover | Following tabs (they name the Feed already). */
    titled: Boolean = true,
) {
    var bump by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf<FeedSnapshot?>(null) }
    var cards by remember { mutableStateOf<List<FeedCard>>(emptyList()) }
    var exhausted by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf<String?>(null) }

    // (Re)build: the same number of cards as already shown, so a refresh never jumps the list.
    LaunchedEffect(revision, bump) {
        delay(if (snapshot == null) 0 else 250)
        val want = cards.size.coerceAtLeast(ChannelFeed.PAGE_SIZE)
        val (snap, first) = withContext(Dispatchers.IO) {
            val s = model.feedSnapshot()
            val entries = ChannelFeed.page(s.channels, null, want)
            s to (entries to model.feedCards(s, entries))
        }
        snapshot = snap
        cards = first.second
        exhausted = first.first.size < want
    }
    val listState = rememberLazyListState()
    val nearEnd by remember { derivedStateOf { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= listState.layoutInfo.totalItemsCount - 6 } }
    LaunchedEffect(nearEnd, cards.size, exhausted) {
        val snap = snapshot ?: return@LaunchedEffect
        if (!nearEnd || exhausted || loadingMore || cards.isEmpty()) return@LaunchedEffect
        loadingMore = true
        val last = cards.last()
        val more = withContext(Dispatchers.IO) {
            val entries = ChannelFeed.page(snap.channels, ChannelFeed.cursorOf(ChannelFeed.Entry(last.channel.groupId, snap.messageOf(last))), ChannelFeed.PAGE_SIZE)
            entries to model.feedCards(snap, entries)
        }
        cards = cards + more.second
        exhausted = more.first.size < ChannelFeed.PAGE_SIZE
        loadingMore = false
    }

    ChannelFeedContent(
        snap = snapshot,
        cards = cards,
        exhausted = exhausted,
        today = today,
        listState = listState,
        reportingKey = reporting,
        titled = titled,
        actions = FeedActions(
            onReact = { card, emoji -> model.reactInChannel(card.channel.groupId, card.row.id, emoji); bump++ },
            onOpenChannel = onOpenChannel,
            onMute = { gid, on -> model.setFeedMuted(gid, on); bump++ },
            onReport = { key -> reporting = key },
            onReportSubmit = onReport,
            onDiscover = onDiscover,
        ),
    )
}

/** What a Feed card can do; the screenshot harness passes no-ops. */
class FeedActions(
    val onReact: (FeedCard, String) -> Unit = { _, _ -> },
    val onOpenChannel: (groupId: String, postId: String?) -> Unit = { _, _ -> },
    val onMute: (groupId: String, muted: Boolean) -> Unit = { _, _ -> },
    /** Open (a card key) or close (null) the report panel under a card. */
    val onReport: (String?) -> Unit = {},
    val onReportSubmit: (groupId: String, V2ReportClient.Reason, String, Boolean) -> Unit = { _, _, _, _ -> },
    val onDiscover: () -> Unit = {},
)

/** The Feed as drawn: header, then the cards (or the empty state). Stateless. */
@Composable
fun ChannelFeedContent(
    snap: FeedSnapshot?,
    cards: List<FeedCard>,
    exhausted: Boolean,
    today: LocalDate,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    reportingKey: String? = null,
    actions: FeedActions = FeedActions(),
    titled: Boolean = true,
) {
    Column(Modifier.fillMaxSize().background(OshiTheme.paneGround)) {
        FeedHeader(snap, titled, onUnmute = { gid -> actions.onMute(gid, false) })
        Hairline()
        when {
            snap == null -> Box(Modifier.fillMaxSize())
            cards.isEmpty() -> FeedEmpty(snap, actions.onDiscover)
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(vertical = OshiTheme.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                items(cards, key = { it.key }) { card ->
                    FeedCardView(
                        card = card,
                        today = today,
                        reporting = reportingKey == card.key,
                        onReact = if (card.channel.reactionsOff) null else { emoji -> actions.onReact(card, emoji) },
                        onOpenChannel = { actions.onOpenChannel(card.channel.groupId, null) },
                        onOpenComments = { actions.onOpenChannel(card.channel.groupId, card.row.id) },
                        onMute = { actions.onMute(card.channel.groupId, true) },
                        onReport = { actions.onReport(card.key) },
                        onReportSubmit = { r, d, b -> actions.onReportSubmit(card.channel.groupId, r, d, b) },
                        onReportClose = { actions.onReport(null) },
                    )
                }
                if (exhausted) item(key = END_OF_FEED) {
                    Text(
                        t("desktop.feed.end"),
                        style = OshiTheme.typography.bodySmall,
                        color = Ink.soft,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(OshiTheme.xl),
                    )
                }
            }
        }
    }
}

/** The stored message behind a card (the cursor needs its time and journal sequence). */
private fun FeedSnapshot.messageOf(card: FeedCard): com.oshi.desktop.store.Message =
    channels.first { it.groupId == card.channel.groupId }.posts.first { it.id == card.row.id }

@Composable
private fun FeedHeader(snap: FeedSnapshot?, titled: Boolean, onUnmute: (String) -> Unit) {
    var manage by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = OshiTheme.xl, vertical = OshiTheme.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            if (titled) Text(t("desktop.feed.switch_feed"), style = OshiTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Ink.strong)
            Text(t("desktop.feed.privacy"), style = OshiTheme.typography.bodySmall, color = Ink.soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val muted = snap?.muted.orEmpty()
        if (muted.isNotEmpty()) Box {
            Row(
                Modifier.clip(OshiTheme.pill).background(OshiTheme.surface).clickable { manage = !manage }
                    .padding(horizontal = OshiTheme.md, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlyphIcon(Glyph.EYE_SLASH, Ink.soft, 14.dp)
                Spacer(Modifier.width(6.dp))
                Text(t("desktop.feed.hidden_count", muted.size) + " · " + t("desktop.feed.manage"), fontSize = 12.sp, color = Ink.strong)
            }
            OshiDropdownMenu(expanded = manage, onDismissRequest = { manage = false }) {
                Text(
                    t("desktop.feed.hidden_title"), style = OshiTheme.typography.labelMedium, color = Ink.soft,
                    modifier = Modifier.padding(horizontal = OshiTheme.md, vertical = OshiTheme.xs),
                )
                for ((gid, name) in muted) {
                    ChromeMenuItem(Glyph.EYE_SLASH, name + " — " + t("desktop.feed.show")) { manage = false; onUnmute(gid) }
                }
            }
        }
    }
}

@Composable
private fun FeedEmpty(snap: FeedSnapshot, onDiscover: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        MascotEmptyState(
            mascot = if (snap.anyChannel) "ok" else "wave",
            title = if (snap.anyChannel) t("desktop.feed.empty_no_posts_title") else t("desktop.feed.empty_title"),
            body = t("desktop.feed.empty_body") + "\n\n" + t("desktop.feed.privacy"),
            modifier = Modifier.padding(top = OshiTheme.xl).widthIn(max = 460.dp),
            action = if (snap.anyChannel) null else (t("pc.groups.discover.title") to onDiscover),
        )
    }
}

@Composable
private fun FeedCardView(
    card: FeedCard,
    today: LocalDate,
    reporting: Boolean,
    onReact: ((String) -> Unit)?,
    onOpenChannel: () -> Unit,
    onOpenComments: () -> Unit,
    onMute: () -> Unit,
    onReport: () -> Unit,
    onReportSubmit: (V2ReportClient.Reason, String, Boolean) -> Unit,
    onReportClose: () -> Unit,
) {
    val row = card.row
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = OshiTheme.xl, vertical = OshiTheme.sm)
            .semantics { contentDescription = t("desktop.feed.post_a11y", card.channel.name, row.stamp) },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.clip(CircleShape).clickable(onClick = onOpenChannel)) {
                GroupAvatar(card.channel.pictureBase64, card.channel.name, card.channel.groupId, 32.dp)
            }
            Spacer(Modifier.width(OshiTheme.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    card.channel.name, style = OshiTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    color = Ink.strong, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(onClick = onOpenChannel),
                )
                Text(
                    DayBreaks.compactStamp(row.stamp, today) + if (row.edited) " · " + t("message.edited") else "",
                    fontSize = 11.sp, color = Ink.soft,
                )
            }
            if (card.unread) {
                Box(
                    Modifier.size(8.dp).clip(CircleShape).background(OshiTheme.brand)
                        .semantics { contentDescription = t("desktop.feed.unread") },
                )
                Spacer(Modifier.width(OshiTheme.sm))
            }
            Box {
                GlyphButton(Glyph.MORE, t("desktop.feed.post_options", card.channel.name), size = 28.dp, glyphSize = 16.dp) { menu = true }
                OshiDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    ChromeMenuItem(Glyph.CHEVRON_RIGHT, t("desktop.feed.open_channel")) { menu = false; onOpenChannel() }
                    ChromeMenuItem(Glyph.BELL_SLASH, t("desktop.feed.mute")) { menu = false; onMute() }
                    ChromeMenuItem(Glyph.FLAG, t("desktop.feed.report"), danger = true) { menu = false; onReport() }
                }
            }
        }
        Spacer(Modifier.height(OshiTheme.xs))
        androidx.compose.runtime.CompositionLocalProvider(LocalAllowedReactions provides card.channel.allowedReactions) {
            MessageBubbleRow(
                row = row,
                grouped = false,
                lastInRun = true,
                wallpaper = WallpaperId.NONE,
                viewOnce = false,
                revealed = false,
                onReveal = {},
                onReact = onReact,
                // The channel's own comments, when they are on (§2.12): the existing side panel.
                belowBubble = row.comments?.takeIf { !row.deleted }?.let { n -> { CommentsBar(n, open = false, inCard = true, onOpen = onOpenComments) } },
                channelPost = true,
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.End) {
            TextAction(t("desktop.feed.open_channel"), onOpenChannel)
        }
        if (reporting) ReportPanel(isGroup = true, alreadyReported = false, onSubmit = onReportSubmit, onClose = onReportClose)
    }
}

/** The LazyColumn key of the "That is everything" row (a constant: a literal there reads as a catalog key to the audit). */
private const val END_OF_FEED = "feed-end-row"
