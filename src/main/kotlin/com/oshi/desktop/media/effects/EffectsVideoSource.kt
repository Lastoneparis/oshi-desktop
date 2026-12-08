package com.oshi.desktop.media.effects

import com.oshi.desktop.call.video.CameraCapture
import com.oshi.desktop.call.video.Scaler
import com.oshi.desktop.call.video.VideoImage
import com.oshi.desktop.call.video.VideoSource
import org.bytedeco.ffmpeg.avutil.AVFrame
import org.bytedeco.ffmpeg.global.avutil
import java.nio.ByteOrder

/**
 * __LIVE_CAMERA_EFFECTS_2026_12_02__ A camera with the effects baked in. It wraps any
 * [VideoSource], so the composer's camera (photo AND video) and a call's outgoing picture get
 * exactly what the preview shows: what you see is what is sent.
 *
 * When [effects] returns null or an identity look, frames pass through untouched (zero cost).
 * Otherwise per frame: YUV420P → BGRA (swscale) → [EffectsProcessor] on the ARGB ints →
 * BGRA → YUV420P (swscale) for the encoder / the still, plus a preview scaled from the
 * PROCESSED frame.
 */
class EffectsVideoSource(
    private val inner: VideoSource,
    private val segmenter: SegmentationEngine,
    private val effects: () -> CameraEffects?,
    private val clock: () -> Long = System::currentTimeMillis,
) : VideoSource {
    override val outW: Int get() = inner.outW
    override val outH: Int get() = inner.outH
    override val deviceName: String get() = inner.deviceName

    private val processor = EffectsProcessor(segmenter)
    private var toBgra: Scaler? = null
    private var toYuv: Scaler? = null
    private var toPreview: Scaler? = null
    private var bgraIn: AVFrame? = null

    override fun next(wantPreview: Boolean): CameraCapture.Captured? {
        val fx = effects()?.takeUnless { it.isIdentity } ?: run {
            segmenter.release()    // no model session held while nothing needs it
            return inner.next(wantPreview)
        }
        val shot = inner.next(wantPreview = false) ?: return null
        val w = outW; val h = outH
        val a = toBgra ?: Scaler(w, h, avutil.AV_PIX_FMT_YUV420P, w, h, avutil.AV_PIX_FMT_BGRA).also { toBgra = it }
        a.scale(shot.yuv)
        val argb = a.toImage().argb
        processor.process(argb, w, h, fx, clock())

        val src = bgraIn ?: avutil.av_frame_alloc().apply {
            format(avutil.AV_PIX_FMT_BGRA); width(w); height(h)
            check(avutil.av_frame_get_buffer(this, 32) >= 0) { "av_frame_get_buffer failed" }
        }.also { bgraIn = it }
        avutil.av_frame_make_writable(src)
        val stride = src.linesize(0)
        val buf = src.data(0).capacity(stride.toLong() * h).asByteBuffer().order(ByteOrder.LITTLE_ENDIAN)
        for (y in 0 until h) {
            buf.position(y * stride)
            buf.asIntBuffer().put(argb, y * w, w)
        }
        val b = toYuv ?: Scaler(w, h, avutil.AV_PIX_FMT_BGRA, w, h, avutil.AV_PIX_FMT_YUV420P).also { toYuv = it }
        val yuv = b.scale(src)
        val preview: VideoImage? = if (wantPreview) {
            // Larger than the plain camera's 320: the panel is where the look is judged.
            val pw = minOf(w, PREVIEW_WIDTH)
            val p = toPreview ?: Scaler(w, h, avutil.AV_PIX_FMT_BGRA, pw, pw * h / w / 2 * 2, avutil.AV_PIX_FMT_BGRA).also { toPreview = it }
            p.scale(src); p.toImage()
        } else null
        return CameraCapture.Captured(yuv, preview)
    }

    companion object { const val PREVIEW_WIDTH = 640 }

    /** The user's picture could not be opened (the UI shows a notice). */
    val customFailed: Boolean get() = processor.customFailed

    override fun close() {
        runCatching { inner.close() }
        runCatching { segmenter.release() }
        runCatching { toBgra?.close() }
        runCatching { toYuv?.close() }
        runCatching { toPreview?.close() }
        bgraIn?.let { runCatching { avutil.av_frame_free(it) } }
        bgraIn = null
    }
}
