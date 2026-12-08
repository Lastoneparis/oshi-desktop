package com.oshi.desktop.media.effects

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * __LIVE_CAMERA_EFFECTS_2026_12_02__ "Touch up my appearance": one toggle, one strength.
 *
 * No face detection (the desktop has no on-device face model): the smoothing is
 * edge-preserving and skin-weighted over the whole frame, which is what makes it safe to run
 * blind —
 *  - a pixel is pulled toward a local blur only where it differs LITTLE from it (pores,
 *    blemishes, fine shadows) — eyes, lips, hair and the outline differ a lot and are kept;
 *  - the pull is strongest on skin tones (a soft YCbCr ellipse) and mild elsewhere, so a
 *    bookshelf behind you is not turned to watercolour;
 *  - then a gentle lift of the shadows and a touch of warmth, the "good light" half.
 *
 * Strength 0 is the identity, exactly (tested).
 */
object Beauty {
    const val DEFAULT_STRENGTH = 0.6f

    fun apply(argb: IntArray, w: Int, h: Int, strength: Float) {
        val s = strength.coerceIn(0f, 1f)
        if (s <= 0f || w < 2 || h < 2) return
        val radius = max(2, min(w, h) / 90)
        // Above ~half-HD the blur is taken at HALF size (a quarter of the work) and read back
        // with nearest sampling — it is a smooth image, the 2-px cells vanish in the mix.
        val half = min(w, h) > 480
        val bw = if (half) w / 2 else w
        val bh = if (half) h / 2 else h
        val small = if (half) Pixels.downscale(argb, w, h, bw, bh) else argb
        val blurSmall = Pixels.boxBlur(small, bw, bh, if (half) max(1, radius / 2) else radius, passes = 2)
        val lift = 0.07f * s          // shadows lifted by up to 7 % of the headroom
        val warmR = 7f * s
        val warmB = -4f * s
        for (i in argb.indices) {
            val p = argb[i]
            val q = if (half) blurSmall[minOf((i / w) / 2, bh - 1) * bw + minOf((i % w) / 2, bw - 1)] else blurSmall[i]
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            val br = (q shr 16) and 0xFF; val bg = (q shr 8) and 0xFF; val bb = q and 0xFF
            val diff = max(abs(r - br), max(abs(g - bg), abs(b - bb))).toFloat()
            val keepFlat = 1f - Pixels.smoothstep(6f, 30f, diff)
            val k = 0.85f * s * keepFlat * (0.3f + 0.7f * skinWeight(r, g, b))
            var nr = r + (br - r) * k
            var ng = g + (bg - g) * k
            var nb = b + (bb - b) * k
            nr += (255f - nr) * lift + warmR
            ng += (255f - ng) * lift
            nb += (255f - nb) * lift + warmB
            argb[i] = (p and -0x1000000) or
                (ColorMatrices.clamp255(nr) shl 16) or (ColorMatrices.clamp255(ng) shl 8) or ColorMatrices.clamp255(nb)
        }
    }

    /** 1 inside the usual skin region of the CbCr plane, fading to 0 outside it. */
    fun skinWeight(r: Int, g: Int, b: Int): Float {
        val cb = 128f - 0.168736f * r - 0.331264f * g + 0.5f * b
        val cr = 128f + 0.5f * r - 0.418688f * g - 0.081312f * b
        val dx = (cb - 102f) / 25f
        val dy = (cr - 153f) / 20f
        val d = sqrt(dx * dx + dy * dy)
        return 1f - Pixels.smoothstep(0.8f, 1.4f, d)
    }
}
