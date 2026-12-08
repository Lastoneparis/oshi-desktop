package com.oshi.desktop.media.effects

import java.io.File

/** __LIVE_CAMERA_EFFECTS_2026_12_02__ What goes behind the person. */
sealed interface BackgroundChoice {
    /** Persisted form, see [CameraEffectsPreferences]. */
    val key: String

    data object None : BackgroundChoice { override val key = "none" }
    data object Blur : BackgroundChoice { override val key = "blur" }
    data class Of(val scene: Scene) : BackgroundChoice { override val key = "scene:${scene.id}" }
    data class Custom(val path: String) : BackgroundChoice { override val key = "custom" }

    companion object {
        fun parse(key: String?, customPath: String?): BackgroundChoice = when {
            key == null || key == "none" -> None
            key == "blur" -> Blur
            key == "custom" -> customPath?.takeIf { it.isNotBlank() }?.let { Custom(it) } ?: None
            key.startsWith("scene:") -> Scene.byId(key.removePrefix("scene:"))?.let { Of(it) } ?: None
            else -> None
        }
    }
}

/** The whole look, one immutable value the capture thread reads once per frame. */
data class CameraEffects(
    val background: BackgroundChoice = BackgroundChoice.None,
    val beautyOn: Boolean = false,
    val beauty: Float = Beauty.DEFAULT_STRENGTH,
    val filter: CameraFilter = CameraFilter.NATURAL,
) {
    val isIdentity: Boolean get() = background == BackgroundChoice.None && !(beautyOn && beauty > 0f) && filter.isIdentity
}

/**
 * Applies a [CameraEffects] to one frame, in this order:
 *  1. segmentation on the RAW frame (the touch-up must not change what counts as "room");
 *  2. touch-up ([Beauty]);
 *  3. background composite (scene / blur / the user's picture) where a mask exists;
 *  4. colour filter over everything, so person and background share one look.
 *
 * One instance per capture thread. Static backgrounds are cached per size; moving ones are
 * redrawn per frame from the processor's own clock.
 */
class EffectsProcessor(
    private val segmenter: SegmentationEngine,
    private val loadImage: (String) -> org.jetbrains.skia.Image? = ::decodeImageFile,
) {
    private var startMs = -1L
    private var cacheKey: String? = null
    private var cache: IntArray? = null
    private var customImage: Pair<String, org.jetbrains.skia.Image?>? = null

    /** The user's picture could not be decoded; the UI says so. */
    @Volatile var customFailed: Boolean = false
        private set

    /** Process [argb] (w×h, opaque) in place and return it. */
    fun process(argb: IntArray, w: Int, h: Int, fx: CameraEffects, nowMs: Long): IntArray {
        if (startMs < 0) startMs = nowMs
        val mask = if (fx.background != BackgroundChoice.None) segmenter.segment(argb, w, h, nowMs)
        else { segmenter.release(); null }
        if (fx.beautyOn) Beauty.apply(argb, w, h, fx.beauty)
        if (mask != null) {
            val bg = when (val b = fx.background) {
                BackgroundChoice.None -> null
                BackgroundChoice.Blur -> blurred(argb, w, h)
                is BackgroundChoice.Of -> scene(b.scene, w, h, (nowMs - startMs) / 1000.0)
                is BackgroundChoice.Custom -> custom(b.path, w, h)
            }
            if (bg != null) Pixels.composite(argb, bg, w, h, mask)
        }
        fx.filter.apply(argb)
        return argb
    }

    private fun scene(s: Scene, w: Int, h: Int, t: Double): IntArray {
        if (s.animated) return SceneRenderer.render(s, w, h, t)
        val key = "${s.id}:$w:$h"
        if (key != cacheKey) { cache = SceneRenderer.render(s, w, h); cacheKey = key }
        return cache!!
    }

    private fun custom(path: String, w: Int, h: Int): IntArray? {
        val key = "custom:$path:$w:$h"
        if (key == cacheKey) return cache
        val img = customImage?.takeIf { it.first == path }?.second ?: run {
            val loaded = runCatching { loadImage(path) }.getOrNull()
            customImage = path to loaded
            loaded
        }
        customFailed = img == null
        if (img == null) return null
        cache = SceneRenderer.renderImage(img, w, h); cacheKey = key
        return cache
    }

    /** A strong blur, computed at an eighth of the size (cheap) and scaled back up. */
    private fun blurred(argb: IntArray, w: Int, h: Int): IntArray {
        val sw = maxOf(1, w / 8); val sh = maxOf(1, h / 8)
        val small = Pixels.boxBlur(Pixels.downscale(argb, w, h, sw, sh), sw, sh, radius = 2, passes = 3)
        return Pixels.upscale(small, sw, sh, w, h)
    }

    companion object {
        /** A user-chosen file: JPEG, PNG, WebP, GIF, BMP — whatever Skia decodes. Capped at 40 MB. */
        fun decodeImageFile(path: String): org.jetbrains.skia.Image? {
            val f = File(path)
            if (!f.isFile || f.length() > 40L * 1024 * 1024) return null
            return runCatching { org.jetbrains.skia.Image.makeFromEncoded(f.readBytes()) }.getOrNull()
        }
    }
}
