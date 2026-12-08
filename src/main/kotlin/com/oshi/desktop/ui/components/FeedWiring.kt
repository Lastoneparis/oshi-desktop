package com.oshi.desktop.ui.components

import com.oshi.desktop.i18n.catalogKey

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oshi.desktop.app.OshiClient
import com.oshi.desktop.feed.FeedApi
import com.oshi.desktop.feed.FeedStore
import com.oshi.desktop.i18n.t
import com.oshi.desktop.ui.OshiTheme
import com.oshi.desktop.ui.state.ChatShellModel
import com.oshi.desktop.ui.state.FeedBridge
import com.oshi.desktop.ui.state.PublicFeedModel
import kotlinx.coroutines.delay

/**
 * __FEED_V2_2026_12_08__ The live client behind the Feed UI: the Discover model's host, the
 * "Post to Feed" toggle, the "Publish in Feed" sheet and the "Posted to Feed · View" snackbar.
 */
object FeedWiring {

    fun host(client: OshiClient, model: ChatShellModel, copy: (String) -> Unit, openUrl: (String) -> Unit, onOpenChannel: () -> Unit) =
        object : PublicFeedModel.Host {
            override val api: FeedApi get() = client.feedApi
            override val store: FeedStore get() = client.feedStore
            override val authorId: String get() = client.feedAuthorId
            override fun displayName() = client.displayName
            override fun memberHandles() = client.memberHandles()
            override fun adminHandles() = client.adminHandles()
            // §B.7: the existing join-by-handle flow (/g/<handle>), which asks before anything is sent.
            override fun join(handle: String) = model.openPublicLink(com.oshi.desktop.group.GroupPublicLink.link(handle))
            override fun open(handle: String, n: Int?) {
                onOpenChannel()
                model.openChannelLink(if (n != null) com.oshi.desktop.group.ChannelWeb.postUrl(handle, n) else com.oshi.desktop.group.ChannelWeb.channelUrl(handle))
            }
            override fun copy(text: String) = copy(text)
            override fun openUrl(url: String) = openUrl(url)
        }

    /** §B.6 message menu: queue the PUT, say so. Needs the channel to be published in the Feed. */
    fun toggle(client: OshiClient, groupId: String, messageId: String, on: Boolean) {
        val info = client.channelFeedInfo(groupId)
        if (info == null || !info.webActive || info.config == null) {
            FeedBridge.snack = FeedBridge.Snack(catalogKey("desktop.fv2.needs_publish"), view = false)
            FeedBridge.publishFor = groupId
            return
        }
        val ok = client.channelPostToFeed(groupId, messageId, on)
        FeedBridge.snack = when {
            !ok -> FeedBridge.Snack(catalogKey("desktop.fv2.only_text_photos"), view = false)
            on -> FeedBridge.Snack(catalogKey("desktop.fv2.posted_toast"), view = true)
            else -> FeedBridge.Snack(catalogKey("desktop.fv2.removed_toast"), view = false)
        }
    }

    fun form(client: OshiClient, groupId: String): PublishFeedForm? {
        val info = client.channelFeedInfo(groupId) ?: return null
        return PublishFeedForm(
            groupId = info.groupId, handle = info.handle, title = info.title, config = info.config,
            candidates = client.recentFeedCandidates(groupId).map { (m, preview) -> Triple(m.id, preview, m.sentAtMs) },
            v1Server = client.feedApi.caps.v2 == false,
        )
    }
}

/** The window-level Feed overlays: the Publish sheet and the snackbar. */
@Composable
fun FeedOverlays(client: OshiClient, model: ChatShellModel, modifier: Modifier = Modifier) {
    val gid = FeedBridge.publishFor
    if (gid != null) {
        val form = remember(gid) { FeedWiring.form(client, gid) }
        var busy by remember(gid) { mutableStateOf(false) }
        var error by remember(gid) { mutableStateOf<String?>(null) }
        if (form == null) FeedBridge.publishFor = null
        else PublishInFeedDialog(
            form = form, busy = busy, error = error,
            onPublish = { cfg, ids ->
                busy = true; error = null
                Thread {
                    val r = runCatching { client.publishChannelInFeed(gid, cfg, ids) }.getOrDefault(OshiClient.FeedPublishResult.FAILED)
                    androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                        busy = false
                        when (r) {
                            OshiClient.FeedPublishResult.OK -> {
                                FeedBridge.publishFor = null
                                FeedBridge.snack = FeedBridge.Snack(catalogKey("desktop.fv2.pub_done"), view = cfg.mode != com.oshi.desktop.group.ChannelFeedConfig.Mode.OFF)
                            }
                            OshiClient.FeedPublishResult.NEEDS_HANDLE -> error = t("desktop.fv2.pub_needs_handle")
                            OshiClient.FeedPublishResult.NOT_REGISTERED -> error = t("desktop.cw.err_not_registered")
                            OshiClient.FeedPublishResult.NOT_CONTROLLER -> error = t("desktop.cw.err_not_controller")
                            OshiClient.FeedPublishResult.OFFLINE -> error = t("desktop.cw.err_offline")
                            OshiClient.FeedPublishResult.FAILED -> error = t("desktop.cw.err_failed")
                        }
                    }
                    model.refresh()
                }.apply { isDaemon = true; name = "oshi-feed-publish" }.start()
            },
            onDismiss = { FeedBridge.publishFor = null },
        )
    }
    FeedSnackbar(modifier)
}

@Composable
fun FeedSnackbar(modifier: Modifier = Modifier) {
    val s = FeedBridge.snack ?: return
    LaunchedEffect(s) { delay(5_000); if (FeedBridge.snack == s) FeedBridge.snack = null }
    Box(modifier.padding(bottom = 72.dp)) {
        Row(
            Modifier.clip(OshiTheme.pill).background(OshiTheme.textPrimary.copy(alpha = 0.92f)).padding(horizontal = OshiTheme.lg, vertical = OshiTheme.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlyphIcon(Glyph.BROADCAST, OshiTheme.background, 14.dp)
            Spacer(Modifier.width(OshiTheme.sm))
            Text(t(s.key), color = OshiTheme.background, fontSize = 13.sp)
            if (s.view) {
                Spacer(Modifier.width(OshiTheme.md))
                Text(
                    t("desktop.fv2.view"), color = OshiTheme.background, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(OshiTheme.pill).focusRing(OshiTheme.pill)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button) { FeedBridge.snack = null; FeedBridge.showFeedRequests++ }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}
