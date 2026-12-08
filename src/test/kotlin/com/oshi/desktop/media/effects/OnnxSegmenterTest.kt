package com.oshi.desktop.media.effects

import ai.onnxruntime.OrtEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** __LIVE_CAMERA_EFFECTS_2026_12_02__ The model engine, its fallback, and the real model when bundled. */
class OnnxSegmenterTest {

    @Test fun `ONNX Runtime loads on this host`() {
        // The natives for macOS arm64, Linux x64/arm64 and Windows x64 ship in the jar; an Intel
        // Mac has none (1.31 publishes no osx-x64) and is skipped — the app falls back there.
        val intelMac = System.getProperty("os.name").lowercase().contains("mac") && System.getProperty("os.arch") != "aarch64"
        assumeTrue("no ONNX Runtime native for Intel macOS", !intelMac)
        assertNotNull(OrtEnvironment.getEnvironment())
    }

    @Test fun `model output - probabilities pass through, logits get a sigmoid, two channels take the person`() {
        assertEquals(0.3f, OnnxSegmenter.toProbabilities(floatArrayOf(0.3f, 0.9f), 2)[0], 1e-6f)
        val logits = OnnxSegmenter.toProbabilities(floatArrayOf(-8f, 8f), 2)
        assertTrue(logits[0] < 0.01f && logits[1] > 0.99f)
        val two = OnnxSegmenter.toProbabilities(floatArrayOf(0.9f, 0.1f, 0.1f, 0.9f), 2)
        assertEquals(0.1f, two[0], 1e-6f); assertEquals(0.9f, two[1], 1e-6f)
    }

    @Test fun `without a model the app falls back to Learn my room`() {
        val none = AutoSegmenter(model = { null })
        assertTrue(none.needsRoom)
        assertFalse(none.usingModel)
        val broken = AutoSegmenter(model = { throw UnsatisfiedLinkError("no native") })
        assertTrue(broken.needsRoom)
        val failing = AutoSegmenter(model = { OnnxSegmenter { byteArrayOf(1, 2, 3) } })   // not an ONNX file
        assertTrue(failing.needsRoom)
    }

    @Test fun `the bundled model finds a person-shaped figure and not the empty wall`() {
        val bytes = OnnxSegmenter.bundledModel()
        assumeTrue("segmentation model not bundled in this checkout", bytes != null)
        val seg = OnnxSegmenter { bytes }
        val auto = AutoSegmenter(model = { seg })
        assertFalse(auto.needsRoom)
        val w = 640; val h = 360
        // A flat grey wall with a drawn head-and-shoulders silhouette in skin and shirt colours.
        val px = IntArray(w * h) { (0xFF shl 24) or (0xB4 shl 16) or (0xB8 shl 8) or 0xBC }
        fun fillEllipse(cx: Int, cy: Int, rx: Int, ry: Int, c: Int) {
            for (y in maxOf(0, cy - ry) until minOf(h, cy + ry)) for (x in maxOf(0, cx - rx) until minOf(w, cx + rx)) {
                val dx = (x - cx).toFloat() / rx; val dy = (y - cy).toFloat() / ry
                if (dx * dx + dy * dy <= 1f) px[y * w + x] = c
            }
        }
        fillEllipse(320, 380, 170, 150, (0xFF shl 24) or (0x2A shl 16) or (0x4D shl 8) or 0x8C)   // shoulders
        fillEllipse(320, 160, 62, 82, (0xFF shl 24) or (0xE0 shl 16) or (0xAC shl 8) or 0x8A)     // face
        fillEllipse(320, 95, 66, 34, (0xFF shl 24) or (0x3B shl 16) or (0x2A shl 8) or 0x1E)      // hair
        var mask: Mask? = null
        repeat(3) { mask = seg.segment(px, w, h, it * 33L) }
        val m = mask!!
        assertEquals(m.width * m.height, m.alpha.size)
        assertTrue(m.alpha.all { it in 0f..1f })
        val wall = Pixels.maskAt(m, 40, 40, w, h)
        val body = Pixels.maskAt(m, 320, 300, w, h)
        println("model: ${m.width}x${m.height}, inference ${seg.lastInferenceMs} ms, wall=$wall body=$body")
        assertTrue("wall=$wall body=$body", body > wall)
        seg.release()
    }
}
