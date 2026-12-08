package com.oshi.desktop.media.effects

import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.Path
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * __LIVE_CAMERA_EFFECTS_2026_12_02__ The background library: every picture is ORIGINAL art,
 * drawn in code with Skia (gradients, paths, a seeded scatter) — no image file is shipped or
 * downloaded, the set costs a few kilobytes of bytecode, and it renders at any camera size.
 *
 * Four shelves, like the phones' catalogues: offices, fun, OSHI, and moving scenes. A moving
 * scene is a function of time `t` (seconds): falling snow, flames, rain, aurora, city lights,
 * waves — redrawn every frame, at most [ANIMATED_MAX_WIDTH] wide and scaled up (it sits behind
 * the person, slightly soft, so the scaling is invisible and keeps a frame under ~5 ms).
 *
 * [Scene.id] is persisted; never rename one.
 */
enum class SceneCategory(val id: String) {
    OFFICE("office"), FUN("fun"), OSHI("oshi"), MOVING("moving");

    val nameKey: String get() = "desktop.camera.cat.$id"
}

enum class Scene(val id: String, val category: SceneCategory, val animated: Boolean = false) {
    OFFICE_MODERN("office_modern", SceneCategory.OFFICE),
    OFFICE_TOWER("office_tower", SceneCategory.OFFICE),
    OFFICE_LIBRARY("office_library", SceneCategory.OFFICE),
    OFFICE_STUDIO("office_studio", SceneCategory.OFFICE),
    FUN_SPACE("fun_space", SceneCategory.FUN),
    FUN_UNDERWATER("fun_underwater", SceneCategory.FUN),
    FUN_MOON("fun_moon", SceneCategory.FUN),
    FUN_POPART("fun_popart", SceneCategory.FUN),
    FUN_CATS("fun_cats", SceneCategory.FUN),
    FUN_ISLAND("fun_island", SceneCategory.FUN),
    OSHI_GLOW("oshi_glow", SceneCategory.OSHI),
    OSHI_MESH("oshi_mesh", SceneCategory.OSHI),
    OSHI_SUNSET("oshi_sunset", SceneCategory.OSHI),
    MOVE_CHALET("move_chalet", SceneCategory.MOVING, animated = true),
    MOVE_FIREPLACE("move_fireplace", SceneCategory.MOVING, animated = true),
    MOVE_RAIN("move_rain", SceneCategory.MOVING, animated = true),
    MOVE_AURORA("move_aurora", SceneCategory.MOVING, animated = true),
    MOVE_CITY("move_city", SceneCategory.MOVING, animated = true),
    MOVE_WAVES("move_waves", SceneCategory.MOVING, animated = true),
    ;

    val nameKey: String get() = "desktop.camera.scene.$id"

    companion object {
        fun byId(id: String?): Scene? = entries.firstOrNull { it.id == id }
        fun inCategory(c: SceneCategory): List<Scene> = entries.filter { it.category == c }
    }
}

object SceneRenderer {
    const val ANIMATED_MAX_WIDTH = 640

    /** Draw [scene] at w×h, time [t] seconds, into packed opaque ARGB. */
    fun render(scene: Scene, w: Int, h: Int, t: Double = 0.0): IntArray {
        val rw = if (scene.animated) min(w, ANIMATED_MAX_WIDTH) else w
        val rh = max(1, if (rw == w) h else h * rw / w)
        val small = Bitmap().apply { allocN32Pixels(rw, rh, true) }
        try {
            Canvas(small).use { c -> c.clear(-0x1000000); paint(scene, c, rw.toFloat(), rh.toFloat(), t) }
            if (rw == w) return readArgb(small, w, h)
            val full = Bitmap().apply { allocN32Pixels(w, h, true) }
            try {
                Image.makeFromBitmap(small).use { img ->
                    Canvas(full).use { c ->
                        c.drawImageRect(img, Rect.makeWH(rw.toFloat(), rh.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()), SamplingMode.LINEAR, null, true)
                    }
                }
                return readArgb(full, w, h)
            } finally { full.close() }
        } finally { small.close() }
    }

    /** A picture the user chose, scaled to COVER w×h (centre-cropped, never stretched). */
    fun renderImage(image: Image, w: Int, h: Int): IntArray {
        val bmp = Bitmap().apply { allocN32Pixels(w, h, true) }
        try {
            Canvas(bmp).use { c ->
                c.clear(-0x1000000)
                val s = max(w.toFloat() / image.width, h.toFloat() / image.height)
                val sw = w / s; val sh = h / s
                val src = Rect.makeXYWH((image.width - sw) / 2f, (image.height - sh) / 2f, sw, sh)
                c.drawImageRect(image, src, Rect.makeWH(w.toFloat(), h.toFloat()), SamplingMode.LINEAR, null, true)
            }
            return readArgb(bmp, w, h)
        } finally { bmp.close() }
    }

    internal fun readArgb(bmp: Bitmap, w: Int, h: Int): IntArray {
        val bytes = bmp.readPixels(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), w * 4, 0, 0)
            ?: return IntArray(w * h) { -0x1000000 }
        val out = IntArray(w * h)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(out)
        for (i in out.indices) out[i] = out[i] or -0x1000000   // frames are opaque
        return out
    }

    private fun paint(scene: Scene, c: Canvas, w: Float, h: Float, t: Double) {
        val d = Draw(c, w, h)
        when (scene) {
            Scene.OFFICE_MODERN -> d.officeModern()
            Scene.OFFICE_TOWER -> d.officeTower()
            Scene.OFFICE_LIBRARY -> d.library()
            Scene.OFFICE_STUDIO -> d.studio()
            Scene.FUN_SPACE -> d.space()
            Scene.FUN_UNDERWATER -> d.underwater()
            Scene.FUN_MOON -> d.moon()
            Scene.FUN_POPART -> d.popArt()
            Scene.FUN_CATS -> d.cats()
            Scene.FUN_ISLAND -> d.island()
            Scene.OSHI_GLOW -> d.oshiGlow()
            Scene.OSHI_MESH -> d.oshiMesh()
            Scene.OSHI_SUNSET -> d.oshiSunset()
            Scene.MOVE_CHALET -> d.chalet(t)
            Scene.MOVE_FIREPLACE -> d.fireplace(t)
            Scene.MOVE_RAIN -> d.rain(t)
            Scene.MOVE_AURORA -> d.aurora(t)
            Scene.MOVE_CITY -> d.city(t)
            Scene.MOVE_WAVES -> d.waves(t)
        }
    }
}

// ============================================================================ the drawing

private const val VIOLET = 0xFF5616EC.toInt()
private const val PINK = 0xFFF0478F.toInt()
private const val BLUE = 0xFF3366F2.toInt()

private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b
private fun withAlpha(c: Int, a: Float) = ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or (c and 0xFFFFFF)

/** Deterministic scatter: the same scene draws the same stars every frame. */
private class Rnd(seed: Long) {
    private var s = seed xor 0x5DEECE66DL
    fun next(): Float { s = (s * 6364136223846793005L + 1442695040888963407L); return ((s ushr 33) and 0xFFFFFF).toFloat() / 0x1000000 }
    fun range(a: Float, b: Float) = a + (b - a) * next()
}

private class Draw(val c: Canvas, val w: Float, val h: Float) {
    private val u = min(w, h) / 100f   // 1 % of the short side

    fun fill(color: Int) = Paint().apply { this.color = color; isAntiAlias = true }
    fun stroke(color: Int, width: Float) = Paint().apply {
        this.color = color; isAntiAlias = true; mode = PaintMode.STROKE; strokeWidth = width; strokeCap = PaintStrokeCap.ROUND
    }
    fun soft(color: Int, sigma: Float) = fill(color).apply { maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, sigma, true) }

    fun vGradient(top: Int, bottom: Int, y0: Float = 0f, y1: Float = h, positions: FloatArray? = null, vararg more: Int) {
        val colors = if (more.isEmpty()) intArrayOf(top, bottom) else intArrayOf(top, bottom, *more)
        c.drawRect(Rect.makeLTRB(0f, y0, w, y1), Paint().apply {
            shader = Shader.makeLinearGradient(0f, y0, 0f, y1, colors, positions)
        })
    }

    fun glow(x: Float, y: Float, r: Float, color: Int) {
        c.drawCircle(x, y, r, Paint().apply {
            shader = Shader.makeRadialGradient(x, y, r, intArrayOf(color, color and 0xFFFFFF), null)
        })
    }

    fun rect(l: Float, t: Float, r: Float, b: Float, color: Int) = c.drawRect(Rect.makeLTRB(l, t, r, b), fill(color))
    fun rrect(l: Float, t: Float, r: Float, b: Float, rad: Float, color: Int) = c.drawRRect(RRect.makeLTRB(l, t, r, b, rad), fill(color))

    fun stars(n: Int, seed: Long, maxY: Float = h, t: Double = 0.0) {
        val rnd = Rnd(seed)
        repeat(n) {
            val x = rnd.next() * w; val y = rnd.next() * maxY; val r = rnd.range(0.12f, 0.38f) * u
            val tw = 0.55f + 0.45f * sin(t * rnd.range(1f, 3f) + rnd.next() * 6.28).toFloat()
            c.drawCircle(x, y, r, fill(withAlpha(0xFFFFFF, tw)))
        }
    }

    fun mountains(baseY: Float, peaks: Int, seed: Long, color: Int, snow: Int? = null) {
        val rnd = Rnd(seed)
        val p = Path().moveTo(0f, h)
        val step = w / peaks
        val tops = ArrayList<Pair<Float, Float>>()
        p.lineTo(0f, baseY)
        for (i in 0 until peaks) {
            val px = step * i + step * rnd.range(0.3f, 0.7f)
            val py = baseY - rnd.range(0.15f, 0.32f) * h
            p.lineTo(px, py); tops += px to py
            p.lineTo(step * (i + 1), baseY - rnd.range(0f, 0.06f) * h)
        }
        p.lineTo(w, h).closePath()
        c.drawPath(p, fill(color))
        if (snow != null) for ((px, py) in tops) {
            val cap = Path().moveTo(px, py)
                .lineTo(px + step * 0.16f, py + h * 0.07f).lineTo(px + step * 0.06f, py + h * 0.06f)
                .lineTo(px, py + h * 0.08f).lineTo(px - step * 0.07f, py + h * 0.06f)
                .lineTo(px - step * 0.15f, py + h * 0.07f).closePath()
            c.drawPath(cap, fill(snow))
        }
    }

    fun plant(x: Float, baseY: Float, size: Float) {
        rrect(x - size * 0.35f, baseY - size * 0.55f, x + size * 0.35f, baseY, size * 0.08f, 0xFFE8E2D6.toInt())
        val leaf = 0xFF3F7D4E.toInt(); val leaf2 = 0xFF5B9E62.toInt()
        for (i in 0 until 9) {
            val a = (-150 + i * 15) * PI / 180
            c.save()
            c.translate(x, baseY - size * 0.55f)
            c.rotate((a * 180 / PI).toFloat() + 90f)
            c.drawOval(Rect.makeXYWH(-size * 0.09f, -size * 1.1f, size * 0.18f, size * 1.0f), fill(if (i % 2 == 0) leaf else leaf2))
            c.restore()
        }
    }

    // ------------------------------------------------------------------ offices

    fun officeModern() {
        vGradient(0xFFF2EEE8.toInt(), 0xFFD9D3CA.toInt())
        // Floor-to-ceiling window with soft greenery outside.
        val wx = w * 0.52f
        rect(wx, h * 0.06f, w * 0.97f, h * 0.78f, 0xFFBFD8E6.toInt())
        glow(wx + w * 0.12f, h * 0.55f, w * 0.18f, 0xCC6FA36A.toInt())
        glow(wx + w * 0.32f, h * 0.48f, w * 0.20f, 0xCC86B77A.toInt())
        glow(wx + w * 0.22f, h * 0.30f, w * 0.12f, 0x99A9CF94.toInt())
        for (i in 0..3) rect(wx + (w * 0.45f) * i / 3f - u * 0.6f, h * 0.06f, wx + (w * 0.45f) * i / 3f + u * 0.6f, h * 0.78f, 0xFF3A3A3C.toInt())
        rect(wx, h * 0.06f, w * 0.97f, h * 0.06f + u * 1.2f, 0xFF3A3A3C.toInt())
        // Pendant lamps.
        for (lx in floatArrayOf(w * 0.16f, w * 0.36f)) {
            c.drawLine(lx, 0f, lx, h * 0.2f, stroke(0xFF2B2B2B.toInt(), u * 0.3f))
            glow(lx, h * 0.24f, w * 0.09f, 0x66FFE2A8)
            c.drawPath(Path().moveTo(lx - u * 4, h * 0.25f).lineTo(lx - u * 1.2f, h * 0.2f).lineTo(lx + u * 1.2f, h * 0.2f).lineTo(lx + u * 4, h * 0.25f).closePath(), fill(0xFF22252A.toInt()))
        }
        // Shelf with objects.
        rect(w * 0.05f, h * 0.42f, w * 0.45f, h * 0.43f + u * 0.4f, 0xFF8A6A4C.toInt())
        rrect(w * 0.08f, h * 0.34f, w * 0.12f, h * 0.42f, u, 0xFF4A6FA5.toInt())
        rrect(w * 0.13f, h * 0.36f, w * 0.16f, h * 0.42f, u, 0xFFE07A5F.toInt())
        c.drawCircle(w * 0.3f, h * 0.385f, h * 0.035f, fill(0xFFF2CC8F.toInt()))
        // Desk.
        rect(0f, h * 0.82f, w, h, 0xFFB08B66.toInt())
        rect(0f, h * 0.82f, w, h * 0.82f + u * 0.8f, 0xFFC9A57F.toInt())
        plant(w * 0.88f, h * 0.82f, h * 0.22f)
    }

    fun officeTower() {
        vGradient(0xFF0B1033.toInt(), 0xFF2A2D6B.toInt(), 0f, h * 0.85f)
        stars(40, 11, h * 0.35f)
        glow(w * 0.8f, h * 0.18f, h * 0.12f, 0x55FFF4D6)
        c.drawCircle(w * 0.8f, h * 0.18f, h * 0.045f, fill(0xFFF6F0DA.toInt()))
        val rnd = Rnd(7)
        // Far, then near skyline: rectangles with lit windows.
        for (layer in 0..1) {
            var x = -u * 2
            val baseY = h * 0.85f
            while (x < w) {
                val bw = rnd.range(0.05f, 0.11f) * w
                val bh = rnd.range(if (layer == 0) 0.25f else 0.12f, if (layer == 0) 0.55f else 0.35f) * h
                val col = if (layer == 0) 0xFF1B1F4A.toInt() else 0xFF12142F.toInt()
                rect(x, baseY - bh, x + bw - u * 0.4f, baseY, col)
                var wy = baseY - bh + u * 1.5f
                while (wy < baseY - u) {
                    var wx = x + u
                    while (wx < x + bw - u * 1.5f) {
                        if (rnd.next() < 0.38f) rect(wx, wy, wx + u * 0.8f, wy + u * 1.1f, withAlpha(0xFFD98A, if (layer == 0) 0.55f else 0.85f))
                        wx += u * 1.8f
                    }
                    wy += u * 2.2f
                }
                x += bw
            }
        }
        // The room: mullions, sill, warm desk lamp.
        for (i in 0..4) rect(w * i / 4f - u * 0.7f, 0f, w * i / 4f + u * 0.7f, h * 0.85f, 0xFF0A0A12.toInt())
        rect(0f, h * 0.85f, w, h, 0xFF1C1612.toInt())
        rect(0f, h * 0.85f, w, h * 0.85f + u, 0xFF3A2B20.toInt())
        glow(w * 0.12f, h * 0.8f, w * 0.18f, 0x55FFB866)
        c.drawPath(Path().moveTo(w * 0.08f, h * 0.74f).lineTo(w * 0.1f, h * 0.68f).lineTo(w * 0.14f, h * 0.68f).lineTo(w * 0.16f, h * 0.74f).closePath(), fill(0xFFE9C46A.toInt()))
        rect(w * 0.118f, h * 0.74f, w * 0.122f, h * 0.85f, 0xFF2A2A2A.toInt())
    }

    fun library() {
        vGradient(0xFF4A2F1E.toInt(), 0xFF2A1A10.toInt())
        val rnd = Rnd(21)
        val palette = intArrayOf(0xFF7B2D26.toInt(), 0xFF2F4858.toInt(), 0xFF86603C.toInt(), 0xFF33553C.toInt(), 0xFF9C7A3C.toInt(), 0xFF5A3D5C.toInt(), 0xFFB5651D.toInt(), 0xFF1F3A5F.toInt())
        val rows = 5
        val rowH = h / rows
        for (r in 0 until rows) {
            val shelfY = rowH * (r + 1) - u * 1.2f
            var x = u
            while (x < w - u) {
                val bw = rnd.range(1.2f, 3.0f) * u
                val bh = rowH * rnd.range(0.55f, 0.85f)
                val col = palette[(rnd.next() * palette.size).toInt().coerceAtMost(palette.size - 1)]
                if (rnd.next() < 0.06f) { x += bw * 2; continue }
                rect(x, shelfY - bh, x + bw, shelfY, col)
                rect(x, shelfY - bh * 0.8f, x + bw, shelfY - bh * 0.76f, withAlpha(0xE9C46A, 0.6f))
                x += bw + u * 0.15f
            }
            rect(0f, shelfY, w, shelfY + u * 1.2f, 0xFF5C3A21.toInt())
        }
        glow(w * 0.75f, h * 0.35f, w * 0.35f, 0x44FFC878)
        // Vignette.
        c.drawRect(Rect.makeWH(w, h), Paint().apply {
            shader = Shader.makeRadialGradient(w / 2, h / 2, max(w, h) * 0.7f, intArrayOf(0x00000000, 0x99000000.toInt()), floatArrayOf(0.5f, 1f))
        })
    }

    fun studio() {
        vGradient(0xFFE9E4DC.toInt(), 0xFFD8D0C4.toInt())
        // Acoustic panels.
        val rnd = Rnd(5)
        for (i in 0 until 6) for (j in 0 until 3) {
            val x = w * 0.55f + i * u * 6.5f; val y = h * 0.12f + j * u * 7f + (i % 2) * u * 3.5f
            if (rnd.next() < 0.85f) c.drawPath(hex(x, y, u * 3.2f), fill(if ((i + j) % 3 == 0) 0xFF3D405B.toInt() else 0xFF81B29A.toInt()))
        }
        // Framed pictures.
        rect(w * 0.08f, h * 0.14f, w * 0.26f, h * 0.42f, 0xFF2B2B2B.toInt())
        rect(w * 0.09f, h * 0.15f + u * 0.4f, w * 0.25f, h * 0.41f, 0xFFF4F1DE.toInt())
        c.drawCircle(w * 0.17f, h * 0.27f, h * 0.06f, fill(0xFFE07A5F.toInt()))
        rect(w * 0.29f, h * 0.2f, w * 0.4f, h * 0.36f, 0xFF2B2B2B.toInt())
        rect(w * 0.297f, h * 0.21f, w * 0.393f, h * 0.35f, 0xFF81B29A.toInt())
        // Neon ring.
        c.drawCircle(w * 0.33f, h * 0.6f, h * 0.08f, stroke(0xFFFF77E1.toInt(), u * 0.9f))
        glow(w * 0.33f, h * 0.6f, h * 0.16f, 0x33FF77E1)
        // Shelf, speaker, plant.
        rect(w * 0.05f, h * 0.72f, w * 0.5f, h * 0.73f + u * 0.5f, 0xFF6B4F3A.toInt())
        rrect(w * 0.1f, h * 0.6f, w * 0.16f, h * 0.72f, u, 0xFF22223B.toInt())
        c.drawCircle(w * 0.13f, h * 0.67f, h * 0.025f, fill(0xFF4A4E69.toInt()))
        plant(w * 0.88f, h * 0.95f, h * 0.3f)
        rect(0f, h * 0.95f, w, h, 0xFFA68A6D.toInt())
    }

    private fun hex(cx: Float, cy: Float, r: Float): Path {
        val p = Path()
        for (k in 0 until 6) {
            val a = PI / 3 * k + PI / 6
            val x = cx + r * cos(a).toFloat(); val y = cy + r * sin(a).toFloat()
            if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        return p.closePath()
    }

    // ------------------------------------------------------------------ fun

    fun space() {
        vGradient(0xFF05030F.toInt(), 0xFF120A2E.toInt())
        glow(w * 0.3f, h * 0.4f, w * 0.35f, 0x557A2E9E)
        glow(w * 0.6f, h * 0.6f, w * 0.3f, 0x44E0478F)
        glow(w * 0.75f, h * 0.3f, w * 0.2f, 0x333366F2)
        stars(160, 3)
        // Ringed planet.
        val px = w * 0.78f; val py = h * 0.68f; val pr = h * 0.16f
        c.drawCircle(px, py, pr, Paint().apply {
            isAntiAlias = true
            shader = Shader.makeLinearGradient(px - pr, py - pr, px + pr, py + pr, intArrayOf(0xFFF4A261.toInt(), 0xFF8E3B46.toInt()), null)
        })
        c.save(); c.translate(px, py); c.rotate(-18f)
        c.drawOval(Rect.makeXYWH(-pr * 1.9f, -pr * 0.35f, pr * 3.8f, pr * 0.7f), stroke(0xCCF2CC8F.toInt(), u * 1.1f))
        c.restore()
        c.drawCircle(w * 0.15f, h * 0.2f, h * 0.05f, fill(0xFF9AD1D4.toInt()))
    }

    fun underwater() {
        vGradient(0xFF3FB6D9.toInt(), 0xFF07325A.toInt())
        // Light rays.
        for (i in 0 until 5) {
            val x = w * (0.1f + i * 0.2f)
            c.drawPath(Path().moveTo(x, 0f).lineTo(x + w * 0.06f, 0f).lineTo(x + w * 0.2f, h).lineTo(x + w * 0.08f, h).closePath(), fill(0x18FFFFFF))
        }
        val rnd = Rnd(9)
        // Seaweed.
        for (i in 0 until 9) {
            val x = rnd.range(0f, w); val top = h * rnd.range(0.45f, 0.7f)
            val p = Path().moveTo(x, h)
            p.quadTo(x - u * 4, (h + top) / 2, x + u * 2, top)
            c.drawPath(p, stroke(if (i % 2 == 0) 0xFF2A9D8F.toInt() else 0xFF1F6F50.toInt(), u * 1.4f))
        }
        rect(0f, h * 0.92f, w, h, 0xFFCDB58C.toInt())
        // Fish.
        val colors = intArrayOf(0xFFFF8C42.toInt(), 0xFFFFD23F.toInt(), 0xFFEE4266.toInt(), 0xFF8AC926.toInt())
        for (i in 0 until 7) {
            val x = rnd.range(0.05f, 0.95f) * w; val y = rnd.range(0.15f, 0.75f) * h; val s = rnd.range(2.5f, 4.5f) * u
            val dir = if (rnd.next() < 0.5f) 1f else -1f
            val col = colors[i % colors.size]
            c.drawOval(Rect.makeXYWH(x - s, y - s * 0.5f, s * 2, s), fill(col))
            c.drawPath(Path().moveTo(x - dir * s * 0.9f, y).lineTo(x - dir * s * 1.7f, y - s * 0.55f).lineTo(x - dir * s * 1.7f, y + s * 0.55f).closePath(), fill(col))
            c.drawCircle(x + dir * s * 0.5f, y - s * 0.12f, s * 0.12f, fill(0xFF1A1A1A.toInt()))
        }
        // Bubbles.
        repeat(30) { c.drawCircle(rnd.next() * w, rnd.next() * h, rnd.range(0.3f, 1.2f) * u, stroke(0x88FFFFFF.toInt(), u * 0.2f)) }
    }

    fun moon() {
        vGradient(0xFF000000.toInt(), 0xFF0B0B1A.toInt(), 0f, h * 0.7f)
        stars(120, 13, h * 0.7f)
        // Earth.
        val ex = w * 0.75f; val ey = h * 0.25f; val er = h * 0.11f
        glow(ex, ey, er * 1.6f, 0x443A86FF)
        c.drawCircle(ex, ey, er, fill(0xFF2E6FD8.toInt()))
        c.drawOval(Rect.makeXYWH(ex - er * 0.6f, ey - er * 0.5f, er * 0.7f, er * 0.5f), fill(0xFF4CAF50.toInt()))
        c.drawOval(Rect.makeXYWH(ex + er * 0.05f, ey + er * 0.1f, er * 0.5f, er * 0.6f), fill(0xFF4CAF50.toInt()))
        c.drawOval(Rect.makeXYWH(ex - er * 0.9f, ey - er * 0.1f, er * 1.4f, er * 0.2f), fill(0xAAFFFFFF.toInt()))
        // Ground with craters.
        val ground = Path().moveTo(0f, h * 0.68f).quadTo(w * 0.3f, h * 0.62f, w * 0.6f, h * 0.7f).quadTo(w * 0.85f, h * 0.76f, w, h * 0.66f).lineTo(w, h).lineTo(0f, h).closePath()
        c.drawPath(ground, Paint().apply { shader = Shader.makeLinearGradient(0f, h * 0.62f, 0f, h, intArrayOf(0xFFB9B9B9.toInt(), 0xFF6E6E6E.toInt()), null) })
        val rnd = Rnd(17)
        repeat(10) {
            val x = rnd.next() * w; val y = h * rnd.range(0.76f, 0.97f); val r = rnd.range(2f, 7f) * u
            c.drawOval(Rect.makeXYWH(x - r, y - r * 0.3f, r * 2, r * 0.6f), fill(0xFF5A5A5A.toInt()))
            c.drawOval(Rect.makeXYWH(x - r * 0.85f, y - r * 0.22f, r * 1.7f, r * 0.42f), fill(0xFF808080.toInt()))
        }
        // A tiny flag.
        c.drawLine(w * 0.2f, h * 0.66f, w * 0.2f, h * 0.5f, stroke(0xFFDDDDDD.toInt(), u * 0.4f))
        rect(w * 0.2f, h * 0.5f, w * 0.27f, h * 0.55f, VIOLET)
    }

    fun popArt() {
        rect(0f, 0f, w, h, 0xFFFFD60A.toInt())
        // Halftone dots.
        val step = u * 3.2f
        var y = 0f; var row = 0
        while (y < h + step) {
            var x = if (row % 2 == 0) 0f else step / 2
            while (x < w + step) {
                val k = 1f - (abs(x / w - 0.5f) + abs(y / h - 0.5f))
                c.drawCircle(x, y, step * 0.38f * k.coerceIn(0.2f, 1f), fill(0xFFFF6B35.toInt()))
                x += step
            }
            y += step * 0.87f; row++
        }
        // Burst rays.
        val cx = w * 0.5f; val cy = h * 0.45f
        for (i in 0 until 16) {
            val a0 = 2 * PI * i / 16; val a1 = a0 + PI / 16
            val R = max(w, h)
            if (i % 2 == 0) c.drawPath(Path().moveTo(cx, cy).lineTo(cx + R * cos(a0).toFloat(), cy + R * sin(a0).toFloat()).lineTo(cx + R * cos(a1).toFloat(), cy + R * sin(a1).toFloat()).closePath(), fill(0x33FFFFFF))
        }
        // Comic starburst.
        val burst = Path()
        for (k in 0 until 24) {
            val a = 2 * PI * k / 24
            val r = (if (k % 2 == 0) 0.3f else 0.2f) * h
            val x = cx + r * 1.4f * cos(a).toFloat(); val yy = cy + r * sin(a).toFloat()
            if (k == 0) burst.moveTo(x, yy) else burst.lineTo(x, yy)
        }
        burst.closePath()
        c.drawPath(burst, fill(0xFFE63946.toInt()))
        c.drawPath(burst, stroke(0xFF111111.toInt(), u * 0.8f))
        rect(0f, 0f, w, u * 1.2f, 0xFF111111.toInt()); rect(0f, h - u * 1.2f, w, h, 0xFF111111.toInt())
    }

    fun cats() {
        vGradient(0xFFFFE5EC.toInt(), 0xFFFFC2D1.toInt())
        val colors = intArrayOf(0xFF3D3D3D.toInt(), 0xFFF4A261.toInt(), 0xFFFFFFFF.toInt(), 0xFF8D99AE.toInt(), 0xFFE9C46A.toInt())
        val rows = 4; val cols = 9
        for (r in 0 until rows) for (k in 0 until cols) {
            val s = h / (rows * 2.4f) * (0.8f + r * 0.12f)
            val x = (k + 0.5f + (r % 2) * 0.5f) * w / cols
            val y = h * (0.18f + r * 0.23f)
            val col = colors[(r * 3 + k) % colors.size]
            // Body, head, ears, eyes — a cat soldier, ready.
            c.drawOval(Rect.makeXYWH(x - s * 0.55f, y + s * 0.4f, s * 1.1f, s * 1.0f), fill(col))
            c.drawCircle(x, y, s * 0.55f, fill(col))
            c.drawPath(Path().moveTo(x - s * 0.5f, y - s * 0.15f).lineTo(x - s * 0.42f, y - s * 0.8f).lineTo(x - s * 0.08f, y - s * 0.45f).closePath(), fill(col))
            c.drawPath(Path().moveTo(x + s * 0.5f, y - s * 0.15f).lineTo(x + s * 0.42f, y - s * 0.8f).lineTo(x + s * 0.08f, y - s * 0.45f).closePath(), fill(col))
            val eye = if (col == 0xFF3D3D3D.toInt()) 0xFFB5E48C.toInt() else 0xFF222222.toInt()
            c.drawCircle(x - s * 0.2f, y - s * 0.05f, s * 0.09f, fill(eye))
            c.drawCircle(x + s * 0.2f, y - s * 0.05f, s * 0.09f, fill(eye))
            c.drawCircle(x, y + s * 0.12f, s * 0.05f, fill(0xFFE5989B.toInt()))
            // A tiny helmet.
            c.drawArc(x - s * 0.5f, y - s * 0.62f, x + s * 0.5f, y + s * 0.1f, 180f, 180f, true, fill(0xFF6A994E.toInt()))
        }
    }

    fun island() {
        vGradient(0xFF4FC3F7.toInt(), 0xFFB3E5FC.toInt(), 0f, h * 0.6f)
        glow(w * 0.18f, h * 0.18f, h * 0.2f, 0x88FFF3B0.toInt())
        c.drawCircle(w * 0.18f, h * 0.18f, h * 0.07f, fill(0xFFFFF3B0.toInt()))
        vGradient(0xFF29B6F6.toInt(), 0xFF01579B.toInt(), h * 0.6f, h)
        // Clouds.
        for ((cx, cy) in listOf(w * 0.55f to h * 0.15f, w * 0.8f to h * 0.25f)) {
            for (k in -2..2) c.drawCircle(cx + k * u * 3.5f, cy - (2 - abs(k)) * u * 1.2f, u * 4f, fill(0xEEFFFFFF.toInt()))
        }
        // Island.
        c.drawOval(Rect.makeXYWH(w * 0.45f, h * 0.62f, w * 0.42f, h * 0.14f), fill(0xFFF6D186.toInt()))
        // Palm.
        val bx = w * 0.62f; val by = h * 0.68f
        val trunk = Path().moveTo(bx, by).quadTo(bx + u * 6, h * 0.48f, bx + u * 2, h * 0.3f)
        c.drawPath(trunk, stroke(0xFF8D6E63.toInt(), u * 1.8f))
        val tx = bx + u * 2; val ty = h * 0.3f
        for (k in 0 until 6) {
            val a = -PI + k * PI / 5
            val ex = tx + u * 13 * cos(a).toFloat(); val ey = ty + u * 7 * sin(a).toFloat() + u * 5
            c.drawPath(Path().moveTo(tx, ty).quadTo((tx + ex) / 2, ty - u * 4, ex, ey), stroke(0xFF2E7D32.toInt(), u * 2.2f))
        }
        c.drawCircle(tx - u, ty + u * 1.5f, u * 1.2f, fill(0xFF5D4037.toInt()))
        c.drawCircle(tx + u * 1.3f, ty + u * 1.8f, u * 1.2f, fill(0xFF5D4037.toInt()))
    }

    // ------------------------------------------------------------------ OSHI

    fun oshiGlow() {
        c.drawRect(Rect.makeWH(w, h), Paint().apply {
            shader = Shader.makeLinearGradient(0f, 0f, w, h, intArrayOf(0xFF1B0B4D.toInt(), VIOLET, BLUE), floatArrayOf(0f, 0.55f, 1f))
        })
        glow(w * 0.2f, h * 0.8f, w * 0.45f, withAlpha(PINK, 0.55f))
        glow(w * 0.85f, h * 0.15f, w * 0.35f, 0x5533D1FF)
        glow(w * 0.55f, h * 0.45f, w * 0.25f, 0x33FFFFFF)
    }

    fun oshiMesh() {
        vGradient(0xFF0D0B26.toInt(), 0xFF1A1050.toInt())
        val rnd = Rnd(42)
        val n = 34
        val xs = FloatArray(n) { rnd.next() * w }
        val ys = FloatArray(n) { rnd.next() * h }
        val reach = min(w, h) * 0.28f
        for (i in 0 until n) for (j in i + 1 until n) {
            val dx = xs[i] - xs[j]; val dy = ys[i] - ys[j]
            val d = kotlin.math.sqrt(dx * dx + dy * dy)
            if (d < reach) c.drawLine(xs[i], ys[i], xs[j], ys[j], stroke(withAlpha(if ((i + j) % 3 == 0) PINK else 0x8F6BFF, 0.55f * (1 - d / reach)), u * 0.25f))
        }
        for (i in 0 until n) {
            val col = if (i % 4 == 0) PINK else 0xFF8F6BFF.toInt()
            glow(xs[i], ys[i], u * 3f, withAlpha(col, 0.35f))
            c.drawCircle(xs[i], ys[i], u * 0.7f, fill(col))
        }
    }

    fun oshiSunset() {
        vGradient(0xFF240B5A.toInt(), VIOLET, 0f, h * 0.62f, floatArrayOf(0f, 0.45f, 1f), PINK)
        val sx = w * 0.5f; val sy = h * 0.5f; val sr = h * 0.22f
        c.save()
        c.clipRect(Rect.makeLTRB(0f, 0f, w, h * 0.62f))
        c.drawCircle(sx, sy, sr, Paint().apply {
            isAntiAlias = true
            shader = Shader.makeLinearGradient(0f, sy - sr, 0f, sy + sr, intArrayOf(0xFFFFD166.toInt(), 0xFFF0478F.toInt()), null)
        })
        var k = 0
        var y = sy
        while (y < sy + sr) { rect(sx - sr, y, sx + sr, y + u * (0.6f + k * 0.35f), 0xFF7A1FA0.toInt()); y += u * (2.6f + k * 0.4f); k++ }
        c.restore()
        // Grid floor.
        rect(0f, h * 0.62f, w, h, 0xFF14062E.toInt())
        val horizon = h * 0.62f
        for (i in -12..12) c.drawLine(w / 2 + i * w * 0.02f, horizon, w / 2 + i * w * 0.16f, h, stroke(withAlpha(PINK, 0.7f), u * 0.25f))
        var gy = horizon; var gap = u * 0.8f
        while (gy < h) { c.drawLine(0f, gy, w, gy, stroke(withAlpha(PINK, 0.7f), u * 0.25f)); gy += gap; gap *= 1.35f }
    }

    // ------------------------------------------------------------------ moving

    fun chalet(t: Double) {
        // Through the chalet's window: dusk mountains, then the warm wooden frame.
        vGradient(0xFF2B3A67.toInt(), 0xFFB5A8D6.toInt(), 0f, h * 0.75f)
        mountains(h * 0.75f, 4, 31, 0xFF5C6B9C.toInt(), 0xFFF1F4FF.toInt())
        mountains(h * 0.82f, 5, 32, 0xFF3E4A73.toInt(), 0xFFE3E8F7.toInt())
        rect(0f, h * 0.82f, w, h, 0xFFEFF3FB.toInt())
        // Fir trees on the snow.
        val rnd = Rnd(33)
        repeat(9) {
            val x = rnd.next() * w; val s = rnd.range(3f, 6f) * u; val y = h * rnd.range(0.84f, 0.95f)
            c.drawPath(Path().moveTo(x, y - s * 2.2f).lineTo(x - s * 0.8f, y).lineTo(x + s * 0.8f, y).closePath(), fill(0xFF2D4A3E.toInt()))
        }
        // Falling snow, two depths.
        snow(t, 140, 41, 0.35f, 1.0f, 0.9f)
        snow(t, 50, 42, 0.8f, 1.8f, 1.6f)
        // Window frame.
        val wood = 0xFF6B4226.toInt(); val f = u * 3.5f
        rect(0f, 0f, w, f, wood); rect(0f, h - f, w, h, wood); rect(0f, 0f, f, h, wood); rect(w - f, 0f, w, h, wood)
        rect(w / 2 - f / 3, 0f, w / 2 + f / 3, h, wood); rect(0f, h * 0.45f - f / 3, w, h * 0.45f + f / 3, wood)
        glow(0f, h, w * 0.35f, 0x55FF9E4A)
    }

    private fun snow(t: Double, n: Int, seed: Long, minR: Float, maxR: Float, speed: Float) {
        val rnd = Rnd(seed)
        repeat(n) {
            val x0 = rnd.next() * w; val phase = rnd.next(); val r = rnd.range(minR, maxR) * u
            val v = (0.05f + rnd.next() * 0.04f) * speed
            val y = (((phase + t * v) % 1.0) * (h + 2 * r) - r).toFloat()
            val x = x0 + sin(t * 0.8 + phase * 12).toFloat() * u * 1.5f
            c.drawCircle(x, y, r, fill(0xE6FFFFFF.toInt()))
        }
    }

    fun fireplace(t: Double) {
        rect(0f, 0f, w, h, 0xFF1A120E.toInt())
        // Stone surround.
        val rnd = Rnd(51)
        val l = w * 0.22f; val r = w * 0.78f; val top = h * 0.22f
        rect(l, top, r, h, 0xFF4A3F38.toInt())
        var y = top; var row = 0
        while (y < h) {
            var x = l + if (row % 2 == 0) 0f else u * 3
            while (x < r) {
                val bw = rnd.range(5f, 8f) * u
                rrect(x + u * 0.3f, y + u * 0.3f, min(x + bw, r) - u * 0.3f, y + u * 4.2f, u * 0.6f, withAlpha(0x7A6A5E, rnd.range(0.6f, 1f)))
                x += bw
            }
            y += u * 4.5f; row++
        }
        rect(l - u * 2, top - u * 3, r + u * 2, top, 0xFF5C3A21.toInt())
        // Hearth opening.
        val ol = w * 0.33f; val or = w * 0.67f; val ot = h * 0.45f; val ob = h * 0.92f
        rect(ol, ot, or, ob, 0xFF0C0806.toInt())
        val flicker = (0.85 + 0.15 * sin(t * 7.3) * sin(t * 3.1)).toFloat()
        glow((ol + or) / 2, ob, (or - ol) * 0.9f * flicker, 0x88FF7A1A.toInt())
        // Logs.
        c.drawRRect(RRect.makeLTRB(ol + u * 3, ob - u * 4, or - u * 3, ob - u, u * 1.5f), fill(0xFF5B3A24.toInt()))
        // Flames: each a teardrop whose height breathes.
        for (k in 0 until 7) {
            val fx = ol + (or - ol) * (0.15f + k * 0.117f)
            val hh = (ob - ot) * (0.35f + 0.25f * ((sin(t * (5.0 + k) + k * 1.7) + 1) / 2).toFloat()) * if (k == 3) 1.25f else 1f
            val wd = (or - ol) * 0.07f
            val sway = sin(t * 4 + k).toFloat() * wd * 0.4f
            val base = ob - u * 3
            val p = Path().moveTo(fx - wd, base).quadTo(fx - wd * 1.1f, base - hh * 0.5f, fx + sway, base - hh).quadTo(fx + wd * 1.1f, base - hh * 0.5f, fx + wd, base).closePath()
            c.drawPath(p, Paint().apply { isAntiAlias = true; shader = Shader.makeLinearGradient(0f, base, 0f, base - hh, intArrayOf(0xFFFFE066.toInt(), 0xFFFF8C1A.toInt(), 0x00E63900), floatArrayOf(0f, 0.5f, 1f)) })
        }
        glow(w / 2, h * 0.75f, w * 0.6f * flicker, 0x22FF9E4A)
    }

    fun rain(t: Double) {
        // Night street behind the glass: blurred bokeh, then drops running down.
        vGradient(0xFF0E1A2B.toInt(), 0xFF1D2D44.toInt())
        val rnd = Rnd(61)
        val bokeh = intArrayOf(0x66FFB703, 0x55FB8500, 0x5590E0EF, 0x55E63946, 0x44FFFFFF)
        repeat(26) {
            val x = rnd.next() * w; val y = h * rnd.range(0.35f, 0.95f); val r = rnd.range(3f, 9f) * u
            c.drawCircle(x, y, r, fill(bokeh[it % bokeh.size]))
        }
        // Static beads on the glass.
        repeat(90) { c.drawCircle(rnd.next() * w, rnd.next() * h, rnd.range(0.2f, 0.6f) * u, fill(0x55CFE8FF)) }
        // Running drops with a trail.
        repeat(26) {
            val x = rnd.next() * w; val phase = rnd.next(); val v = rnd.range(0.08f, 0.2f)
            val y = (((phase + t * v) % 1.0) * (h * 1.2) - h * 0.1).toFloat()
            val r = rnd.range(0.5f, 1.0f) * u
            c.drawLine(x, y - r * 14, x, y, stroke(0x33CFE8FF, r * 0.8f))
            c.drawOval(Rect.makeXYWH(x - r, y - r * 1.2f, r * 2, r * 2.4f), fill(0x99DDEEFF.toInt()))
        }
        // Falling rain, fast streaks.
        repeat(70) {
            val x = rnd.next() * w; val phase = rnd.next()
            val y = (((phase + t * 1.6) % 1.0) * (h + 40 * u) - 20 * u).toFloat()
            c.drawLine(x, y, x - u * 0.6f, y + u * 4, stroke(0x40FFFFFF, u * 0.15f))
        }
    }

    fun aurora(t: Double) {
        vGradient(0xFF020617.toInt(), 0xFF0B1E3A.toInt(), 0f, h)
        stars(110, 71, h * 0.8f, t)
        // Curtains: wavy ribbons, a green→clear vertical gradient each, drifting.
        val curtains = intArrayOf(0xFF3DFFA8.toInt(), 0xFF2AD6C8.toInt(), 0xFFB06CFF.toInt())
        for (k in curtains.indices) {
            val baseY = h * (0.38f + k * 0.07f)
            val amp = h * 0.06f
            val top = Path(); val n = 24
            for (i in 0..n) {
                val x = w * i / n
                val y = baseY + amp * sin(i * 0.45 + t * (0.35 + k * 0.12) + k).toFloat() + amp * 0.5f * sin(i * 0.17 - t * 0.2).toFloat()
                if (i == 0) top.moveTo(x, y) else top.lineTo(x, y)
            }
            val band = Path().apply { addPath(top) }
            for (i in n downTo 0) {
                val x = w * i / n
                val y = baseY - h * 0.25f + amp * sin(i * 0.45 + t * (0.35 + k * 0.12) + k).toFloat()
                band.lineTo(x, y)
            }
            band.closePath()
            c.drawPath(band, Paint().apply {
                isAntiAlias = true
                shader = Shader.makeLinearGradient(0f, baseY, 0f, baseY - h * 0.28f, intArrayOf(withAlpha(curtains[k], 0.55f), withAlpha(curtains[k], 0f)), null)
                maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, u * 1.5f, true)
            })
        }
        mountains(h * 0.86f, 6, 72, 0xFF050A14.toInt())
        rect(0f, h * 0.86f, w, h, 0xFF050A14.toInt())
    }

    fun city(t: Double) {
        vGradient(0xFF070B1F.toInt(), 0xFF3A1F5C.toInt(), 0f, h * 0.8f)
        stars(30, 81, h * 0.3f)
        val rnd = Rnd(82)
        var x = 0f
        val base = h * 0.8f
        var b = 0
        while (x < w) {
            val bw = rnd.range(0.06f, 0.12f) * w
            val bh = rnd.range(0.25f, 0.6f) * h
            rect(x, base - bh, x + bw - u * 0.5f, base, 0xFF10142E.toInt())
            var wy = base - bh + u * 1.6f
            var row = 0
            while (wy < base - u) {
                var wx = x + u
                var col = 0
                while (wx < x + bw - u * 1.6f) {
                    // Each window has its own slow on/off rhythm.
                    val seed = (b * 977 + row * 31 + col * 7)
                    val period = 4.0 + (seed % 9)
                    val on = ((floor((t + seed % 13) / period).toInt() + seed) % 3) != 0
                    if (on) rect(wx, wy, wx + u * 0.9f, wy + u * 1.1f, if (seed % 5 == 0) 0xCCB8E0FF.toInt() else 0xCCFFD27F.toInt())
                    wx += u * 1.9f; col++
                }
                wy += u * 2.3f; row++
            }
            if (bh > 0.5f * h) {
                c.drawLine(x + bw / 2, base - bh, x + bw / 2, base - bh - u * 4, stroke(0xFF2A2F55.toInt(), u * 0.3f))
                if (sin(t * 3 + b).toFloat() > 0) { glow(x + bw / 2, base - bh - u * 4, u * 2.5f, 0xAAFF2E2E.toInt()); c.drawCircle(x + bw / 2, base - bh - u * 4, u * 0.5f, fill(0xFFFF4D4D.toInt())) }
            }
            x += bw; b++
        }
        // Road with light trails.
        rect(0f, base, w, h, 0xFF0A0A14.toInt())
        repeat(8) { i ->
            val lane = i % 2
            val speed = 0.12 + (i % 4) * 0.03
            val pos = ((t * speed + i * 0.137) % 1.0).toFloat()
            val xx = if (lane == 0) pos * (w + 20 * u) - 10 * u else w - pos * (w + 20 * u) + 10 * u
            val yy = base + u * (3 + lane * 4)
            val col = if (lane == 0) 0xFFFF3B3B.toInt() else 0xFFFFF4C2.toInt()
            val dir = if (lane == 0) -1 else 1
            c.drawLine(xx, yy, xx + dir * u * 9, yy, stroke(withAlpha(col, 0.35f), u * 0.7f))
            c.drawCircle(xx, yy, u * 0.6f, fill(col))
        }
    }

    fun waves(t: Double) {
        vGradient(0xFF89C2D9.toInt(), 0xFFFFE5B4.toInt(), 0f, h * 0.5f)
        glow(w * 0.7f, h * 0.42f, h * 0.25f, 0x88FFF1C1.toInt())
        c.drawCircle(w * 0.7f, h * 0.42f, h * 0.08f, fill(0xFFFFF6D5.toInt()))
        val layers = intArrayOf(0xFF4A90B8.toInt(), 0xFF2F77A6.toInt(), 0xFF1F5F8B.toInt(), 0xFF154B6E.toInt(), 0xFF0E3A56.toInt())
        for (k in layers.indices) {
            val baseY = h * (0.5f + k * 0.1f)
            val amp = u * (0.8f + k * 0.9f)
            val p = Path().moveTo(0f, h)
            val n = 40
            for (i in 0..n) {
                val x = w * i / n
                val y = baseY + amp * sin(i * (0.5 - k * 0.05) + t * (0.8 + k * 0.25) * (if (k % 2 == 0) 1 else -1)).toFloat()
                p.lineTo(x, y)
            }
            p.lineTo(w, h).closePath()
            c.drawPath(p, fill(layers[k]))
            // Foam on the crests.
            val foam = Path()
            for (i in 0..n) {
                val x = w * i / n
                val y = baseY + amp * sin(i * (0.5 - k * 0.05) + t * (0.8 + k * 0.25) * (if (k % 2 == 0) 1 else -1)).toFloat()
                if (i == 0) foam.moveTo(x, y) else foam.lineTo(x, y)
            }
            c.drawPath(foam, stroke(0x55FFFFFF, u * 0.35f))
        }
    }
}
