package com.oshi.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.oshi.desktop.i18n.t
import com.oshi.desktop.ui.OshiTheme
import com.oshi.desktop.ui.state.FeedBridge
import com.oshi.desktop.ui.state.PublicFeedModel

/**
 * __FEED_V2_2026_12_08__ The Feed pane (behind the sidebar's "Chats | Feed" switch), two tabs:
 * **Discover** — the public Feed of channels that chose to be in it (FEED_V2_SPEC §B) — and
 * **Following** — the posts of the channels you are in, built on this computer (the 1.6.x Feed).
 */
@Composable
fun FeedArea(publicModel: PublicFeedModel, following: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(OshiTheme.paneGround)) {
        Row(
            Modifier.fillMaxWidth().padding(start = OshiTheme.xl, end = OshiTheme.xl, top = OshiTheme.md, bottom = OshiTheme.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(t("desktop.feed.switch_feed"), style = OshiTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Ink.strong,
                modifier = Modifier.semantics { heading() })
            Spacer(Modifier.weight(1f))
            SegmentedControl(
                options = listOf(FeedBridge.Tab.DISCOVER, FeedBridge.Tab.FOLLOWING),
                selected = FeedBridge.tab,
                label = { if (it == FeedBridge.Tab.DISCOVER) t("desktop.fv2.tab_discover") else t("desktop.fv2.tab_following") },
                onSelect = { FeedBridge.tab = it },
                compact = true,
                modifier = Modifier.widthIn(max = 300.dp),
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (FeedBridge.tab == FeedBridge.Tab.DISCOVER) PublicFeedPane(publicModel) else following()
        }
    }
}
