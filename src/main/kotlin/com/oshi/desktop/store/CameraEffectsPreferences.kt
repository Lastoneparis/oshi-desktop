package com.oshi.desktop.store

import com.oshi.desktop.media.effects.BackgroundChoice
import com.oshi.desktop.media.effects.CameraEffects
import com.oshi.desktop.media.effects.CameraFilter
import java.io.File
import org.json.JSONObject

/**
 * __LIVE_CAMERA_EFFECTS_2026_12_02__ The camera's last look (background, touch-up, filter) and
 * whether calls use it — for THIS machine only, same terms as [ChatListPreferences]: a small
 * JSON file in the profile home, never synced, never throws on read. Unknown or missing values
 * fall back to "no effect", so a damaged file can only ever give a plain camera.
 */
class CameraEffectsPreferences(private val file: File) {

    data class Stored(val effects: CameraEffects = CameraEffects(), val inCalls: Boolean = false)

    @Synchronized fun load(): Stored = try {
        if (!file.isFile) Stored() else decode(JSONObject(file.readText(Charsets.UTF_8)))
    } catch (_: Exception) {
        Stored()
    }

    @Synchronized fun save(s: Stored) {
        AtomicFile.write(file, encode(s).toString().toByteArray(Charsets.UTF_8))
    }

    companion object {
        const val FILE_NAME = "camera-effects.json"

        fun encode(s: Stored): JSONObject = JSONObject()
            .put("filter", s.effects.filter.id)
            .put("beautyOn", s.effects.beautyOn)
            .put("beauty", s.effects.beauty.toDouble())
            .put("background", s.effects.background.key)
            .put("customPath", (s.effects.background as? BackgroundChoice.Custom)?.path ?: JSONObject.NULL)
            .put("inCalls", s.inCalls)

        fun decode(o: JSONObject): Stored = Stored(
            CameraEffects(
                background = BackgroundChoice.parse(o.optString("background", "none"), o.optString("customPath", "").takeIf { o.has("customPath") && !o.isNull("customPath") }),
                beautyOn = o.optBoolean("beautyOn", false),
                beauty = o.optDouble("beauty", com.oshi.desktop.media.effects.Beauty.DEFAULT_STRENGTH.toDouble()).toFloat().let { if (it.isNaN()) com.oshi.desktop.media.effects.Beauty.DEFAULT_STRENGTH else it.coerceIn(0f, 1f) },
                filter = CameraFilter.byId(o.optString("filter", "natural")),
            ),
            inCalls = o.optBoolean("inCalls", false),
        )
    }
}
