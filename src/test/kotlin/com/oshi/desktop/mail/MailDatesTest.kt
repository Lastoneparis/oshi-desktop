package com.oshi.desktop.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** __MAIL_SENT_TIME_2026_11_30__ the stamp of when a mail was sent, pinned without the clock. */
class MailDatesTest {
    private val paris = ZoneId.of("Europe/Paris")
    private val now = ZonedDateTime.of(2026, 11, 30, 18, 0, 0, 0, paris)
    private val en = Locale.forLanguageTag("en")
    private val fr = Locale.forLanguageTag("fr")
    private val yesterday: (String) -> String = { "Yesterday $it" }

    private fun list(header: String?, received: String? = null, locale: Locale = fr, twelve: Boolean = false, at: ZonedDateTime = now) =
        MailDates.listStamp(header, received, at, locale, twelve, yesterday).replace(' ', ' ').replace(' ', ' ')

    @Test fun `today shows the time only, in the computer zone`() {
        // 13:32 UTC = 14:32 in Paris.
        assertEquals("14:32", list("Mon, 30 Nov 2026 13:32:10 +0000"))
    }

    @Test fun `today on a 12-hour clock`() {
        assertEquals("2:32 PM", list("Mon, 30 Nov 2026 13:32:10 +0000", locale = en, twelve = true))
    }

    @Test fun `a 24-hour OS turns the English AM-PM pattern into HH mm`() {
        assertEquals("14:32", list("Mon, 30 Nov 2026 13:32:10 +0000", locale = en, twelve = false))
    }

    @Test fun `a 12-hour OS adds the day period to a 24-hour language`() {
        assertEquals("2:32 pm", list("Mon, 30 Nov 2026 13:32:10 +0000", locale = Locale.forLanguageTag("en-GB"), twelve = true)) // CLDR en-GB writes "pm"
    }

    @Test fun `yesterday is the localized word and the time`() {
        assertEquals("Yesterday 23:59", list("Sun, 29 Nov 2026 22:59:00 +0000"))
    }

    @Test fun `zone conversion moves a mail across midnight`() {
        // 23:30 UTC on the 29th is 00:30 on the 30th in Paris: today, not yesterday.
        assertEquals("00:30", list("Sun, 29 Nov 2026 23:30:00 GMT"))
        // And -0800 at 16:00 on the 29th is 01:00 on the 30th in Paris.
        assertEquals("01:00", list("Sun, 29 Nov 2026 16:00:00 -0800"))
    }

    @Test fun `earlier this year is day, month and time`() {
        assertEquals("28 nov. 14:32", list("Sat, 28 Nov 2026 13:32:00 +0000").replace("  ", " "))
        assertEquals("Mar 3, 2:05 PM", list("Tue, 3 Mar 2026 13:05:00 +0000", locale = en, twelve = true))
        assertEquals("3 Mar, 14:05", list("Tue, 3 Mar 2026 13:05:00 +0000", locale = Locale.forLanguageTag("en-GB")))
    }

    @Test fun `another year carries the year`() {
        assertEquals("28 nov. 2025 14:32", list("Fri, 28 Nov 2025 13:32:00 +0000"))
        assertEquals("Nov 28, 2025, 2:32 PM", list("Fri, 28 Nov 2025 13:32:00 +0000", locale = en, twelve = true))
    }

    @Test fun `a missing or unreadable Date header falls back to the received time`() {
        assertEquals("14:32", list(null, "2026-11-30T13:32:00Z"))
        assertEquals("14:32", list("", "2026-11-30T13:32:00Z"))
        assertEquals("14:32", list("not a date at all", "2026-11-30T13:32:00.123Z"))
        assertEquals("", list("garbage", "also garbage"))
    }

    @Test fun `the Date header wins over the received time`() {
        assertEquals("Yesterday 10:00", list("Sun, 29 Nov 2026 09:00:00 +0000", "2026-11-30T13:32:00Z"))
    }

    @Test fun `tolerant RFC 5322 parsing`() {
        val want = Instant.parse("2026-11-28T13:32:00Z")
        assertEquals(want, MailDates.parse("Sat, 28 Nov 2026 13:32:00 +0000"))
        assertEquals(want, MailDates.parse("28 Nov 2026 13:32:00 +0000"))
        assertEquals(want, MailDates.parse("Sat, 28 Nov 2026 13:32 +0000")) // no seconds
        assertEquals(want, MailDates.parse("Sat,  28  nov  2026 14:32:00 +0100 (CET)")) // spaces, case, comment
        assertEquals(want, MailDates.parse("Sat, 28 Nov 2026 05:32:00 PST"))
        assertEquals(want, MailDates.parse("Sat, 28 Nov 2026 13:32:00 UT"))
        assertEquals(want, MailDates.parse("Sat, 28 Nov 2026 13:32:00")) // no zone: -0000
        assertEquals(want, MailDates.parse("Sat, 28 Nov 26 13:32:00 GMT")) // 2-digit year
        assertEquals(want, MailDates.parse("Saturday, 28-Nov-2026 13:32:00 GMT"))
        assertEquals(want, MailDates.parse("2026-11-28T14:32:00+01:00"))
        assertEquals(want, MailDates.parse("2026-11-28T13:32:00Z"))
        assertEquals(want, MailDates.parse(want.toEpochMilli().toString()))
        assertNull(MailDates.parse("Sat, 31 Feb 2026 13:32:00 +0000"))
        assertNull(MailDates.parse("Sat, 28 Foo 2026 13:32:00 +0000"))
        assertNull(MailDates.parse("   "))
        assertNull(MailDates.parse(null))
    }

    @Test fun `reader shows the full date and time`() {
        val s = MailDates.readerStamp("Sat, 28 Nov 2026 13:32:00 +0000", null, paris, fr, twelveHour = false)
        assertEquals("samedi 28 novembre 2026 14:32", s.replace(' ', ' ').replace(' ', ' ').replace(" à ", " "))
        val e = MailDates.readerStamp("Sat, 28 Nov 2026 13:32:00 +0000", null, paris, en, twelveHour = true)
        assertEquals(true, e.startsWith("Saturday, November 28, 2026"))
        assertEquals(true, e.replace(' ', ' ').endsWith("2:32 PM"))
    }

    @Test fun `reader falls back to the received time, then to the raw header`() {
        val s = MailDates.readerStamp("???", "2026-11-28T13:32:00Z", paris, fr, twelveHour = false)
        assertEquals(true, s.contains("28 novembre 2026"))
        assertEquals("???", MailDates.readerStamp("???", "", paris, fr, twelveHour = false))
    }

    @Test fun `year removal keeps each language's separators`() {
        assertEquals("MMM d, h:mm a", MailDates.withoutYear("MMM d, y, h:mm a"))
        assertEquals("d MMM, HH:mm", MailDates.withoutYear("d MMM y 'г'., HH:mm"))
        assertEquals("M月d日 HH:mm", MailDates.withoutYear("y年M月d日 HH:mm"))
        assertEquals("d. M. H:mm", MailDates.withoutYear("d. M. y H:mm"))
        assertEquals("dd.MM., HH:mm", MailDates.withoutYear("dd.MM.y, HH:mm"))
        assertEquals("M. d. a h:mm", MailDates.withoutYear("y. M. d. a h:mm"))
        assertEquals("d 'de' MMM HH:mm", MailDates.withoutYear("d 'de' MMM 'de' y HH:mm"))
        assertEquals("HH:mm, d MMM", MailDates.withoutYear("HH:mm, d MMM, y"))
    }

    @Test fun `hour cycle rewrite`() {
        assertEquals("HH:mm", MailDates.withHourCycle("a h:mm", twelveHour = false))
        assertEquals("y年M月d日 HH:mm", MailDates.withHourCycle("y年M月d日 Bh:mm", twelveHour = false))
        assertEquals("h:mm a", MailDates.withHourCycle("HH:mm", twelveHour = true))
        assertEquals("h.mm a", MailDates.withHourCycle("H.mm", twelveHour = true))
        assertEquals("h:mm a", MailDates.withHourCycle("h:mm a", twelveHour = true))
    }

    @Test fun `every app language formats every bucket without throwing`() {
        val tags = "ar ca cs da de el en es fa fi fr he hi hu id it ja ko ms nb nl pl pt-BR pt-PT ro ru sk sv th tr uk vi zh-Hans zh-Hant".split(' ')
        val headers = listOf("Mon, 30 Nov 2026 13:32:00 +0000", "Sun, 29 Nov 2026 13:32:00 +0000", "Tue, 3 Mar 2026 13:32:00 +0000", "Fri, 28 Nov 2025 13:32:00 +0000")
        for (tag in tags) for (twelve in listOf(true, false)) for (h in headers) {
            val l = Locale.forLanguageTag(tag)
            val s = list(h, locale = l, twelve = twelve)
            assertEquals("$tag/$twelve/$h → '$s'", true, s.isNotBlank() && !s.contains("2026"))
            MailDates.readerStamp(h, null, paris, l, twelve)
        }
    }
}
