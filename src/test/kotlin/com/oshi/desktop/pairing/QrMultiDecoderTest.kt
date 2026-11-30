package com.oshi.desktop.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory

/**
 * __CHAT_QR_SCAN_2026_11_30__ (Lastoneparis/OSHI#7) The in-chat scanner's decoder, on REAL QR
 * images: [QrMatrix] (the encoder this client paints its own code with) draws them, ZXing
 * reads them back.
 */
class QrMultiDecoderTest {

    @Test
    fun `every code in one screenshot is read, in reading order`() {
        val page = BufferedImage(900, 700, BufferedImage.TYPE_INT_RGB)
        val g = page.createGraphics()
        g.color = Color.WHITE
        g.fillRect(0, 0, page.width, page.height)
        g.dispose()
        // Drawn out of order on purpose: bottom-left first, then top-right, then top-left.
        draw(page, "third: bottom", 40, 420)
        draw(page, "second: top right", 520, 30)
        draw(page, "first: top left", 40, 30)

        val outcome = QrMultiDecoder.decode(page)
        assertTrue("expected codes, got $outcome", outcome is QrMultiDecoder.Outcome.Found)
        assertEquals(
            listOf("first: top left", "second: top right", "third: bottom"),
            (outcome as QrMultiDecoder.Outcome.Found).payloads,
        )
    }

    @Test
    fun `a single code from a file comes back byte for byte`() {
        val payload = "oshi://add?key=AbCdEfGhIjKlMnOpQrStUvWxYz0123456789+/=&n=Café"
        val img = BufferedImage(400, 400, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics(); g.color = Color.WHITE; g.fillRect(0, 0, 400, 400); g.dispose()
        draw(img, payload, 20, 20)
        val file = png(img)
        try {
            assertEquals(QrMultiDecoder.Outcome.Found(listOf(payload)), QrMultiDecoder.decode(file))
        } finally { file.delete() }
    }

    @Test
    fun `a picture with no code, a file that is no picture, and a huge picture each say so`() {
        val blank = BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB)
        assertEquals(QrMultiDecoder.Outcome.NoneFound, QrMultiDecoder.decode(blank))

        val text = File.createTempFile("not-an-image", ".png").apply { writeText("hello") }
        try {
            assertEquals(QrMultiDecoder.Outcome.Unreadable, QrMultiDecoder.decode(text))
        } finally { text.delete() }
        assertEquals(QrMultiDecoder.Outcome.Unreadable, QrMultiDecoder.decode(File("/definitely/not/here.png")))

        // 6000 x 6000 = 36 M pixels, over the 32 M bound; one bit per pixel keeps the test small.
        val huge = BufferedImage(6000, 6000, BufferedImage.TYPE_BYTE_BINARY)
        assertEquals(QrMultiDecoder.Outcome.TooLarge, QrMultiDecoder.decode(huge))
    }

    @Test
    fun `the clipboard gives a screenshot bitmap or a copied image file, and nothing else`() {
        val img = BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB)
        assertEquals(img, QrMultiDecoder.imageFrom(FakeClip(DataFlavor.imageFlavor to img)))

        val file = png(img)
        try {
            val fromFile = QrMultiDecoder.imageFrom(FakeClip(DataFlavor.javaFileListFlavor to listOf(file)))
            assertNotNull(fromFile)
            assertEquals(10, fromFile!!.width)
        } finally { file.delete() }

        assertNull(QrMultiDecoder.imageFrom(FakeClip(DataFlavor.stringFlavor to "just text")))
        assertNull(QrMultiDecoder.imageFrom(null))
    }

    // ---------------------------------------------------------------- fixtures

    private fun draw(target: BufferedImage, payload: String, x: Int, y: Int, module: Int = 6) {
        val matrix = QrMatrix.encode(payload)
        val quiet = 4
        val g = target.createGraphics()
        g.color = Color.WHITE
        g.fillRect(x, y, (matrix.size + quiet * 2) * module, (matrix.size + quiet * 2) * module)
        g.color = Color.BLACK
        for (row in 0 until matrix.size) for (col in 0 until matrix.size) if (matrix.dark(row, col)) {
            g.fillRect(x + (col + quiet) * module, y + (row + quiet) * module, module, module)
        }
        g.dispose()
    }

    private fun png(image: BufferedImage): File {
        val file = createTempDirectory("oshi-chat-qr").resolve("code.png").toFile()
        ImageIO.write(image, "png", file)
        return file
    }

    private class FakeClip(private val entry: Pair<DataFlavor, Any>) : Transferable {
        override fun getTransferDataFlavors() = arrayOf(entry.first)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == entry.first
        override fun getTransferData(flavor: DataFlavor): Any =
            if (flavor == entry.first) entry.second else throw UnsupportedFlavorException(flavor)
    }
}
