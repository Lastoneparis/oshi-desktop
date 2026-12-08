package com.oshi.desktop.store

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * __CHANNEL_FEED_DESKTOP_2026_12_04__ "Mute in Feed", for THIS computer only — same terms as
 * [ChatListPreferences]: a small JSON file in the profile home, never synced, never throws on
 * read. Muting here hides a channel from the Feed; the channel itself, its notifications and
 * its unread count are untouched (that is the conversation's own Mute).
 */
class FeedPreferences(private val file: File) {

    @Synchronized fun muted(): Set<String> = try {
        if (!file.isFile) emptySet()
        else JSONObject(file.readText(Charsets.UTF_8)).optJSONArray(KEY_MUTED)?.let { a ->
            (0 until a.length()).mapNotNull { a.optString(it, "").takeIf { s -> s.isNotEmpty() } }.toSet()
        } ?: emptySet()
    } catch (_: Exception) {
        emptySet()
    }

    @Synchronized fun setMuted(groupId: String, muted: Boolean) {
        val now = muted().let { if (muted) it + groupId else it - groupId }
        AtomicFile.write(file, JSONObject().put(KEY_MUTED, JSONArray(now.sorted())).toString().toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val FILE_NAME = "channel-feed.json"
        const val KEY_MUTED = "mutedInFeed"
    }
}
