package com.oshi.desktop.media.effects

/**
 * __LIVE_CAMERA_EFFECTS_2026_12_02__ The pixel arithmetic every effect shares, on packed
 * 0xAARRGGBB rows: box blur (separable running sums, O(1) per pixel whatever the radius),
 * box downscale, and the mask composite `out = fg·α + bg·(1−α)`. Pure Kotlin, so it runs the
 * same on macOS, Windows and Linux, and is unit-tested on tiny synthetic pictures.
 */
object Pixels {

    /** Box blur of an opaque ARGB image, [passes] times (3 passes ≈ a Gaussian). Returns a new array. */
    fun boxBlur(src: IntArray, w: Int, h: Int, radius: Int, passes: Int = 1): IntArray {
        if (radius <= 0 || w == 0 || h == 0) return src.copyOf()
        var a = src.copyOf()
        val tmp = IntArray(a.size)
        repeat(passes) {
            blurLine(a, tmp, w, h, radius, horizontal = true)
            blurLine(tmp, a, w, h, radius, horizontal = false)
        }
        return a
    }

    /**
     * One direction. Edges are clamped (the border pixel repeats), so a flat image stays
     * exactly flat — the property the tests pin.
     */
    private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val step = if (horizontal) 1 else w
        val win = 2 * r + 1
        for (line in 0 until lines) {
            val base = if (horizontal) line * w else line
            var sr = 0; var sg = 0; var sb = 0
            for (k in -r..r) {
                val p = src[base + k.coerceIn(0, len - 1) * step]
                sr += (p shr 16) and 0xFF; sg += (p shr 8) and 0xFF; sb += p and 0xFF
            }
            for (i in 0 until len) {
                dst[base + i * step] = (0xFF shl 24) or ((sr / win) shl 16) or ((sg / win) shl 8) or (sb / win)
                val out = src[base + (i - r).coerceIn(0, len - 1) * step]
                val inn = src[base + (i + r + 1).coerceIn(0, len - 1) * step]
                sr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                sg += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                sb += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }

    /** Box blur of a single-channel float plane (a mask), clamped edges. In place. */
    fun blurPlane(p: FloatArray, w: Int, h: Int, radius: Int) {
        if (radius <= 0) return
        val tmp = FloatArray(p.size)
        val win = (2 * radius + 1).toFloat()
        for (y in 0 until h) {
            var s = 0f
            for (k in -radius..radius) s += p[y * w + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[y * w + x] = s / win
                s += p[y * w + (x + radius + 1).coerceIn(0, w - 1)] - p[y * w + (x - radius).coerceIn(0, w - 1)]
            }
        }
        for (x in 0 until w) {
            var s = 0f
            for (k in -radius..radius) s += tmp[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                p[y * w + x] = s / win
                s += tmp[(y + radius + 1).coerceIn(0, h - 1) * w + x] - tmp[(y - radius).coerceIn(0, h - 1) * w + x]
            }
        }
    }

    /** Area-average downscale to [dw]×[dh]. */
    fun downscale(src: IntArray, w: Int, h: Int, dw: Int, dh: Int): IntArray {
        val out = IntArray(dw * dh)
        for (dy in 0 until dh) {
            val y0 = dy * h / dh; val y1 = maxOf(y0 + 1, (dy + 1) * h / dh)
            for (dx in 0 until dw) {
                val x0 = dx * w / dw; val x1 = maxOf(x0 + 1, (dx + 1) * w / dw)
                var r = 0; var g = 0; var b = 0; var n = 0
                for (y in y0 until y1) for (x in x0 until x1) {
                    val p = src[y * w + x]
                    r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF; n++
                }
                out[dy * dw + dx] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
        return out
    }

    /** Bilinear upscale of an ARGB image (used for a background blurred at low resolution). */
    fun upscale(src: IntArray, sw: Int, sh: Int, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val fy = ((y + 0.5f) * sh / h - 0.5f).coerceIn(0f, (sh - 1).toFloat())
            val y0 = fy.toInt(); val y1 = minOf(y0 + 1, sh - 1); val ty = fy - y0
            for (x in 0 until w) {
                val fx = ((x + 0.5f) * sw / w - 0.5f).coerceIn(0f, (sw - 1).toFloat())
                val x0 = fx.toInt(); val x1 = minOf(x0 + 1, sw - 1); val tx = fx - x0
                out[y * w + x] = bilerp(src[y0 * sw + x0], src[y0 * sw + x1], src[y1 * sw + x0], src[y1 * sw + x1], tx, ty)
            }
        }
        return out
    }

    private fun bilerp(a: Int, b: Int, c: Int, d: Int, tx: Float, ty: Float): Int {
        fun ch(s: Int): Int {
            val top = ((a shr s) and 0xFF) * (1 - tx) + ((b shr s) and 0xFF) * tx
            val bot = ((c shr s) and 0xFF) * (1 - tx) + ((d shr s) and 0xFF) * tx
            return (top * (1 - ty) + bot * ty + 0.5f).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Sample a low-resolution mask at full-resolution pixel ([x], [y]) — bilinear. */
    fun maskAt(mask: Mask, x: Int, y: Int, w: Int, h: Int): Float {
        val fx = ((x + 0.5f) * mask.width / w - 0.5f).coerceIn(0f, (mask.width - 1).toFloat())
        val fy = ((y + 0.5f) * mask.height / h - 0.5f).coerceIn(0f, (mask.height - 1).toFloat())
        val x0 = fx.toInt(); val y0 = fy.toInt()
        val x1 = minOf(x0 + 1, mask.width - 1); val y1 = minOf(y0 + 1, mask.height - 1)
        val tx = fx - x0; val ty = fy - y0
        val a = mask.alpha
        val top = a[y0 * mask.width + x0] * (1 - tx) + a[y0 * mask.width + x1] * tx
        val bot = a[y1 * mask.width + x0] * (1 - tx) + a[y1 * mask.width + x1] * tx
        return top * (1 - ty) + bot * ty
    }

    /**
     * `fg[i] = fg·α + bg·(1−α)`, α = [mask] (person = 1) upscaled bilinearly to w×h. In place
     * on [fg]; [bg] is the same size.
     */
    fun composite(fg: IntArray, bg: IntArray, w: Int, h: Int, mask: Mask) {
        // Same bilinear sampling as [maskAt], with the per-column weights computed once and
        // integer blending: ~5× cheaper than calling maskAt per pixel at 720p.
        val mw = mask.width; val mh = mask.height; val al = mask.alpha
        val cx0 = IntArray(w); val cx1 = IntArray(w); val ctx = FloatArray(w)
        for (x in 0 until w) {
            val fx = ((x + 0.5f) * mw / w - 0.5f).coerceIn(0f, (mw - 1).toFloat())
            cx0[x] = fx.toInt(); cx1[x] = minOf(cx0[x] + 1, mw - 1); ctx[x] = fx - cx0[x]
        }
        val rowA = FloatArray(mw)
        for (y in 0 until h) {
            val fy = ((y + 0.5f) * mh / h - 0.5f).coerceIn(0f, (mh - 1).toFloat())
            val y0 = fy.toInt(); val y1 = minOf(y0 + 1, mh - 1); val ty = fy - y0
            for (i in 0 until mw) rowA[i] = al[y0 * mw + i] * (1 - ty) + al[y1 * mw + i] * ty
            val row = y * w
            for (x in 0 until w) {
                val a = rowA[cx0[x]] * (1 - ctx[x]) + rowA[cx1[x]] * ctx[x]
                if (a >= 0.999f) continue
                val i = row + x
                if (a <= 0.001f) { fg[i] = bg[i]; continue }
                val k = (a * 256f).toInt(); val ik = 256 - k
                val f = fg[i]; val g = bg[i]
                val r = (((f shr 16) and 0xFF) * k + ((g shr 16) and 0xFF) * ik) shr 8
                val gg = (((f shr 8) and 0xFF) * k + ((g shr 8) and 0xFF) * ik) shr 8
                val bb = ((f and 0xFF) * k + (g and 0xFF) * ik) shr 8
                fg[i] = (0xFF shl 24) or (r shl 16) or (gg shl 8) or bb
            }
        }
    }

    fun blend(fg: Int, bg: Int, a: Float): Int {
        val ia = 1f - a
        val r = (((fg shr 16) and 0xFF) * a + ((bg shr 16) and 0xFF) * ia + 0.5f).toInt()
        val g = (((fg shr 8) and 0xFF) * a + ((bg shr 8) and 0xFF) * ia + 0.5f).toInt()
        val b = ((fg and 0xFF) * a + (bg and 0xFF) * ia + 0.5f).toInt()
        return (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }

    /**
     * Force a mask into 0‥1: the running-sum blur drifts by float rounding (1.0000001, -1e-8),
     * and a model can emit NaN on a degenerate frame — NaN becomes 0 (room), never "person".
     */
    fun clampUnit(m: FloatArray) {
        for (i in m.indices) {
            val v = m[i]
            m[i] = if (v.isNaN() || v <= 0f) 0f else if (v >= 1f) 1f else v
        }
    }

    fun smoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}

/** A person mask: [alpha] 0 = background, 1 = person, [width]×[height] (usually small). */
class Mask(val width: Int, val height: Int, val alpha: FloatArray) {
    init { require(alpha.size == width * height) { "mask ${alpha.size} != $width×$height" } }
}
