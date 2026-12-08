package com.oshi.desktop.media.effects

import com.oshi.desktop.call.video.FfmpegVideo
import com.oshi.desktop.call.video.Scaler
import com.oshi.desktop.call.video.SyntheticCamera
import com.oshi.desktop.store.CameraEffectsPreferences
import org.bytedeco.ffmpeg.global.avutil
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.abs

/** __LIVE_CAMERA_EFFECTS_2026_12_02__ The pure pieces of the camera's Effects, on tiny pictures. */
class CameraEffectsTest {

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun r(p: Int) = (p shr 16) and 0xFF
    private fun g(p: Int) = (p shr 8) and 0xFF
    private fun b(p: Int) = p and 0xFF
    private val sample = intArrayOf(rgb(200, 150, 120), rgb(30, 60, 200), rgb(128, 128, 128), rgb(10, 240, 40), rgb(255, 255, 255), rgb(0, 0, 0))

    // ------------------------------------------------------------------ filters

    @Test fun `Natural is the identity and every other filter changes the picture`() {
        for (f in CameraFilter.entries) {
            val px = sample.copyOf()
            f.apply(px)
            if (f == CameraFilter.NATURAL) assertArrayEquals(sample, px)
            else assertFalse("${f.id} changed nothing", px.contentEquals(sample))
        }
    }

    @Test fun `B&W has no colour left and keeps alpha`() {
        val px = sample.copyOf()
        CameraFilter.MONO.apply(px)
        for (p in px) { assertEquals(r(p), g(p)); assertEquals(g(p), b(p)); assertEquals(0xFF, p ushr 24) }
    }

    @Test fun `contrast pivots on mid grey and saturation 1 is the identity`() {
        val px = intArrayOf(rgb(128, 128, 128))
        ColorMatrices.apply(ColorMatrices.contrast(1.5f), px)
        assertTrue(abs(r(px[0]) - 128) <= 1)
        val p2 = sample.copyOf()
        ColorMatrices.apply(ColorMatrices.saturation(1f), p2)
        for (i in sample.indices) assertTrue(abs(r(p2[i]) - r(sample[i])) <= 1)
    }

    @Test fun `concat applies left to right`() {
        // brighten then double ≠ double then brighten.
        val a = ColorMatrices.concat(ColorMatrices.brightness(0.1f), ColorMatrices.scale(2f, 2f, 2f))
        val b = ColorMatrices.concat(ColorMatrices.scale(2f, 2f, 2f), ColorMatrices.brightness(0.1f))
        assertEquals(0.2f, a[4], 1e-5f)
        assertEquals(0.1f, b[4], 1e-5f)
        assertArrayEquals(ColorMatrices.IDENTITY, ColorMatrices.concat(ColorMatrices.IDENTITY, ColorMatrices.IDENTITY), 0f)
    }

    @Test fun `filters have ten unique ids, wrap with arrow keys and fall back to Natural`() {
        assertEquals(10, CameraFilter.entries.size)
        assertEquals(CameraFilter.entries.size, CameraFilter.entries.map { it.id }.toSet().size)
        assertEquals(CameraFilter.OSHI, CameraFilter.NATURAL.step(-1))
        assertEquals(CameraFilter.NATURAL, CameraFilter.OSHI.step(1))
        assertEquals(CameraFilter.NATURAL, CameraFilter.byId("nope"))
        assertEquals(CameraFilter.WARM, CameraFilter.byId("warm"))
    }

    // ------------------------------------------------------------------ pixels

    @Test fun `box blur keeps a flat picture exactly flat`() {
        val flat = IntArray(20 * 10) { rgb(90, 140, 30) }
        assertArrayEquals(flat, Pixels.boxBlur(flat, 20, 10, 3, passes = 3))
    }

    @Test fun `composite follows the mask - person, room and the halfway blend`() {
        val w = 4; val h = 2
        val fg = IntArray(w * h) { rgb(200, 100, 0) }
        val bg = IntArray(w * h) { rgb(0, 100, 200) }
        val all = fg.copyOf(); Pixels.composite(all, bg, w, h, Mask(2, 1, floatArrayOf(1f, 1f)))
        assertArrayEquals(fg, all)
        val none = fg.copyOf(); Pixels.composite(none, bg, w, h, Mask(2, 1, floatArrayOf(0f, 0f)))
        assertArrayEquals(bg, none)
        val half = fg.copyOf(); Pixels.composite(half, bg, w, h, Mask(1, 1, floatArrayOf(0.5f)))
        for (p in half) { assertEquals(100, r(p)); assertEquals(100, g(p)); assertEquals(100, b(p)) }
    }

    @Test fun `a low-resolution mask is sampled bilinearly`() {
        val m = Mask(2, 1, floatArrayOf(0f, 1f))
        assertEquals(0f, Pixels.maskAt(m, 0, 0, 8, 1), 1e-6f)
        assertEquals(1f, Pixels.maskAt(m, 7, 0, 8, 1), 1e-6f)
        val mid = Pixels.maskAt(m, 4, 0, 8, 1)
        assertTrue(mid > 0.3f && mid < 0.8f)
    }

    @Test fun `downscale averages areas`() {
        val src = intArrayOf(rgb(0, 0, 0), rgb(200, 200, 200), rgb(0, 0, 0), rgb(200, 200, 200))
        val d = Pixels.downscale(src, 2, 2, 1, 1)
        assertEquals(100, r(d[0]))
    }

    // ------------------------------------------------------------------ beauty

    @Test fun `touch-up at strength 0 is the identity`() {
        val px = IntArray(32 * 32) { rgb(180 + it % 7, 130, 110) }
        val copy = px.copyOf()
        Beauty.apply(px, 32, 32, 0f)
        assertArrayEquals(copy, px)
    }

    @Test fun `touch-up smooths skin noise but keeps a hard edge`() {
        val w = 64; val h = 64
        val rnd = java.util.Random(1)
        // Left: noisy skin. Right half below row 32: black — a hard edge to keep.
        val px = IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            if (x >= 48 && y >= 32) rgb(0, 0, 0) else { val n = rnd.nextInt(17) - 8; rgb(200 + n, 150 + n, 125 + n) }
        }
        fun variance(a: IntArray): Double {
            val vals = (8 until 40).flatMap { y -> (8 until 40).map { x -> r(a[y * w + x]).toDouble() } }
            val m = vals.average(); return vals.sumOf { (it - m) * (it - m) } / vals.size
        }
        val before = variance(px)
        Beauty.apply(px, w, h, 1f)
        assertTrue("noise not reduced: $before → ${variance(px)}", variance(px) < before * 0.5)
        // The black block stays dark next to bright skin.
        assertTrue(r(px[50 * w + 60]) < 40)
        assertTrue(r(px[50 * w + 30]) > 150)
        assertTrue(Beauty.skinWeight(200, 150, 125) > 0.8f)
        assertTrue(Beauty.skinWeight(30, 60, 200) < 0.1f)
    }

    // ------------------------------------------------------------------ segmentation

    private fun room(w: Int, h: Int, gain: Float = 1f) = IntArray(w * h) { i ->
        val x = i % w; val y = i / w
        val base = if ((x / 8 + y / 8) % 2 == 0) 90 else 160
        val v = (base * gain).toInt().coerceIn(0, 255)
        rgb(v, (v * 0.9f).toInt(), (v * 0.7f).toInt())
    }

    @Test fun `the clean plate needs the room, then finds the person and ignores an exposure change`() {
        val w = 64; val h = 48
        val seg = CleanPlateSegmenter(workWidth = 32, graceMs = 0, learnMs = 100)
        assertEquals(SegmentationEngine.Status.NEEDS_ROOM, seg.status)
        assertNull(seg.segment(room(w, h), w, h, 0))
        seg.learn(1_000)
        assertEquals(SegmentationEngine.Status.LEARNING, seg.status)
        for (t in 1_000L..1_100L step 20) assertNull(seg.segment(room(w, h), w, h, t))
        assertEquals(SegmentationEngine.Status.READY, seg.status)

        // A person: a block of a colour the room never has, in the middle. Room re-exposed ×1.15.
        val frame = room(w, h, gain = 1.15f)
        for (y in 12 until 40) for (x in 20 until 44) frame[y * w + x] = rgb(40, 200, 60)
        var m: Mask? = null
        repeat(4) { m = seg.segment(frame, w, h, 2_000L + it * 33) }
        val mask = m!!
        assertTrue("person not found", Pixels.maskAt(mask, 32, 26, w, h) > 0.8f)
        assertTrue("room counted as person", Pixels.maskAt(mask, 4, 4, w, h) < 0.2f)
        assertTrue("room counted as person", Pixels.maskAt(mask, 60, 44, w, h) < 0.2f)

        seg.reset()
        assertEquals(SegmentationEngine.Status.NEEDS_ROOM, seg.status)
    }

    // ------------------------------------------------------------------ catalog + rendering (Skia)

    @Test fun `the background library - at least 16 scenes, every shelf filled, moving ones move`() {
        assertTrue(Scene.entries.size >= 16)
        assertEquals(Scene.entries.size, Scene.entries.map { it.id }.toSet().size)
        for (c in SceneCategory.entries) assertTrue(c.id, Scene.inCategory(c).isNotEmpty())
        assertTrue(Scene.entries.count { it.animated } >= 6)
        for (s in Scene.entries) {
            val a = SceneRenderer.render(s, 64, 36, 0.0)
            assertEquals(64 * 36, a.size)
            assertTrue("${s.id} is a flat colour", a.toSet().size > 8)
            assertTrue("${s.id} is not opaque", a.all { it ushr 24 == 0xFF })
            if (s.animated) assertFalse("${s.id} does not move", a.contentEquals(SceneRenderer.render(s, 64, 36, 1.7)))
        }
    }

    @Test fun `every label has an English string`() {
        val en = JSONObject(File("i18n-src/camera-effects/en.json").readText())
        val keys = Scene.entries.map { it.nameKey } + SceneCategory.entries.map { it.nameKey } + CameraFilter.entries.map { it.nameKey }
        for (k in keys) assertTrue(k, en.has(k))
    }

    // ------------------------------------------------------------------ processor

    private class FixedMask(private val value: Float) : SegmentationEngine {
        override val needsRoom = false
        override val status = SegmentationEngine.Status.READY
        override fun segment(argb: IntArray, w: Int, h: Int, nowMs: Long) = Mask(2, 2, FloatArray(4) { value })
        override fun reset() {}
    }

    @Test fun `no effect leaves the frame untouched, an all-room mask shows only the scene`() {
        val w = 48; val h = 27
        val frame = IntArray(w * h) { rgb(10 + it % 200, 50, 90) }
        assertTrue(CameraEffects().isIdentity)
        val p = EffectsProcessor(FixedMask(0f))
        assertArrayEquals(frame, p.process(frame.copyOf(), w, h, CameraEffects(), 0))
        val scene = p.process(frame.copyOf(), w, h, CameraEffects(background = BackgroundChoice.Of(Scene.OSHI_GLOW)), 0)
        assertArrayEquals(SceneRenderer.render(Scene.OSHI_GLOW, w, h), scene)
        // All person: the background is chosen but nothing of it shows.
        val person = EffectsProcessor(FixedMask(1f)).process(frame.copyOf(), w, h, CameraEffects(background = BackgroundChoice.Blur), 0)
        assertArrayEquals(frame, person)
    }

    @Test fun `a picture that cannot be opened is reported and leaves the frame alone`() {
        val w = 16; val h = 9
        val frame = IntArray(w * h) { rgb(1, 2, 3) }
        val p = EffectsProcessor(FixedMask(0f), loadImage = { null })
        val out = p.process(frame.copyOf(), w, h, CameraEffects(background = BackgroundChoice.Custom("/nowhere.png")), 0)
        assertTrue(p.customFailed)
        assertArrayEquals(frame, out)
    }

    // ------------------------------------------------------------------ preferences

    @Test fun `preferences round-trip and a damaged file gives a plain camera`() {
        val dir = Files.createTempDirectory("camfx").toFile()
        try {
            val f = File(dir, CameraEffectsPreferences.FILE_NAME)
            val prefs = CameraEffectsPreferences(f)
            assertEquals(CameraEffectsPreferences.Stored(), prefs.load())
            val s = CameraEffectsPreferences.Stored(
                CameraEffects(BackgroundChoice.Of(Scene.MOVE_CHALET), beautyOn = true, beauty = 0.4f, filter = CameraFilter.CINEMA),
                inCalls = true,
            )
            prefs.save(s)
            assertEquals(s, prefs.load())
            val custom = CameraEffectsPreferences.Stored(CameraEffects(BackgroundChoice.Custom("/tmp/x.png")))
            prefs.save(custom)
            assertEquals(custom, prefs.load())
            f.writeText("{not json")
            assertEquals(CameraEffectsPreferences.Stored(), prefs.load())
            f.writeText("""{"filter":"neon","background":"scene:gone","beauty":7}""")
            val odd = prefs.load()
            assertEquals(CameraFilter.NATURAL, odd.effects.filter)
            assertEquals(BackgroundChoice.None, odd.effects.background)
            assertEquals(1f, odd.effects.beauty, 0f)
            assertEquals(BackgroundChoice.None, BackgroundChoice.parse("custom", null))
        } finally { dir.deleteRecursively() }
    }

    // ------------------------------------------------------------------ the camera wrapper (FFmpeg)

    @Test fun `the wrapper bakes the look into the encoder frame and the preview`() {
        assumeTrue("FFmpeg natives not loadable here", FfmpegVideo.load().isSuccess)
        var fx: CameraEffects? = CameraEffects(filter = CameraFilter.MONO)
        val src = EffectsVideoSource(SyntheticCamera(160, 90, 30), FixedMask(1f), { fx })
        try {
            val shot = src.next(wantPreview = true)!!
            assertNotNull(shot.preview)
            Scaler(160, 90, avutil.AV_PIX_FMT_YUV420P, 160, 90, avutil.AV_PIX_FMT_BGRA).use { s ->
                s.scale(shot.yuv)
                val px = s.toImage().argb
                // B&W in, B&W out (within YUV round-trip error).
                assertTrue(px.all { abs(r(it) - g(it)) <= 6 && abs(g(it) - b(it)) <= 6 })
            }
            fx = null
            val plain = src.next(wantPreview = false)!!
            Scaler(160, 90, avutil.AV_PIX_FMT_YUV420P, 160, 90, avutil.AV_PIX_FMT_BGRA).use { s ->
                s.scale(plain.yuv)
                assertNotEquals("pass-through lost the colour", 0, s.toImage().argb.count { abs(r(it) - b(it)) > 30 })
            }
        } finally { src.close() }
    }
}
