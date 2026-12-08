package com.oshi.desktop.media.effects

import kotlin.math.abs
import kotlin.math.max

/**
 * __LIVE_CAMERA_EFFECTS_2026_12_02__ Who is the person and what is the room — the one piece a
 * replaced or blurred background needs.
 *
 * Two engines: [OnnxSegmenter] (MediaPipe selfie segmentation through ONNX Runtime — the
 * default) and, only when that cannot load on this machine, [CleanPlateSegmenter], which needs
 * no model and no green screen: it learns the empty room once ("Learn my room"), then calls
 * everything that differs from it "person". [AutoSegmenter] picks.
 */
interface SegmentationEngine {
    enum class Status { NEEDS_ROOM, LEARNING, READY }

    /** True when the engine needs the empty room first (the UI shows "Learn my room"). */
    val needsRoom: Boolean
    val status: Status

    /** Start learning the empty room ([needsRoom] engines only). */
    fun learn(nowMs: Long) {}

    /** The person mask for this frame, or null when there is none yet (no room learned). */
    fun segment(argb: IntArray, w: Int, h: Int, nowMs: Long): Mask?

    fun reset()

    /** Free heavy resources (a model session) while no background effect is in use. */
    fun release() {}
}

/**
 * Background subtraction against a learned "clean plate".
 *
 * Works at [workWidth] pixels wide (≈128): cheap enough for every frame in pure Kotlin, and the
 * coarseness is a feature — sensor noise and compression shimmer average out. Steps per frame:
 * 1. downscale + light blur;
 * 2. exposure compensation: webcams re-expose when someone walks in, so the room is compared
 *    after a global gain (the MEDIAN frame/room luma ratio — the median, so the person, a
 *    minority of pixels, does not drag it);
 * 3. per-pixel colour distance → soft threshold;
 * 4. close small holes (blur, re-threshold), feather the edge (blur);
 * 5. temporal smoothing with the previous mask, so the edge does not boil.
 *
 * Learning: [learn] waits [graceMs] (time to step out of the picture), then averages
 * [learnMs] of frames.
 */
class CleanPlateSegmenter(
    private val workWidth: Int = 128,
    private val graceMs: Long = 2_500L,
    private val learnMs: Long = 1_500L,
) : SegmentationEngine {
    override val needsRoom = true

    @Volatile override var status = SegmentationEngine.Status.NEEDS_ROOM
        private set

    private var learnFrom = 0L
    private var learnUntil = 0L
    private var acc: FloatArray? = null
    private var accN = 0
    private var plate: FloatArray? = null       // r,g,b per small pixel, 0‥255
    private var plateW = 0
    private var plateH = 0
    private var previous: FloatArray? = null

    @Synchronized override fun learn(nowMs: Long) {
        learnFrom = nowMs + graceMs
        learnUntil = learnFrom + learnMs
        acc = null; accN = 0; previous = null
        status = SegmentationEngine.Status.LEARNING
    }

    @Synchronized override fun reset() {
        plate = null; acc = null; accN = 0; previous = null
        status = SegmentationEngine.Status.NEEDS_ROOM
    }

    @Synchronized override fun segment(argb: IntArray, w: Int, h: Int, nowMs: Long): Mask? {
        if (w < 2 || h < 2) return null
        val sw = minOf(workWidth, w)
        val sh = max(1, sw * h / w)
        val small = Pixels.boxBlur(Pixels.downscale(argb, w, h, sw, sh), sw, sh, 1)

        if (status == SegmentationEngine.Status.LEARNING) {
            if (nowMs >= learnFrom) {
                val a = acc?.takeIf { it.size == sw * sh * 3 } ?: FloatArray(sw * sh * 3).also { acc = it; accN = 0 }
                for (i in small.indices) {
                    val p = small[i]
                    a[i * 3] += ((p shr 16) and 0xFF).toFloat()
                    a[i * 3 + 1] += ((p shr 8) and 0xFF).toFloat()
                    a[i * 3 + 2] += (p and 0xFF).toFloat()
                }
                accN++
                if (nowMs >= learnUntil && accN > 0) {
                    plate = FloatArray(a.size) { a[it] / accN }
                    plateW = sw; plateH = sh
                    acc = null
                    status = SegmentationEngine.Status.READY
                }
            }
            return null
        }
        val pl = plate ?: return null
        if (plateW != sw || plateH != sh) { reset(); return null }   // the camera changed size

        val gain = exposureGain(small, pl)
        val n = sw * sh
        val m = FloatArray(n)
        for (i in 0 until n) {
            val p = small[i]
            val dr = abs(((p shr 16) and 0xFF) - pl[i * 3] * gain)
            val dg = abs(((p shr 8) and 0xFF) - pl[i * 3 + 1] * gain)
            val db = abs((p and 0xFF) - pl[i * 3 + 2] * gain)
            m[i] = Pixels.smoothstep(LOW, HIGH, max(dr, max(dg, db)))
        }
        // Close holes inside the person, drop specks in the room, then feather.
        Pixels.blurPlane(m, sw, sh, 2)
        for (i in 0 until n) m[i] = Pixels.smoothstep(0.30f, 0.60f, m[i])
        Pixels.blurPlane(m, sw, sh, 1)
        previous?.takeIf { it.size == n }?.let { prev -> for (i in 0 until n) m[i] = prev[i] * 0.35f + m[i] * 0.65f }
        Pixels.clampUnit(m)
        previous = m.copyOf()
        return Mask(sw, sh, m)
    }

    companion object {
        /** Colour distance (0‥255, worst channel) below which a pixel is surely the room… */
        const val LOW = 16f
        /** …and above which it is surely not. */
        const val HIGH = 42f

        /** Median of frame-luma / room-luma, clamped to a plausible exposure change. */
        internal fun exposureGain(small: IntArray, plate: FloatArray): Float {
            val ratios = FloatArray(small.size)
            var k = 0
            for (i in small.indices) {
                val p = small[i]
                val l = 0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)
                val lp = 0.299f * plate[i * 3] + 0.587f * plate[i * 3 + 1] + 0.114f * plate[i * 3 + 2]
                if (lp > 12f) ratios[k++] = l / lp
            }
            if (k == 0) return 1f
            val sorted = ratios.copyOf(k).also { it.sort() }
            return sorted[k / 2].coerceIn(0.7f, 1.4f)
        }
    }
}
