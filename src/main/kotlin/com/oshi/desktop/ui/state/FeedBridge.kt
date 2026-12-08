package com.oshi.desktop.ui.state

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * __FEED_V2_2026_12_08__ The few UI facts the Feed shares across panes, without threading new
 * parameters through every screen: which channel's "Publish in Feed" sheet is open, the
 * "Posted to Feed · View" snackbar, and a request to show the Feed (View).
 */
object FeedBridge {
    /** Group id whose Publish-in-Feed sheet is open, or null. */
    var publishFor by mutableStateOf<String?>(null)

    /** Catalog key of the snackbar text, and whether it offers "View". */
    data class Snack(val key: String, val view: Boolean)
    var snack by mutableStateOf<Snack?>(null)

    /** Bumped by "View": the window switches to Feed → Discover → New. */
    var showFeedRequests by mutableIntStateOf(0)

    enum class Tab { DISCOVER, FOLLOWING }
    /** The Feed's tab, for this run (like the Chats | Feed switch itself). */
    var tab by mutableStateOf(Tab.DISCOVER)
}

/** __FEED_V2_2026_12_08__ A channel message's Feed state for its menu and badge (§B.6). */
data class FeedRowMark(val inFeed: Boolean, val supported: Boolean)
