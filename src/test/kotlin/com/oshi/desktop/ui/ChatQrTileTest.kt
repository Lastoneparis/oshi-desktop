package com.oshi.desktop.ui

import com.oshi.desktop.ui.components.AttachmentPanelSpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

/** __CHAT_QR_SCAN_2026_11_30__ (Lastoneparis/OSHI#7) where the scanner sits, and its remembered switch. */
class ChatQrTileTest {

    @Test
    fun `the scan tile sits right after the photo and camera tiles`() {
        assertEquals(
            listOf("GALLERY", "CAMERA", "SCAN_QR", "FILE", "GIF", "CONTACT", "POLL", "VIDEO_NOTE", "DISGUISE"),
            AttachmentPanelSpec.tiles(true, gif = true, contact = true, poll = true, videoNote = true, disguise = true, camera = true, scanQr = true).map { it.name },
        )
        // A group (no contact card, poll or disguise): still offered.
        assertEquals(
            listOf("GALLERY", "SCAN_QR", "FILE", "GIF", "VIDEO_NOTE"),
            AttachmentPanelSpec.tiles(true, gif = true, contact = false, poll = false, videoNote = true, disguise = false, scanQr = true).map { it.name },
        )
    }

    @Test
    fun `a QR read is text, so it is offered even where attachments are refused`() {
        assertEquals(
            listOf("SCAN_QR", "DISGUISE"),
            AttachmentPanelSpec.tiles(false, true, true, true, true, disguise = true, scanQr = true).map { it.name },
        )
        // And absent unless asked for: every existing caller is unchanged.
        assertFalse(AttachmentPanelSpec.Tile.SCAN_QR in AttachmentPanelSpec.tiles(true, true, true, true, true, true, camera = true, location = true))
    }

    @Test
    fun `the auto-send switch is remembered on this computer`() {
        val home = createTempDirectory("oshi-qr-settings").toFile()
        val savedTag = com.oshi.desktop.i18n.Strings.activeTag
        try {
            DisplaySettings.attach(home)
            assertFalse("off by default", DisplaySettings.qrAutoSend)
            DisplaySettings.changeQrAutoSend(true)
            val json = JSONObject(File(home, DisplaySettings.FILE_NAME).readText())
            assertTrue(json.getBoolean("chatQrAutoSend"))
            DisplaySettings.changeQrAutoSend(false)
            DisplaySettings.attach(home)
            assertFalse(DisplaySettings.qrAutoSend)
            DisplaySettings.changeQrAutoSend(true)
            DisplaySettings.attach(home)
            assertTrue("read back at the next launch", DisplaySettings.qrAutoSend)
        } finally {
            DisplaySettings.changeQrAutoSend(false)
            home.deleteRecursively()
            com.oshi.desktop.i18n.Strings.activeTag = savedTag
        }
    }
}
