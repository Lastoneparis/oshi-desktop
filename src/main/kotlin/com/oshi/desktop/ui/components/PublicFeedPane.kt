package com.oshi.desktop.ui.components

import com.oshi.desktop.i18n.catalogKey

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oshi.desktop.feed.FeedCities
import com.oshi.desktop.feed.FeedComment
import com.oshi.desktop.feed.FeedGeo
import com.oshi.desktop.feed.FeedLocation
import com.oshi.desktop.feed.FeedPost
import com.oshi.desktop.feed.FeedRichText
import com.oshi.desktop.feed.FeedTags
import com.oshi.desktop.feed.PendingComment
import com.oshi.desktop.i18n.t
import com.oshi.desktop.ui.OshiTheme
import com.oshi.desktop.ui.state.PublicFeedModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * __FEED_V2_2026_12_08__ "Discover": the public Feed (FEED_V2_SPEC §B.1–B.5, B.7) beside the chat
 * list. Sort (For you · New · Trending), chips (Nearby, followed tags, trending tags, + Interests),
 * post cards, and the comments as a right side panel (Esc closes, Enter sends).
 */
object FeedTokens {
    /** §B.5 `nearbyAccent`: light #0FB59A, dark #3EE0C3. */
    val nearbyLight = Color(0xFF0FB59A)
    val nearbyDark = Color(0xFF3EE0C3)
    val nearby: Color get() = if (OshiTheme.palette.isDark) nearbyDark else nearbyLight
    val nearbyTint: Color get() = nearby.copy(alpha = if (OshiTheme.palette.isDark) 0.10f else 0.07f)
    /** Ink drawn ON the nearby accent (the Join pill): dark green, ≥ 4.5:1 on both accents. */
    val onNearby = Color(0xFF00241D)
}

@Composable
fun PublicFeedPane(m: PublicFeedModel, modifier: Modifier = Modifier) {
    LaunchedEffect(m) { m.start() }
    val listState = rememberLazyListState()
    // Quiet background refresh while visible; newer posts wait behind the pill when scrolled.
    LaunchedEffect(m) {
        while (true) {
            delay(60_000)
            m.refresh(scrolledDown = listState.firstVisibleItemIndex > 0)
        }
    }
    val nearEnd by remember { derivedStateOf { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= listState.layoutInfo.totalItemsCount - 5 } }
    LaunchedEffect(nearEnd, m.posts.size) { if (nearEnd) m.loadMore() }
    LaunchedEffect(m.toast) { if (m.toast != null) { delay(2_500); m.toast = null } }

    Row(modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.fillMaxSize()) {
                DiscoverControls(m)
                Hairline()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    DiscoverBody(m, listState)
                    m.pending?.let { p ->
                        Row(
                            Modifier.align(Alignment.TopCenter).padding(top = OshiTheme.md)
                                .glassFloating(OshiTheme.pill, OshiTheme.brandFill).clip(OshiTheme.pill)
                                .background(OshiTheme.brandFill).focusRing(OshiTheme.pill)
                                .clickable(role = Role.Button) { m.showPending() }
                                .padding(horizontal = OshiTheme.lg, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            GlyphIcon(Glyph.ARROW_UP, Color.White, 14.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(t("desktop.fv2.new_posts") + " · ${p.size}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    m.toast?.let { key ->
                        Text(
                            t(key), color = OshiTheme.background, fontSize = 13.sp,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(OshiTheme.lg).clip(OshiTheme.pill)
                                .background(OshiTheme.textPrimary.copy(alpha = 0.88f)).padding(horizontal = OshiTheme.lg, vertical = OshiTheme.sm),
                        )
                    }
                }
            }
        }
        if (m.comments.open) FeedCommentsPanel(m)
    }
    if (m.interestsOpen) InterestsDialog(m)
    if (m.settingsOpen) FeedSettingsDialog(m)
    if (m.nearbyNoticeOpen) NoticeDialog(t("desktop.fv2.nearby_notice_title"), t("desktop.fv2.nearby_notice_body"), t("desktop.fv2.continue"),
        onConfirm = m::confirmNearbyNotice, onDismiss = { m.nearbyNoticeOpen = false })
    if (m.commentNoticeOpen) NoticeDialog(t("desktop.fv2.first_comment_title"), t("desktop.fv2.first_comment_body"), t("desktop.fv2.post_comment"),
        onConfirm = m::confirmCommentNotice, onDismiss = { m.commentNoticeOpen = false })
}

// ---------------------------------------------------------------------------- controls

@Composable
private fun DiscoverControls(m: PublicFeedModel) {
    Column(Modifier.fillMaxWidth().padding(horizontal = OshiTheme.xl, vertical = OshiTheme.sm), verticalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val sorts = if (m.v2 == false) listOf(PublicFeedModel.Sort.FOR_YOU, PublicFeedModel.Sort.NEW) else PublicFeedModel.Sort.entries
            SegmentedControl(
                options = sorts,
                selected = m.sort,
                label = { when (it) {
                    PublicFeedModel.Sort.FOR_YOU -> t("desktop.fv2.sort_for_you")
                    PublicFeedModel.Sort.NEW -> t("desktop.fv2.sort_new")
                    PublicFeedModel.Sort.TRENDING -> t("desktop.fv2.sort_trending")
                } },
                onSelect = m::chooseSort,
                compact = true,
                modifier = Modifier.widthIn(max = 380.dp),
            )
            Spacer(Modifier.weight(1f))
            GlyphButton(Glyph.ARROW_UP, t("desktop.fv2.refresh")) { m.refresh(scrolledDown = false) }
            GlyphButton(Glyph.MORE, t("desktop.fv2.settings")) { m.settingsOpen = true }
        }
        ChipRow(m)
        m.tag?.let { tag -> TagHeader(m, tag) }
    }
}

@Composable
private fun ChipRow(m: PublicFeedModel) {
    val followed = m.local.profile.followed.sorted()
    val v2 = m.v2 != false
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (v2) FeedChip(t("desktop.fv2.chip_nearby"), selected = m.nearby, glyph = Glyph.MAP_PIN, accent = FeedTokens.nearby, onClick = m::toggleNearby)
        if (v2) {
            for (tag in followed) FeedChip("#$tag", selected = m.tag == tag) { m.filterTag(if (m.tag == tag) null else tag) }
            for (tt in m.trendingTags.filter { it.tag !in followed }.take(12)) FeedChip("#${tt.tag}", selected = m.tag == tt.tag) { m.filterTag(if (m.tag == tt.tag) null else tt.tag) }
        }
        FeedChip(t("desktop.fv2.chip_interests"), selected = false, outline = true) { m.interestsOpen = true }
    }
}

@Composable
private fun FeedChip(label: String, selected: Boolean, glyph: Glyph? = null, accent: Color = OshiTheme.brand, outline: Boolean = false, onClick: () -> Unit) {
    val ink = if (selected) Color.White else if (outline) OshiTheme.brand else Ink.strong
    val fill = if (selected) (if (accent == OshiTheme.brand) OshiTheme.brandFill else accent) else if (outline) Color.Transparent else OshiTheme.surface
    Row(
        Modifier.clip(OshiTheme.pill).background(fill)
            .border(Metrics.hairline, if (selected) Color.Transparent else OshiTheme.separator, OshiTheme.pill)
            .focusRing(OshiTheme.pill).clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = label }
            .padding(horizontal = OshiTheme.md, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        glyph?.let { GlyphIcon(it, if (selected) (if (accent == OshiTheme.brand) Color.White else FeedTokens.onNearby) else accent, 14.dp); Spacer(Modifier.width(4.dp)) }
        Text(label, fontSize = 13.sp, color = if (selected && accent != OshiTheme.brand) FeedTokens.onNearby else ink, maxLines = 1, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun TagHeader(m: PublicFeedModel, tag: String) {
    val following = tag in m.local.profile.followed
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
        Text("#$tag", style = OshiTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Ink.strong, modifier = Modifier.semantics { heading() })
        Text("·", color = Ink.soft)
        Text(
            if (following) t("desktop.fv2.tag_following") else t("desktop.fv2.tag_follow"),
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = if (following) Ink.soft else OshiTheme.brand,
            modifier = Modifier.clip(OshiTheme.pill).focusRing(OshiTheme.pill).clickable(role = Role.Button) { m.followTag(tag, !following) }
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Spacer(Modifier.weight(1f))
        GlyphButton(Glyph.CLOSE, t("desktop.fv2.clear_filter"), size = 28.dp, glyphSize = 14.dp) { m.filterTag(null) }
    }
}

// ---------------------------------------------------------------------------- body

@Composable
private fun DiscoverBody(m: PublicFeedModel, listState: androidx.compose.foundation.lazy.LazyListState) {
    when (m.phase) {
        PublicFeedModel.Phase.LOADING -> Column(
            Modifier.fillMaxSize().padding(vertical = OshiTheme.lg).semantics { contentDescription = t("desktop.fv2.loading") },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { repeat(3) { SkeletonCard() } }
        PublicFeedModel.Phase.OFFLINE -> EmptyNote("sleep", t("desktop.fv2.offline_title"), t("desktop.fv2.offline_body"), t("desktop.fv2.try_again") to m::reload)
        PublicFeedModel.Phase.UNAVAILABLE -> EmptyNote("peek", t("desktop.fv2.unavailable_title"), t("desktop.fv2.unavailable_body"), t("desktop.fv2.try_again") to m::reload)
        PublicFeedModel.Phase.READY -> if (m.posts.isEmpty()) {
            val filtered = m.tag != null || m.nearby
            EmptyNote("wave", t("desktop.fv2.empty_title"), if (filtered) t("desktop.fv2.empty_filter_body") else t("desktop.fv2.empty_feed_body"),
                if (filtered) t("desktop.fv2.clear_filter") to { m.filterTag(null); if (m.nearby) m.toggleNearby() } else null)
        } else LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(vertical = OshiTheme.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = ROW_PRIVACY) {
                Text(t("desktop.fv2.discover_privacy"), fontSize = 12.sp, color = Ink.soft, textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 600.dp).padding(horizontal = OshiTheme.xl, vertical = OshiTheme.xs))
            }
            items(m.posts, key = { it.key }) { p ->
                PublicPostCard(
                    post = p, m = m,
                    selected = m.comments.post?.key == p.key,
                    modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = OshiTheme.xl, vertical = OshiTheme.sm),
                )
            }
            if (m.exhausted) item(key = ROW_END) {
                Text(t("desktop.fv2.end"), style = OshiTheme.typography.bodySmall, color = Ink.soft, modifier = Modifier.padding(OshiTheme.xl))
            } else item(key = ROW_MORE) { SkeletonCard() }
        }
    }
}

@Composable
private fun EmptyNote(mascot: String, title: String, body: String, action: Pair<String, () -> Unit>?) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        MascotEmptyState(mascot = mascot, title = title, body = body, modifier = Modifier.padding(top = OshiTheme.xl).widthIn(max = 460.dp), action = action)
    }
}

@Composable
private fun SkeletonCard() {
    val shade = OshiTheme.textPrimary.copy(alpha = 0.07f)
    Column(
        Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = OshiTheme.xl, vertical = OshiTheme.sm)
            .clip(OshiTheme.radiusMd).background(OshiTheme.background).padding(OshiTheme.lg),
        verticalArrangement = Arrangement.spacedBy(OshiTheme.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(shade))
            Spacer(Modifier.width(OshiTheme.md))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.width(160.dp).height(12.dp).clip(OshiTheme.radiusSm).background(shade))
                Box(Modifier.width(100.dp).height(10.dp).clip(OshiTheme.radiusSm).background(shade))
            }
        }
        Box(Modifier.fillMaxWidth().height(12.dp).clip(OshiTheme.radiusSm).background(shade))
        Box(Modifier.fillMaxWidth(0.7f).height(12.dp).clip(OshiTheme.radiusSm).background(shade))
    }
}

// ---------------------------------------------------------------------------- card (§B.3, §B.5)

/** `now`, `12 min`, `2 h`, `3 d`, then the date. */
@Composable
internal fun feedAgo(ms: Long, now: Long = System.currentTimeMillis()): String {
    val d = (now - ms).coerceAtLeast(0)
    return when {
        d < 60_000 -> t("desktop.fv2.ago_now")
        d < 3_600_000 -> t("desktop.fv2.ago_min", (d / 60_000).toInt())
        d < 86_400_000 -> t("desktop.fv2.ago_h", (d / 3_600_000).toInt())
        d < 7 * 86_400_000L -> t("desktop.fv2.ago_d", (d / 86_400_000).toInt())
        else -> feedDate(ms)
    }
}

internal fun feedDate(ms: Long): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.forLanguageTag(com.oshi.desktop.i18n.Strings.activeTag))
        .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/** 999 · 1.2K · 12K · 1.5M (same compact counts as the phones). */
internal fun compactCount(n: Int): String = when {
    n < 1000 -> "$n"
    n < 10_000 -> String.format(Locale.ROOT, "%.1fK", n / 1000.0).replace(".0K", "K")
    n < 1_000_000 -> "${n / 1000}K"
    else -> String.format(Locale.ROOT, "%.1fM", n / 1_000_000.0).replace(".0M", "M")
}

@Composable
fun PublicPostCard(post: FeedPost, m: PublicFeedModel, modifier: Modifier = Modifier, selected: Boolean = false, inPanel: Boolean = false) {
    val km = m.nearKm(post)
    val near = km != null
    val miles = FeedGeo.usesMiles(Locale.getDefault())
    val shape = OshiTheme.radiusMd
    val border = when {
        near -> FeedTokens.nearby.copy(alpha = 0.6f)
        selected -> OshiTheme.brand.copy(alpha = 0.6f)
        else -> OshiTheme.separator
    }
    val a11y = t("desktop.fv2.post_a11y", post.channel.displayName, feedAgo(post.feedTime))
    Box(
        modifier.clip(shape).background(OshiTheme.background).then(if (near) Modifier.background(FeedTokens.nearbyTint) else Modifier)
            .border(Metrics.hairline.coerceAtLeast(1.dp), border, shape)
            .semantics(mergeDescendants = false) { contentDescription = a11y },
    ) {
        // §B.5 the 2 dp ribbon on the leading edge.
        if (near) Box(Modifier.matchParentSize()) { Box(Modifier.align(Alignment.CenterStart).width(2.dp).fillMaxHeight().background(FeedTokens.nearby)) }
        Column(Modifier.padding(start = OshiTheme.lg, end = OshiTheme.md, top = OshiTheme.md, bottom = OshiTheme.sm)) {
            CardHeader(post, m, km, miles, showJoin = !inPanel)
            Spacer(Modifier.height(OshiTheme.sm))
            if (post.sharedLater) {
                Text(t("desktop.fv2.originally", feedDate(post.createdAt)), fontSize = 12.sp, color = Ink.soft, fontStyle = FontStyle.Italic,
                    modifier = Modifier.padding(bottom = 4.dp))
            }
            Box(Modifier.clickable(enabled = !inPanel, onClickLabel = t("desktop.fv2.comments_title_plain"), indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { m.openComments(post) }) {
                PostBody(post, m, collapsedLines = if (inPanel) Int.MAX_VALUE else 8)
            }
            if (post.media.isNotEmpty()) { Spacer(Modifier.height(OshiTheme.sm)); MediaGrid(post, if (inPanel) 200.dp else 280.dp) }
            CardFooter(post, m, inPanel)
        }
    }
}

@Composable
private fun CardHeader(post: FeedPost, m: PublicFeedModel, km: Double?, miles: Boolean, showJoin: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ChannelAvatar(post, 40.dp)
        Spacer(Modifier.width(OshiTheme.md))
        Column(Modifier.weight(1f)) {
            Text(post.channel.displayName, style = OshiTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Ink.strong,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("@${post.handle} · ${feedAgo(post.feedTime)}" + if (post.editedAt != null) " · " + t("message.edited") else "",
                    fontSize = 12.sp, color = Ink.soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (km != null) NearPill(km, miles)
            }
        }
        if (showJoin) { Spacer(Modifier.width(OshiTheme.sm)); JoinPill(post, m, near = km != null) }
    }
}

@Composable
private fun NearPill(km: Double, miles: Boolean) {
    val whole = FeedGeo.distanceWhole(km, miles)
    val a11y = when {
        whole == 0 && miles -> t("desktop.fv2.near_you_a11y_under_mi")
        whole == 0 -> t("desktop.fv2.near_you_a11y_under_km")
        miles -> t("desktop.fv2.near_you_a11y_mi", whole)
        else -> t("desktop.fv2.near_you_a11y_km", whole)
    }
    Row(
        Modifier.clip(OshiTheme.pill).background(FeedTokens.nearby.copy(alpha = 0.16f)).padding(horizontal = 6.dp, vertical = 1.dp)
            .semantics(mergeDescendants = true) { contentDescription = a11y },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(Glyph.MAP_PIN, FeedTokens.nearby, 11.dp)
        Spacer(Modifier.width(3.dp))
        Text(t("desktop.fv2.near_you", FeedGeo.distanceLabel(km, miles)), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            color = if (OshiTheme.palette.isDark) FeedTokens.nearbyDark else Color(0xFF087A66), maxLines = 1)
    }
}

@Composable
internal fun JoinPill(post: FeedPost, m: PublicFeedModel, near: Boolean) {
    if (m.isMember(post.handle)) {
        Text(t("desktop.fv2.open"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = OshiTheme.brand,
            modifier = Modifier.clip(OshiTheme.pill).border(1.dp, OshiTheme.brand.copy(alpha = 0.6f), OshiTheme.pill).focusRing(OshiTheme.pill)
                .clickable(role = Role.Button) { m.open(post) }.padding(horizontal = OshiTheme.md, vertical = 5.dp))
    } else {
        val fill = if (near) FeedTokens.nearby else OshiTheme.brandFill
        Text(t("desktop.fv2.join"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (near) FeedTokens.onNearby else Color.White,
            modifier = Modifier.clip(OshiTheme.pill).background(fill).focusRing(OshiTheme.pill)
                .clickable(role = Role.Button) { m.join(post) }.padding(horizontal = OshiTheme.md, vertical = 5.dp))
    }
}

@Composable
private fun ChannelAvatar(post: FeedPost, size: androidx.compose.ui.unit.Dp) {
    val bmp = rememberFeedImage(post.channel.avatarUrl, requested = false)
    if (bmp != null) Image(bmp, null, Modifier.size(size).clip(CircleShape), contentScale = ContentScale.Crop)
    else Monogram(post.channel.displayName.removePrefix("@"), "feed:" + post.handle, size)
}

@Composable
private fun PostBody(post: FeedPost, m: PublicFeedModel, collapsedLines: Int) {
    val rich = remember(post.text) { FeedRichText.parse(post.text) }
    val brand = OshiTheme.brand
    val text = remember(rich, brand) {
        buildAnnotatedString {
            append(rich.text)
            for (s in rich.spans) when (s.kind) {
                FeedRichText.Kind.BOLD -> addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), s.start, s.end)
                FeedRichText.Kind.ITALIC -> addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.start, s.end)
                FeedRichText.Kind.LINK -> addLink(LinkAnnotation.Clickable("url:" + s.value, TextLinkStyles(SpanStyle(color = brand))) { m.openUrlFromPost(s.value) }, s.start, s.end)
                FeedRichText.Kind.TAG -> addLink(LinkAnnotation.Clickable("tag:" + s.value, TextLinkStyles(SpanStyle(color = brand, fontWeight = FontWeight.Medium))) { m.filterTag(s.value) }, s.start, s.end)
            }
        }
    }
    var expanded by remember(post.key) { mutableStateOf(false) }
    var overflow by remember(post.key) { mutableStateOf(false) }
    if (text.isEmpty()) return
    Column {
        Text(
            text, style = OshiTheme.typography.bodyLarge, color = Ink.strong,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines, overflow = TextOverflow.Ellipsis,
            onTextLayout = { r -> if (!expanded) overflow = r.hasVisualOverflow },
        )
        if (overflow || expanded) TextAction(if (expanded) t("desktop.fv2.show_less") else t("desktop.fv2.show_more")) { expanded = !expanded }
    }
}

@Composable
private fun MediaGrid(post: FeedPost, maxHeight: androidx.compose.ui.unit.Dp) {
    val media = post.media
    val shape = OshiTheme.radiusSm
    if (media.size == 1) {
        val one = media[0]
        val ratio = ((one.width ?: 4).toFloat() / (one.height ?: 3).coerceAtLeast(1)).coerceIn(0.8f, 2.4f)   // max 4:5 tall
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            val h = minOf(maxWidth / ratio, maxHeight)
            FeedPicture(one.url, 1, 1, Modifier.fillMaxWidth().height(h).clip(shape))
        }
        return
    }
    val shown = media.take(4)
    val extra = media.size - shown.size
    Column(Modifier.widthIn(max = maxHeight * 1.4f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in shown.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (it in row) {
                    val i = media.indexOf(it)
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(shape)) {
                        FeedPicture(it.url, i + 1, media.size, Modifier.fillMaxSize())
                        if (extra > 0 && i == 3) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                            Text("+$extra", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedPicture(url: String, index: Int, total: Int, modifier: Modifier) {
    var requested by remember(url) { mutableStateOf(false) }
    val bmp = rememberFeedImage(url, requested)
    val label = t("desktop.fv2.image_a11y", index, total)
    Box(modifier.background(OshiTheme.textPrimary.copy(alpha = 0.06f)).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp, label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (!FeedImages.autoLoad && !requested) {
            Column(
                Modifier.clip(OshiTheme.radiusSm).focusRing(OshiTheme.radiusSm).clickable(role = Role.Button, onClickLabel = t("desktop.fv2.tap_to_load")) { requested = true }.padding(OshiTheme.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GlyphIcon(Glyph.IMAGE, Ink.soft, 24.dp)
                Text(t("desktop.fv2.tap_to_load"), fontSize = 12.sp, color = Ink.soft)
            }
        } else GlyphIcon(Glyph.IMAGE, Ink.soft.copy(alpha = 0.4f), 24.dp)
    }
}

@Composable
private fun CardFooter(post: FeedPost, m: PublicFeedModel, inPanel: Boolean) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = OshiTheme.sm), verticalAlignment = Alignment.CenterVertically) {
        Text("👁 " + compactCount(post.views), fontSize = 12.sp, color = Ink.soft,
            modifier = Modifier.semantics { contentDescription = t("desktop.fv2.views_a11y", compactCount(post.views)) })
        Spacer(Modifier.width(OshiTheme.lg))
        if (m.commentsAvailable(post) && post.channel.commentsEnabled != false) {
            val n = post.commentCount ?: 0
            Row(
                Modifier.clip(OshiTheme.pill).focusRing(OshiTheme.pill).clickable(enabled = !inPanel, role = Role.Button) { m.openComments(post) }
                    .semantics(mergeDescendants = true) { contentDescription = t("desktop.fv2.comments_a11y", n) }
                    .padding(horizontal = 6.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CommentsMark(14.dp, color = Ink.soft)
                Spacer(Modifier.width(4.dp))
                Text(compactCount(n), fontSize = 12.sp, color = Ink.soft)
            }
        }
        Spacer(Modifier.weight(1f))
        if (post.url != null) GlyphButton(Glyph.LINK, t("desktop.fv2.share") + " — " + t("desktop.fv2.share_hint"), size = 30.dp, glyphSize = 16.dp) { m.share(post) }
        Box {
            GlyphButton(Glyph.MORE, t("desktop.fv2.post_options"), size = 30.dp, glyphSize = 16.dp) { menu = true }
            OshiDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                post.url?.let { u ->
                    ChromeMenuItem(Glyph.COPY, t("desktop.fv2.copy_link")) { menu = false; m.share(post) }
                    ChromeMenuItem(Glyph.GLOBE, t("desktop.fv2.open_web")) { menu = false; m.openUrlFromPost(u) }
                }
                ChromeMenuItem(Glyph.EYE_SLASH, t("desktop.fv2.hide_channel")) { menu = false; m.hideChannel(post.handle, true) }
                // §B.3: no report endpoint for posts in v2 → the report is the local hide.
                ChromeMenuItem(Glyph.FLAG, t("desktop.fv2.report_post"), danger = true) { menu = false; m.hideChannel(post.handle, true) }
            }
        }
    }
}

// ---------------------------------------------------------------------------- comments panel (§B.4)

@Composable
fun FeedCommentsPanel(m: PublicFeedModel) {
    val c = m.comments
    val post = c.post ?: return
    val focus = remember { FocusRequester() }
    Row(
        Modifier.fillMaxHeight().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) {
                if (c.replyTo != null) c.replyTo = null else m.closeComments()
                true
            } else false
        },
    ) {
        Box(Modifier.width(Metrics.hairline).fillMaxHeight().background(OshiTheme.separator))
        Column(Modifier.width(400.dp).fillMaxHeight().background(OshiTheme.background)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = OshiTheme.lg, end = OshiTheme.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CommentsMark(20.dp, Modifier.padding(end = OshiTheme.sm))
                val n = c.count
                Text(if (n != null) t("desktop.fv2.comments_title", n) else t("desktop.fv2.comments_title_plain"),
                    style = OshiTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Ink.strong, maxLines = 1,
                    modifier = Modifier.weight(1f).semantics { heading() })
                JoinPill(post, m, near = m.nearKm(post) != null)
                GlyphButton(Glyph.CLOSE, t("common.close"), shortcut = "Esc", onClick = m::closeComments)
            }
            Hairline()
            val top = m.visibleComments().filter { it.replyTo == null }
            val replies = m.visibleComments().filter { it.replyTo != null }.groupBy { it.replyTo }
            val pending = m.pendingFor(post)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(OshiTheme.md)) {
                item(key = ROW_POST) { PublicPostCard(post, m, Modifier.fillMaxWidth(), inPanel = true) }
                item(key = ROW_DIV) { Spacer(Modifier.height(OshiTheme.md)) }
                when {
                    !c.available -> item(key = ROW_NA) { PanelNote(t("desktop.fv2.comments_unavailable")) }
                    c.loading && c.list.isEmpty() -> item(key = ROW_LOAD) { PanelNote(t("desktop.fv2.loading")) }
                    top.isEmpty() && pending.isEmpty() && c.enabled -> item(key = ROW_EMPTY) { PanelNote(t("desktop.fv2.comments_empty")) }
                }
                for (parent in top) {
                    item(key = parent.id) { CommentRow(m, post, parent, indent = false) }
                    for (r in replies[parent.id].orEmpty()) item(key = r.id) { CommentRow(m, post, r, indent = true) }
                    for (p in pending.filter { it.replyTo == parent.id }) item(key = p.clientId) { PendingRow(m, p, indent = true) }
                }
                for (p in pending.filter { it.replyTo == null || top.none { t -> t.id == it.replyTo } }) item(key = p.clientId) { PendingRow(m, p, indent = p.replyTo != null) }
                c.error?.let { e -> item(key = ROW_ERR) { PanelNote(t(e)) } }
            }
            Hairline()
            if (!c.available) Unit
            else if (!c.enabled) {
                Box(Modifier.fillMaxWidth().background(OshiTheme.surface).padding(OshiTheme.lg), contentAlignment = Alignment.Center) {
                    Text(t("desktop.fv2.comments_off"), color = Ink.soft, fontSize = 13.sp)
                }
            } else {
                c.replyTo?.let { q ->
                    Row(Modifier.fillMaxWidth().background(OshiTheme.surfaceElevated).padding(horizontal = OshiTheme.lg, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(t("desktop.fv2.replying_to", q.authorName ?: "…"), fontSize = 12.sp, color = OshiTheme.brand, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        GlyphButton(Glyph.CLOSE, t("common.cancel"), size = 26.dp, glyphSize = 12.dp) { c.replyTo = null }
                    }
                }
                Column(Modifier.fillMaxWidth().background(OshiTheme.surface).padding(OshiTheme.md)) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
                        DraftField(
                            draft = c.draft, busy = false, onDraft = { c.draft = it.take(4000) },
                            onEnter = { m.send() }, modifier = Modifier.weight(1f),
                            placeholder = t("desktop.fv2.comment_hint"), focusRequester = focus,
                        )
                        SendButton(canSend = c.draft.isNotBlank(), busy = false, onSend = { m.send() })
                    }
                    Text(t("desktop.fv2.comment_as", m.commenterName()), fontSize = 11.sp, color = Ink.soft, modifier = Modifier.padding(top = 4.dp, start = 4.dp))
                }
                LaunchedEffect(post.key, c.replyTo?.id) { runCatching { focus.requestFocus() } }
            }
        }
    }
    c.reporting?.let { target -> ReportCommentDialog(onPick = { m.reportComment(target, it) }, onDismiss = { c.reporting = null }) }
    c.banning?.let { target ->
        OshiAlertDialog(
            onDismissRequest = { c.banning = null },
            title = { Text(t("desktop.fv2.ban_confirm_title"), style = OshiTheme.typography.titleMedium, color = OshiTheme.textPrimary) },
            text = { Text(t("desktop.fv2.ban_confirm_body"), color = Ink.strong, modifier = Modifier.widthIn(max = 420.dp)) },
            confirmButton = { TextButton(onClick = { m.banAuthor(target) }) { Text(t("desktop.fv2.ban_author"), color = OshiTheme.danger, fontWeight = FontWeight.SemiBold) } },
            dismissButton = { TextButton(onClick = { c.banning = null }) { Text(t("common.cancel"), color = OshiTheme.textPrimary) } },
        )
    }
}

@Composable
private fun PanelNote(text: String) {
    Text(text, color = Ink.soft, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(OshiTheme.xl))
}

@Composable
private fun CommentRow(m: PublicFeedModel, post: FeedPost, c: FeedComment, indent: Boolean) {
    var menu by remember(c.id) { mutableStateOf(false) }
    val mod = m.canModerate(post)
    Row(Modifier.fillMaxWidth().padding(start = if (indent) 40.dp else 0.dp, top = 6.dp, bottom = 6.dp)) {
        if (c.placeholder || c.hidden) {
            Text(if (c.placeholder) t("desktop.fv2.comment_deleted") else t("desktop.fv2.hidden_after_reports"),
                fontSize = 13.sp, fontStyle = FontStyle.Italic, color = Ink.soft, modifier = Modifier.weight(1f).padding(vertical = 4.dp))
            if (c.hidden && !c.placeholder && mod) TextAction(t("desktop.fv2.restore")) { m.restoreComment(c) }
            return@Row
        }
        Monogram(c.authorName ?: "?", "fa:" + (c.authorId ?: c.id), if (indent) 26.dp else 32.dp)
        Spacer(Modifier.width(OshiTheme.sm))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(c.authorName ?: "…", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink.strong, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                if (c.admin) Text(t("desktop.fv2.admin_badge"), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = OshiTheme.brand,
                    modifier = Modifier.clip(OshiTheme.pill).background(OshiTheme.brand.copy(alpha = 0.12f)).padding(horizontal = 6.dp, vertical = 1.dp))
                Text(feedAgo(c.createdAt), fontSize = 11.sp, color = Ink.soft)
            }
            Text(c.text, fontSize = 14.sp, color = Ink.strong, modifier = Modifier.padding(top = 2.dp))
            if (!indent && m.comments.enabled) TextAction(t("desktop.fv2.reply")) { m.comments.replyTo = c }
        }
        Box {
            GlyphButton(Glyph.MORE, t("a11y.more_options"), size = 26.dp, glyphSize = 14.dp) { menu = true }
            OshiDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                ChromeMenuItem(Glyph.COPY, t("desktop.fv2.copy")) { menu = false; m.copyText(c.text) }
                if (m.comments.enabled) ChromeMenuItem(Glyph.REPLY, t("desktop.fv2.reply")) { menu = false; m.comments.replyTo = c }
                if (m.isMine(c) || mod) ChromeMenuItem(Glyph.TRASH, t("desktop.fv2.delete"), danger = true) { menu = false; m.deleteComment(c) }
                if (!m.isMine(c)) {
                    ChromeMenuItem(Glyph.FLAG, t("desktop.fv2.report")) { menu = false; m.comments.reporting = c }
                    ChromeMenuItem(Glyph.BLOCK, t("desktop.fv2.block_author")) { menu = false; m.blockAuthor(c) }
                    if (mod) ChromeMenuItem(Glyph.BLOCK, t("desktop.fv2.ban_author"), danger = true) { menu = false; m.comments.banning = c }
                }
            }
        }
    }
}

@Composable
private fun PendingRow(m: PublicFeedModel, p: PendingComment, indent: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = if (indent) 40.dp else 0.dp, top = 6.dp, bottom = 6.dp)) {
        Monogram(p.name, "fa:" + m.myAuthorId(), if (indent) 26.dp else 32.dp)
        Spacer(Modifier.width(OshiTheme.sm))
        Column(Modifier.weight(1f)) {
            Text(p.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink.strong)
            Text(p.text, fontSize = 14.sp, color = Ink.strong.copy(alpha = 0.7f), modifier = Modifier.padding(top = 2.dp))
            if (p.failed == null) Text(t("desktop.fv2.sending"), fontSize = 11.sp, color = Ink.soft)
            else Row(horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm), verticalAlignment = Alignment.CenterVertically) {
                Text(t("desktop.fv2.send_failed") + " · " + t(m.errorKey(p.failed)), fontSize = 11.sp, color = OshiTheme.danger, modifier = Modifier.weight(1f, fill = false))
                TextAction(t("desktop.fv2.retry_send")) { m.retryPending(p.clientId) }
                TextAction(t("desktop.fv2.discard")) { m.discardPending(p.clientId) }
            }
        }
    }
}

@Composable
private fun ReportCommentDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    OshiAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t("desktop.fv2.report_title"), style = OshiTheme.typography.titleMedium, color = OshiTheme.textPrimary) },
        text = {
            Column(Modifier.widthIn(min = 300.dp)) {
                for ((wire, key) in listOf("spam" to catalogKey("desktop.fv2.reason_spam"), "abuse" to catalogKey("desktop.fv2.reason_abuse"),
                    "illegal" to catalogKey("desktop.fv2.reason_illegal"), "other" to catalogKey("desktop.fv2.reason_other"))) {
                    Text(t(key), fontSize = 14.sp, color = Ink.strong, modifier = Modifier.fillMaxWidth().clip(OshiTheme.radiusSm)
                        .focusRing(OshiTheme.radiusSm).clickable(role = Role.Button) { onPick(wire) }.padding(OshiTheme.md))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(t("common.cancel"), color = OshiTheme.textPrimary) } },
    )
}

// ---------------------------------------------------------------------------- dialogs

@Composable
private fun NoticeDialog(title: String, body: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    OshiAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = OshiTheme.typography.titleMedium, color = OshiTheme.textPrimary) },
        text = { Text(body, style = OshiTheme.typography.bodyMedium, color = Ink.strong, modifier = Modifier.widthIn(max = 440.dp)) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = OshiTheme.brand, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t("common.cancel"), color = OshiTheme.textPrimary) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InterestsDialog(m: PublicFeedModel) {
    var picked by remember { mutableStateOf(m.local.profile.followed) }
    var custom by remember { mutableStateOf("") }
    OshiAlertDialog(
        onDismissRequest = { m.skipInterests() },
        title = {
            Column {
                Text(t("desktop.fv2.interests_title"), style = OshiTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = OshiTheme.textPrimary)
                Text(t("desktop.fv2.interests_body"), style = OshiTheme.typography.bodySmall, color = Ink.soft)
            }
        },
        text = {
            Column(Modifier.width(500.dp), verticalArrangement = Arrangement.spacedBy(OshiTheme.md)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val extra = picked.filter { it !in FeedTags.STARTER_TOPICS }.sorted()
                    for (slug in FeedTags.STARTER_TOPICS + extra) {
                        val label = if (slug in FeedTags.STARTER_TOPICS) topicLabel(slug) else "#$slug"
                        FeedChip(label, selected = slug in picked) { picked = if (slug in picked) picked - slug else picked + slug }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
                    FeedField(custom, t("desktop.fv2.interests_custom"), Modifier.weight(1f), onEnter = {
                        FeedTags.fromInput(custom)?.let { picked = picked + it; custom = "" }
                    }) { custom = it.take(40) }
                    GlyphButton(Glyph.PLUS, t("desktop.fv2.interests_custom")) {
                        FeedTags.fromInput(custom)?.let { picked = picked + it; custom = "" }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { m.saveInterests(picked) }) { Text(t("desktop.fv2.interests_save"), color = OshiTheme.brand, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = { m.skipInterests() }) { Text(t("desktop.fv2.interests_skip"), color = OshiTheme.textPrimary) } },
    )
}

@Composable
fun topicLabel(slug: String): String = when (slug) {
    "news" -> t("desktop.fv2.topic.news"); "tech" -> t("desktop.fv2.topic.tech"); "privacy" -> t("desktop.fv2.topic.privacy")
    "crypto" -> t("desktop.fv2.topic.crypto"); "finance" -> t("desktop.fv2.topic.finance"); "science" -> t("desktop.fv2.topic.science")
    "sport" -> t("desktop.fv2.topic.sport"); "music" -> t("desktop.fv2.topic.music"); "art" -> t("desktop.fv2.topic.art")
    "gaming" -> t("desktop.fv2.topic.gaming"); "humour" -> t("desktop.fv2.topic.humour"); "education" -> t("desktop.fv2.topic.education")
    "travel" -> t("desktop.fv2.topic.travel"); "food" -> t("desktop.fv2.topic.food"); "events" -> t("desktop.fv2.topic.events")
    "local" -> t("desktop.fv2.topic.local")
    else -> "#$slug"
}

@Composable
internal fun FeedField(value: String, placeholder: String, modifier: Modifier = Modifier, onEnter: () -> Unit = {}, onChange: (String) -> Unit) {
    Box(
        modifier.clip(OshiTheme.radiusSm).background(OshiTheme.surface)
            .border(Metrics.hairline, OshiTheme.separator.atMostAlpha(0.6f), OshiTheme.radiusSm)
            .padding(horizontal = OshiTheme.md, vertical = OshiTheme.sm),
    ) {
        if (value.isEmpty()) Text(placeholder, style = OshiTheme.typography.bodyMedium, color = Ink.soft)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = OshiTheme.typography.bodyMedium.copy(color = Ink.strong),
            cursorBrush = SolidColor(OshiTheme.brand),
            modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { onEnter(); true } else false
            },
        )
    }
}

/** A city picker shared by the Feed settings and the Publish sheet: built-in list or pasted coordinates. */
@Composable
internal fun CityPicker(current: String?, onPick: (FeedLocation) -> Unit) {
    var q by remember { mutableStateOf("") }
    val hits = remember(q) { FeedCities.search(q) }
    val coords = remember(q) { com.oshi.desktop.ui.state.Coordinates.parse(q) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FeedField(q, current?.let { t("desktop.fv2.location_current", it) } ?: t("desktop.fv2.location_city_hint"), Modifier.fillMaxWidth(),
            onEnter = { hits.firstOrNull()?.let { onPick(FeedLocation.of(it.name, it.lat, it.lon)); q = "" } }) { q = it.take(80) }
        for (c in hits) {
            Text(c.label, fontSize = 14.sp, color = Ink.strong, modifier = Modifier.fillMaxWidth().clip(OshiTheme.radiusSm).focusRing(OshiTheme.radiusSm)
                .clickable(role = Role.Button) { onPick(FeedLocation.of(c.name, c.lat, c.lon)); q = "" }.padding(horizontal = OshiTheme.md, vertical = 6.dp))
        }
        if (coords != null) Text(t("desktop.fv2.location_coords") + " · " + com.oshi.desktop.ui.state.Coordinates.format(coords.first, coords.second),
            fontSize = 14.sp, color = OshiTheme.brand, modifier = Modifier.fillMaxWidth().clip(OshiTheme.radiusSm)
                .clickable(role = Role.Button) { onPick(FeedLocation.of(null, coords.first, coords.second)); q = "" }.padding(horizontal = OshiTheme.md, vertical = 6.dp))
        if (q.length >= 2 && hits.isEmpty() && coords == null) Text(t("desktop.fv2.location_none"), fontSize = 12.sp, color = Ink.soft)
    }
}

@Composable
fun FeedSettingsDialog(m: PublicFeedModel) {
    val loc = m.local.location
    OshiAlertDialog(
        onDismissRequest = { m.settingsOpen = false },
        title = { Text(t("desktop.fv2.settings"), style = OshiTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = OshiTheme.textPrimary) },
        text = {
            Column(Modifier.width(460.dp), verticalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
                Text(t("desktop.fv2.location_title"), style = OshiTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Ink.strong)
                SegmentedControl(
                    options = listOf(false, true), selected = loc.on,
                    label = { if (it) (loc.name?.let { n -> t("desktop.fv2.location_current", n) } ?: t("desktop.fv2.location_city")) else t("desktop.fv2.location_off") },
                    onSelect = { on -> if (!on) m.setLocation(FeedLocation.OFF) }, compact = true,
                )
                CityPicker(loc.name) { m.setLocation(it) }
                Text(t("desktop.fv2.location_no_gps"), fontSize = 12.sp, color = Ink.soft)
                Hairline(Modifier.padding(vertical = OshiTheme.xs))
                val hidden = m.local.hiddenChannels.sorted()
                if (hidden.isNotEmpty()) {
                    Text(t("desktop.fv2.hidden_channels", hidden.size), style = OshiTheme.typography.labelLarge, color = Ink.strong)
                    for (h in hidden) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("@$h", fontSize = 14.sp, color = Ink.strong, modifier = Modifier.weight(1f))
                        TextAction(t("desktop.fv2.unhide")) { m.hideChannel(h, false) }
                    }
                }
                val blocked = m.local.blockedAuthors.size
                if (blocked > 0) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("desktop.fv2.blocked_authors", blocked), fontSize = 14.sp, color = Ink.strong, modifier = Modifier.weight(1f))
                    TextAction(t("desktop.fv2.unblock_all")) { m.unblockAll() }
                }
            }
        },
        confirmButton = { TextButton(onClick = { m.settingsOpen = false }) { Text(t("common.done"), color = OshiTheme.brand, fontWeight = FontWeight.SemiBold) } },
    )
}

// LazyColumn row keys (constants: a literal there reads as a catalog key to the audit).
private const val ROW_PRIVACY = "feedv2-row-privacy"
private const val ROW_END = "feedv2-row-end"
private const val ROW_MORE = "feedv2-row-more"
private const val ROW_POST = "feedv2-row-post"
private const val ROW_DIV = "feedv2-row-div"
private const val ROW_NA = "feedv2-row-na"
private const val ROW_LOAD = "feedv2-row-load"
private const val ROW_EMPTY = "feedv2-row-empty"
private const val ROW_ERR = "feedv2-row-err"
