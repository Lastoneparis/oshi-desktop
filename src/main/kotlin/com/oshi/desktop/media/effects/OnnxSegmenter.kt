package com.oshi.desktop.media.effects

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.nio.FloatBuffer
import kotlin.math.exp

/**
 * __LIVE_CAMERA_EFFECTS_2026_12_02__ Person segmentation with a learned model: MediaPipe Selfie
 * Segmentation (landscape, 256×144, Apache-2.0) run by ONNX Runtime on the CPU. No room to
 * learn, no green screen — it simply knows what a person looks like.
 *
 * - The session is created lazily, on the first frame that needs a mask, and closed by
 *   [release] (called when no background effect is in use), so a camera without effects never
 *   loads the ~45 MB native library or holds the model.
 * - The frame is sampled at the model's own input size (read from the model, NCHW or NHWC),
 *   values 0‥1; the output is taken as a probability (a sigmoid is applied if the model gives
 *   logits), sharpened a little, feathered, and smoothed over time so the edge does not boil.
 *
 * [MODEL_RESOURCE] is bundled in the jar; see licenses/THIRD_PARTY_NOTICES.txt.
 */
class OnnxSegmenter(private val modelBytes: () -> ByteArray?) : SegmentationEngine {
    override val needsRoom = false
    override val status = SegmentationEngine.Status.READY

    private var session: OrtSession? = null
    private var inputName = ""
    private var nchw = true
    private var inW = DEFAULT_W
    private var inH = DEFAULT_H
    private var previous: FloatArray? = null
    private var input: FloatArray? = null

    /** Run time of the last model inference, ms (shown in tests/benchmarks). */
    @Volatile var lastInferenceMs = 0.0
        private set

    @Synchronized private fun open(): OrtSession {
        session?.let { return it }
        val bytes = modelBytes() ?: throw IllegalStateException("segmentation model not bundled")
        val env = OrtEnvironment.getEnvironment()
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(2)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        val s = env.createSession(bytes, opts)
        val (name, node) = s.inputInfo.entries.first().let { it.key to it.value }
        inputName = name
        val shape = (node.info as TensorInfo).shape
        require(shape.size == 4) { "unexpected model input rank ${shape.size}" }
        nchw = shape[1] == 3L
        val h = if (nchw) shape[2] else shape[1]
        val w = if (nchw) shape[3] else shape[2]
        inH = if (h > 0) h.toInt() else DEFAULT_H
        inW = if (w > 0) w.toInt() else DEFAULT_W
        session = s
        return s
    }

    @Synchronized override fun segment(argb: IntArray, w: Int, h: Int, nowMs: Long): Mask? {
        if (w < 2 || h < 2) return null
        val s = open()
        val n = inW * inH
        val x = input?.takeIf { it.size == n * 3 } ?: FloatArray(n * 3).also { input = it }
        fillInput(argb, w, h, x)
        val shape = if (nchw) longArrayOf(1, 3, inH.toLong(), inW.toLong()) else longArrayOf(1, inH.toLong(), inW.toLong(), 3)
        val t0 = System.nanoTime()
        val raw: FloatArray = OnnxTensor.createTensor(OrtEnvironment.getEnvironment(), FloatBuffer.wrap(x), shape).use { tensor ->
            s.run(mapOf(inputName to tensor)).use { result ->
                val out = result.get(0) as OnnxTensor
                val fb = out.floatBuffer
                FloatArray(fb.remaining()).also { fb.get(it) }
            }
        }
        lastInferenceMs = (System.nanoTime() - t0) / 1e6
        val m = toProbabilities(raw, n)
        for (i in 0 until n) m[i] = Pixels.smoothstep(0.25f, 0.75f, m[i])
        Pixels.blurPlane(m, inW, inH, 1)
        previous?.takeIf { it.size == n }?.let { prev -> for (i in 0 until n) m[i] = prev[i] * 0.4f + m[i] * 0.6f }
        Pixels.clampUnit(m)
        previous = m.copyOf()
        return Mask(inW, inH, m)
    }

    /** Bilinear-free nearest-area sampling is enough at 256×144: box-average each cell. */
    private fun fillInput(argb: IntArray, w: Int, h: Int, x: FloatArray) {
        val small = Pixels.downscale(argb, w, h, inW, inH)
        val n = inW * inH
        for (i in 0 until n) {
            val p = small[i]
            val r = ((p shr 16) and 0xFF) / 255f
            val g = ((p shr 8) and 0xFF) / 255f
            val b = (p and 0xFF) / 255f
            if (nchw) { x[i] = r; x[n + i] = g; x[2 * n + i] = b }
            else { x[i * 3] = r; x[i * 3 + 1] = g; x[i * 3 + 2] = b }
        }
    }

    override fun reset() { synchronized(this) { previous = null } }

    /** Close the session (no background in use); the next [segment] reopens it. */
    @Synchronized override fun release() {
        runCatching { session?.close() }
        session = null
        previous = null
    }

    companion object {
        const val MODEL_RESOURCE = "/models/selfie_segmentation_landscape.onnx"
        const val DEFAULT_W = 256
        const val DEFAULT_H = 144

        fun bundledModel(): ByteArray? =
            OnnxSegmenter::class.java.getResourceAsStream(MODEL_RESOURCE)?.use { it.readBytes() }

        /**
         * One person channel of [n] pixels. Two channels (background, person) take the person
         * one; logits (anything outside 0‥1) go through a sigmoid.
         */
        internal fun toProbabilities(raw: FloatArray, n: Int): FloatArray {
            val m = when (raw.size) {
                n -> raw.copyOf()
                2 * n -> FloatArray(n) { raw[n + it] }
                else -> throw IllegalStateException("unexpected model output size ${raw.size} for $n pixels")
            }
            var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
            for (v in m) { if (v < lo) lo = v; if (v > hi) hi = v }
            if (lo < -0.01f || hi > 1.01f) for (i in m.indices) m[i] = 1f / (1f + exp(-m[i]))
            return m
        }
    }
}

/**
 * The engine the app uses: the model when ONNX Runtime and the bundled model load on this
 * machine, otherwise the "Learn my room" clean plate. Decided once, on first need, so the
 * native library is never loaded by a camera that uses no background.
 */
class AutoSegmenter(
    private val model: () -> SegmentationEngine? = { if (OnnxSegmenter.bundledModel() != null) OnnxSegmenter(OnnxSegmenter::bundledModel) else null },
    private val fallback: SegmentationEngine = CleanPlateSegmenter(),
) : SegmentationEngine {
    @Volatile private var chosen: SegmentationEngine? = null

    @Synchronized private fun engine(): SegmentationEngine = chosen ?: run {
        val m = runCatching {
            model()?.also { probe ->
                // Prove the runtime loads (natives present for this OS/CPU) before relying on it.
                OrtEnvironment.getEnvironment()
                probe.segment(IntArray(64 * 36) { -0x7f7f80 }, 64, 36, 0)
                probe.reset()
            }
        }.getOrNull()
        (m ?: fallback).also { chosen = it }
    }

    /** True when the app is on the clean-plate fallback (the UI shows "Learn my room"). */
    override val needsRoom: Boolean get() = engine().needsRoom
    override val status: SegmentationEngine.Status get() = engine().status
    override fun learn(nowMs: Long) = engine().learn(nowMs)
    override fun segment(argb: IntArray, w: Int, h: Int, nowMs: Long): Mask? = engine().segment(argb, w, h, nowMs)
    override fun reset() = engine().reset()
    override fun release() { chosen?.release() }

    /** Which engine won, for logs and tests. */
    val usingModel: Boolean get() = engine() is OnnxSegmenter
}
