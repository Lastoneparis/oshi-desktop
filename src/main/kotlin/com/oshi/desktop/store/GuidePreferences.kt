package com.oshi.desktop.store

import java.io.File
import org.json.JSONObject

/**
 * __FIRST_RUN_GUIDE_2026_12_02__ Whether the "How to use OSHI" guide has been shown on THIS
 * machine — same terms as [ChatListPreferences]: a small JSON file in the profile home, never
 * synced, never throws on read.
 *
 * [load] returns null when nothing was ever decided; the caller then applies [decide] ONCE
 * and saves it, so an existing profile that updates is never sent through the guide, and a
 * new one that is closed before the guide appears still gets it next time.
 */
class GuidePreferences(private val file: File) {

    @Synchronized fun load(): Boolean? = try {
        if (!file.isFile) null
        else JSONObject(file.readText(Charsets.UTF_8)).let { if (it.has(KEY_SEEN)) it.optBoolean(KEY_SEEN, true) else null }
    } catch (_: Exception) {
        null
    }

    @Synchronized fun save(seen: Boolean) {
        write(readObject().put(KEY_SEEN, seen))
    }

    /**
     * __INTERACTIVE_TOUR_DESKTOP_2026_12_04__ The lessons of "Show me" finished at least once
     * (the ticks in the lesson list), by enum name. Kept in the same file; [save] keeps them.
     */
    @Synchronized fun completedLessons(): Set<String> {
        val a = readObject().optJSONArray(KEY_LESSONS) ?: return emptySet()
        return (0 until a.length()).mapNotNull { a.optString(it, "").takeIf { s -> s.isNotEmpty() } }.toSet()
    }

    @Synchronized fun markLessonCompleted(name: String) {
        val o = readObject()
        val done = (completedLessons() + name).sorted()
        write(o.put(KEY_LESSONS, org.json.JSONArray(done)))
    }

    private fun readObject(): JSONObject = try {
        if (file.isFile) JSONObject(file.readText(Charsets.UTF_8)) else JSONObject()
    } catch (_: Exception) {
        JSONObject()
    }

    private fun write(o: JSONObject) {
        AtomicFile.write(file, o.toString().toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val FILE_NAME = "first-run-guide.json"
        const val KEY_SEEN = "guideSeen"
        const val KEY_LESSONS = "tourLessonsDone"

        /**
         * The first decision: a FRESH profile (no key vault yet: the identity is about to be
         * created or restored) has not seen the guide; any profile that already existed when
         * this version arrived counts as having seen it.
         */
        fun decide(stored: Boolean?, profileIsFresh: Boolean): Boolean = stored ?: !profileIsFresh
    }
}
