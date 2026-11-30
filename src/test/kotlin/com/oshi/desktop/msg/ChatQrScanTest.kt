package com.oshi.desktop.msg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** __CHAT_QR_SCAN_2026_11_30__ (Lastoneparis/OSHI#7) the scanner's decision, with no window. */
class ChatQrScanTest {

    @Test
    fun `by default every code goes to the message box and nothing is sent`() {
        val p = ChatQrScan.plan(listOf("https://example.org/a", "WIFI:S:home;;"), autoSend = false, lastSent = "x")
        assertEquals(emptyList<String>(), p.send)
        assertEquals(listOf("https://example.org/a", "WIFI:S:home;;"), p.toBox)
        assertEquals("the remembered last send is untouched", "x", p.lastSent)
    }

    @Test
    fun `auto-send sends each code of one image, in order, as separate messages`() {
        val p = ChatQrScan.plan(listOf("one", "two", "three"), autoSend = true, lastSent = null)
        assertEquals(listOf("one", "two", "three"), p.send)
        assertEquals(emptyList<String>(), p.toBox)
        assertEquals("three", p.lastSent)
    }

    @Test
    fun `the same payload is never sent twice in a row, across scans`() {
        val first = ChatQrScan.plan(listOf("ticket-42"), autoSend = true, lastSent = null)
        assertEquals(listOf("ticket-42"), first.send)
        val again = ChatQrScan.plan(listOf("ticket-42"), autoSend = true, lastSent = first.lastSent)
        assertEquals(emptyList<String>(), again.send)
        assertEquals(1, again.repeats)
        assertEquals("ticket-42", again.lastSent)
        // A different code in between: A, B, A is three messages.
        val b = ChatQrScan.plan(listOf("other"), autoSend = true, lastSent = again.lastSent)
        val a = ChatQrScan.plan(listOf("ticket-42"), autoSend = true, lastSent = b.lastSent)
        assertEquals(listOf("other"), b.send)
        assertEquals(listOf("ticket-42"), a.send)
    }

    @Test
    fun `the same code twice in one image is one message`() {
        val p = ChatQrScan.plan(listOf("dup", "dup", "x", "dup"), autoSend = true, lastSent = null)
        assertEquals(listOf("dup", "x"), p.send)
    }

    @Test
    fun `too long and control payloads go to the box, empty ones nowhere`() {
        val long = "a".repeat(ChatQrScan.MAX_AUTO_SEND_CHARS + 1)
        val atCap = "b".repeat(ChatQrScan.MAX_AUTO_SEND_CHARS)
        val control = ControlPrefix.ACTION + """{"action":"delete"}"""
        val p = ChatQrScan.plan(listOf("", "   ", long, atCap, control, "ok"), autoSend = true, lastSent = null)
        assertEquals(listOf(atCap, "ok"), p.send)
        assertEquals(listOf(long, control), p.toBox)
        assertEquals("ok", p.lastSent)
    }

    @Test
    fun `payloads are trimmed and line endings made plain, the inside untouched`() {
        assertEquals("line1\nline2", ChatQrScan.normalize("  line1\r\nline2\r\n"))
        assertEquals("a  b", ChatQrScan.normalize("a  b"))
        val p = ChatQrScan.plan(listOf(" x "), autoSend = true, lastSent = "x")
        assertEquals("trimmed before the repeat check", 1, p.repeats)
    }

    @Test
    fun `nothing read leaves everything as it was`() {
        val p = ChatQrScan.plan(emptyList(), autoSend = true, lastSent = null)
        assertTrue(p.send.isEmpty() && p.toBox.isEmpty())
        assertNull(p.lastSent)
    }

    @Test
    fun `appending to the box keeps what was typed and puts each code on its own line`() {
        assertEquals("code", ChatQrScan.appendToDraft("", listOf("code")))
        assertEquals("a\nb", ChatQrScan.appendToDraft("  ", listOf("a", "b")))
        assertEquals("hello\ncode", ChatQrScan.appendToDraft("hello", listOf("code")))
        assertEquals("hello\ncode", ChatQrScan.appendToDraft("hello\n", listOf("code")))
        assertEquals("hello", ChatQrScan.appendToDraft("hello", emptyList()))
        assertEquals("hello", ChatQrScan.appendToDraft("hello", listOf("")))
    }
}
