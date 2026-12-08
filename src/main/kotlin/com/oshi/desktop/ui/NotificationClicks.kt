package com.oshi.desktop.ui

/**
 * __N5_NOTIFICATION_CLICK_2026_12_02__ What a click on OSHI's last OS notification should open.
 *
 * Before: a click on an incoming-call or missed-call notification did nothing useful. On Linux
 * it opened the chat of the last MESSAGE notified (not the caller), on Windows the tray balloon
 * made the window visible but left it behind other windows, and on macOS (osascript has no
 * click callback) nothing reached OSHI at all.
 *
 * Each notification records its target here; the click handlers (Linux notify-send action,
 * Windows tray balloon / tray icon, macOS app activation) [take] it and the window acts on it:
 * a still-ringing or live call shows the call screen, anything else opens the chat.
 *
 * Pure and clock-injected, so it is tested.
 */
object NotificationClicks {
    sealed interface Target {
        /** An incoming call: show the call screen (the chat with [peer] if it has ended since). */
        data class Call(val peer: String) : Target
        /** A missed call or a message: open this conversation. */
        data class Chat(val conversationId: String) : Target
    }

    /** A notification older than this is not what an app activation is "about" any more. */
    const val FRESH_MS: Long = 10 * 60 * 1000L

    private var target: Target? = null
    private var postedAtMs: Long = 0

    @Synchronized
    fun posted(t: Target, nowMs: Long = System.currentTimeMillis()) {
        target = t
        postedAtMs = nowMs
    }

    /** The pending target, consumed: a second click or activation does not replay it. */
    @Synchronized
    fun take(nowMs: Long = System.currentTimeMillis()): Target? {
        val t = target ?: return null
        target = null
        return t.takeIf { nowMs - postedAtMs in 0..FRESH_MS }
    }

    /** Forget it (the user opened the window by other means and already saw it). */
    @Synchronized
    fun clear() { target = null }

    /**
     * What the window does for [t] given the call on screen now. Ringing or live call with the
     * same peer ⇒ show it (un-minimized); otherwise open the chat with the peer.
     */
    fun resolve(t: Target, activeCallPeer: String?): Action = when (t) {
        is Target.Call -> if (activeCallPeer != null && activeCallPeer.equals(t.peer, ignoreCase = true)) Action.ShowCall
            else Action.OpenChat(t.peer)
        is Target.Chat -> Action.OpenChat(t.conversationId)
    }

    sealed interface Action {
        data object ShowCall : Action
        data class OpenChat(val conversationId: String) : Action
    }
}
