package com.oshi.desktop.pairing

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.Result
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import java.awt.Image
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * __CHAT_QR_SCAN_2026_11_30__ (Lastoneparis/OSHI#7) Read EVERY QR code in one picture —
 * the in-chat scanner's decoder.
 *
 * A desktop rarely has a camera pointed at a code, so the chat's main path is a picture:
 * a file the user picks, or a screenshot already on the clipboard. A screenshot is also the
 * case where several codes sit in one image (a page of tickets, a slide with two links), so
 * this returns all of them, in reading order (top to bottom, then left to right), with exact
 * repeats folded — not just the first one ZXing happens to find.
 *
 * Same bounds as [QrImageDecoder] (the contact screen's single-code reader): an image larger
 * than [MAX_PIXELS] is refused before ZXing touches it. Everything runs locally; nothing in
 * here does I/O beyond reading the one file it is handed.
 */
object QrMultiDecoder {

    const val MAX_PIXELS = 32_000_000L

    sealed interface Outcome {
        data class Found(val payloads: List<String>) : Outcome
        /** The image was read and holds no code ZXing can decode. */
        data object NoneFound : Outcome
        /** Not an image this JVM can read (or not a file at all). */
        data object Unreadable : Outcome
        /** Over [MAX_PIXELS]: refused rather than decoded. */
        data object TooLarge : Outcome
    }

    fun decode(file: File): Outcome {
        val image = runCatching { if (file.isFile) ImageIO.read(file) else null }.getOrNull() ?: return Outcome.Unreadable
        return decode(image)
    }

    fun decode(image: BufferedImage): Outcome {
        if (image.width <= 0 || image.height <= 0) return Outcome.Unreadable
        if (image.width.toLong() * image.height > MAX_PIXELS) return Outcome.TooLarge
        val found = decodeAll(image)
        return if (found.isEmpty()) Outcome.NoneFound else Outcome.Found(found)
    }

    /** Every QR payload in [image], in reading order, exact duplicates removed. */
    fun decodeAll(image: BufferedImage): List<String> {
        val bitmap = BinaryBitmap(HybridBinarizer(BufferedImageLuminanceSource(image)))
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        )
        // QRCodeMultiReader finds several finder-pattern triples in one pass; the generic
        // reader (which splits the image into quadrants and retries) catches codes the first
        // one misses when they are of very different sizes. The single reader is the last
        // resort and is what QrImageDecoder has always used.
        val results = ArrayList<Result>()
        runCatching { results += QRCodeMultiReader().decodeMultiple(bitmap, hints) }
        if (results.isEmpty()) {
            runCatching { results += GenericMultipleBarcodeReader(MultiFormatReader()).decodeMultiple(bitmap, hints) }
        }
        if (results.isEmpty()) {
            try {
                results += MultiFormatReader().decode(bitmap, hints)
            } catch (_: NotFoundException) {
            } catch (_: Exception) {
            }
        }
        return results
            .filter { !it.text.isNullOrEmpty() }
            .sortedWith(compareBy<Result>({ rowOf(it, image.height) }, { centre(it).first }))
            .map { it.text }
            .distinct()
    }

    /**
     * The image on the clipboard, if there is one: a bitmap (a screenshot copied with the
     * OS's shortcut) or a copied image FILE (from Finder / Explorer / a file manager).
     */
    fun imageFrom(contents: Transferable?): BufferedImage? {
        if (contents == null) return null
        if (contents.isDataFlavorSupported(DataFlavor.imageFlavor)) {
            val img = runCatching { contents.getTransferData(DataFlavor.imageFlavor) as? Image }.getOrNull()
            if (img != null) return toBuffered(img)
        }
        if (contents.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            val files = runCatching { contents.getTransferData(DataFlavor.javaFileListFlavor) as? List<*> }.getOrNull().orEmpty()
            for (f in files) {
                val file = f as? File ?: continue
                val img = runCatching { if (file.isFile) ImageIO.read(file) else null }.getOrNull()
                if (img != null) return img
            }
        }
        return null
    }

    private fun toBuffered(img: Image): BufferedImage? {
        if (img is BufferedImage) return img
        val w = img.getWidth(null)
        val h = img.getHeight(null)
        if (w <= 0 || h <= 0 || w.toLong() * h > MAX_PIXELS) return null
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        try { g.drawImage(img, 0, 0, null) } finally { g.dispose() }
        return out
    }

    private fun centre(r: Result): Pair<Float, Float> {
        val pts = r.resultPoints?.filterNotNull().orEmpty()
        if (pts.isEmpty()) return 0f to 0f
        return pts.map { it.x }.average().toFloat() to pts.map { it.y }.average().toFloat()
    }

    /** Codes whose centres are within a tenth of the image height share a row. */
    private fun rowOf(r: Result, height: Int): Int = (centre(r).second / maxOf(1f, height / 10f)).toInt()
}
