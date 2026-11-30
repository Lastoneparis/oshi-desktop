package com.oshi.desktop.mail

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

/**
 * __MAIL_SENT_TIME_2026_11_30__ When a mail was SENT, on every mail screen (owner request:
 * "inscrire pour toutes les plateformes à quelle heure le mail a été envoyé"; same rules as
 * Android and iOS).
 *
 * The time is the RFC 5322 `Date:` header (the sealed envelope's `date`, or the opened
 * message's header), shown in the computer's zone. When that is missing or unparseable,
 * the server's receive time stands in — never the raw header string.
 *
 * Everything here is pure: `now`, `zone`, `locale`, the hour cycle and the "Yesterday" word
 * are parameters, so the tests pin today / yesterday / this year / another year, zone
 * conversion and the fallback without touching the clock. Java 11 API only (jvmTarget 11):
 * no `ofLocalizedPattern`, so the localized patterns are derived from the CLDR
 * MEDIUM/FULL patterns of the app's language, then the hour cycle is set from the OS locale.
 */
object MailDates {

    /** The instant to show for a mail: its `Date:` header, else when the server received it. */
    fun sentInstant(dateHeader: String?, receivedAt: String?): Instant? =
        parse(dateHeader) ?: parse(receivedAt)

    /**
     * The list row stamp. Today → the time; yesterday → "Yesterday 14:32" ([yesterdayAt]
     * wraps the time in the localized phrase); earlier this year → "28 Nov 14:32"; another
     * year → "28 Nov 2025 14:32". Empty when neither time can be read.
     */
    fun listStamp(
        dateHeader: String?,
        receivedAt: String?,
        now: ZonedDateTime,
        locale: Locale,
        twelveHour: Boolean,
        yesterdayAt: (String) -> String,
    ): String {
        val instant = sentInstant(dateHeader, receivedAt) ?: return ""
        val z = instant.atZone(now.zone)
        val day = z.toLocalDate()
        val today = now.toLocalDate()
        val time = DateTimeFormatter.ofPattern(timePattern(locale, twelveHour), locale).format(z)
        return when {
            day == today -> time
            day == today.minusDays(1) -> yesterdayAt(time)
            day.year == today.year -> DateTimeFormatter.ofPattern(withHourCycle(withoutYear(dateTimePattern(FormatStyle.MEDIUM, locale)), twelveHour), locale).format(z)
            else -> DateTimeFormatter.ofPattern(withHourCycle(dateTimePattern(FormatStyle.MEDIUM, locale), twelveHour), locale).format(z)
        }
    }

    /** The opened mail's header: full localized date and time ("Saturday 28 November 2026 at 14:32"). */
    fun readerStamp(dateHeader: String?, receivedAt: String?, zone: ZoneId, locale: Locale, twelveHour: Boolean): String {
        val instant = sentInstant(dateHeader, receivedAt) ?: return dateHeader.orEmpty()
        val pattern = withHourCycle(dateTimePattern(FormatStyle.FULL, locale), twelveHour)
        return DateTimeFormatter.ofPattern(pattern, locale).format(instant.atZone(zone))
    }

    /** Whether the OS locale writes the time on a 12-hour clock (en-US "2:32 PM") or 24 hours. */
    fun osUsesTwelveHour(os: Locale = Locale.getDefault(Locale.Category.FORMAT)): Boolean =
        runCatching {
            val p = DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, FormatStyle.SHORT, IsoChronology.INSTANCE, os)
            tokens(p).any { !it.literal && (it.text[0] == 'h' || it.text[0] == 'K') }
        }.getOrDefault(false)

    // ------------------------------------------------------------------ parsing

    private val DOW = Regex("""^[A-Za-z]{2,9}\.?,?\s*""")
    private val RFC = Regex(
        """^(\d{1,2})[\s-]+([A-Za-z]{3,9})\.?[\s-]+(\d{2,4})\s+(\d{1,2}):(\d{1,2})(?::(\d{1,2}))?(?:\.\d+)?\s*([+-]\d{4}|[+-]\d{2}:\d{2}|[A-Za-z]{1,5})?$""",
    )
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val ZONES = mapOf(
        "UT" to 0, "UTC" to 0, "GMT" to 0, "Z" to 0,
        "EST" to -5, "EDT" to -4, "CST" to -6, "CDT" to -5, "MST" to -7, "MDT" to -6, "PST" to -8, "PDT" to -7,
        "CET" to 1, "CEST" to 2, "BST" to 1,
    )

    /**
     * Tolerant: RFC 5322 (optional weekday, comments, obsolete zone names, 2-digit years,
     * optional seconds, any case), ISO-8601 with or without offset, and epoch seconds/millis.
     * A header without a zone is read as UTC (RFC 5322 §3.3 "-0000"). Null when unreadable.
     */
    fun parse(raw: String?): Instant? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        runCatching { return OffsetDateTime.parse(s).toInstant() }
        runCatching { return Instant.parse(s) }
        runCatching { return ZonedDateTime.parse(s).toInstant() }
        runCatching { return LocalDateTime.parse(s.replace(' ', 'T')).toInstant(ZoneOffset.UTC) }
        if (s.all { it.isDigit() } && s.length in 9..13) {
            val n = s.toLong()
            return if (s.length >= 12) Instant.ofEpochMilli(n) else Instant.ofEpochSecond(n)
        }
        return parseRfc5322(s)
    }

    private fun parseRfc5322(raw: String): Instant? {
        // Comments: "(UTC)", "(Pacific Standard Time)". Not nested in practice.
        val s = raw.replace(Regex("""\([^)]*\)"""), " ").replace(Regex("""\s+"""), " ").trim().replace(DOW, "")
        val m = RFC.matchEntire(s) ?: return null
        val (d, mon, y, hh, mm) = m.destructured
        val ss = m.groupValues[6]
        val zone = m.groupValues[7]
        val month = MONTHS.indexOf(mon.take(3).lowercase()).takeIf { it >= 0 }?.plus(1) ?: return null
        var year = y.toInt()
        if (y.length == 2) year += if (year < 50) 2000 else 1900 else if (y.length == 3) year += 1900
        val offset = when {
            zone.isEmpty() -> ZoneOffset.UTC
            zone[0] == '+' || zone[0] == '-' -> runCatching { ZoneOffset.of(if (':' in zone) zone else zone.substring(0, 3) + ":" + zone.substring(3)) }.getOrNull() ?: return null
            else -> ZoneOffset.ofHours(ZONES[zone.uppercase()] ?: 0) // unknown military/legacy names: -0000
        }
        return runCatching {
            LocalDateTime.of(year, month, d.toInt(), hh.toInt(), mm.toInt(), if (ss.isEmpty()) 0 else ss.toInt()).toInstant(offset)
        }.getOrNull()
    }

    // ------------------------------------------------------------------ patterns

    private fun dateTimePattern(date: FormatStyle, locale: Locale): String =
        DateTimeFormatterBuilder.getLocalizedDateTimePattern(date, FormatStyle.SHORT, IsoChronology.INSTANCE, locale)

    private fun timePattern(locale: Locale, twelveHour: Boolean): String =
        withHourCycle(DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, FormatStyle.SHORT, IsoChronology.INSTANCE, locale), twelveHour)

    internal data class Token(val text: String, val literal: Boolean)

    /** Splits a pattern into letter runs (fields) and everything else (literals, quotes kept). */
    internal fun tokens(p: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        while (i < p.length) {
            val c = p[i]
            when {
                c == '\'' -> {
                    var j = i + 1
                    while (j < p.length) {
                        if (p[j] == '\'') { if (j + 1 < p.length && p[j + 1] == '\'') j += 2 else break } else j++
                    }
                    out += Token(p.substring(i, minOf(j + 1, p.length)), true); i = j + 1
                }
                c in 'a'..'z' || c in 'A'..'Z' -> {
                    var j = i; while (j < p.length && p[j] == c) j++
                    out += Token(p.substring(i, j), false); i = j
                }
                else -> {
                    var j = i; while (j < p.length && p[j] != '\'' && !p[j].isLetter()) j++
                    if (j == i) j++
                    out += Token(p.substring(i, j), true); i = j
                }
            }
        }
        // Merge adjacent literals so "a separator" is one token.
        val merged = ArrayList<Token>()
        for (t in out) if (t.literal && merged.lastOrNull()?.literal == true) merged[merged.size - 1] = Token(merged.last().text + t.text, true) else merged += t
        return merged
    }

    /**
     * Drops the year from a localized date-time pattern, with the separator it owned:
     * "MMM d, y, h:mm a" → "MMM d, h:mm a"; "d MMM y 'г'., HH:mm" → "d MMM, HH:mm";
     * "y年M月d日 H:mm" → "M月d日 H:mm"; "d. M. y H:mm" → "d. M. H:mm" (an ordinal dot stays).
     */
    internal fun withoutYear(p: String): String {
        val t = tokens(p).toMutableList()
        val i = t.indexOfFirst { !it.literal && (it.text[0] == 'y' || it.text[0] == 'u') }
        if (i < 0) return p
        val prev = t.getOrNull(i - 1)
        if (i >= 2 && prev != null && prev.literal && !t[i - 2].literal && t[i - 2].text[0] in "dMLE") {
            // Year after the day/month: drop the separator before it (keeping an ordinal
            // dot), and a word glued after it ("'г'." in Russian, "'р'." in Ukrainian).
            val next = t.getOrNull(i + 1)
            if (next != null && next.literal) {
                val m = Regex("""^\s*'[^']*'\.?""").find(next.text)
                if (m != null) t[i + 1] = Token(next.text.substring(m.value.length), true)
            }
            t.removeAt(i)
            t[i - 1] = Token(if (prev.text.startsWith(".")) "." else "", true)
        } else {
            // Year first ("y年M月d日", "y/MM/dd", "y. M. d."): drop it and the separator after.
            t.removeAt(i)
            if (t.getOrNull(i)?.literal == true) t.removeAt(i)
        }
        return t.joinToString("") { it.text }
    }

    /**
     * Sets a pattern's hour to the OS clock. 24h: h/K → HH and the AM/PM (a, b, B) field
     * goes with one adjacent space ("a h:mm" → "HH:mm"). 12h: H/k → h and " a" after the minutes.
     */
    internal fun withHourCycle(p: String, twelveHour: Boolean): String {
        val t = tokens(p).toMutableList()
        val hourIdx = t.indexOfFirst { !it.literal && it.text[0] in "hHkK" }
        if (hourIdx < 0) return p
        val is12 = t[hourIdx].text[0] in "hK"
        if (is12 == twelveHour) return p
        if (!twelveHour) {
            t[hourIdx] = Token("HH", false)
            while (true) {
                val a = t.indexOfFirst { !it.literal && it.text[0] in "abB" }
                if (a < 0) break
                t.removeAt(a)
                when {
                    a > 0 && t[a - 1].literal && t[a - 1].text.isBlank() -> t.removeAt(a - 1)
                    t.getOrNull(a)?.let { it.literal && it.text.isBlank() } == true -> t.removeAt(a)
                }
            }
            return t.joinToString("") { it.text }.trim()
        }
        t[hourIdx] = Token("h", false)
        val minute = t.indexOfFirst { !it.literal && it.text[0] == 'm' }
        var at = if (minute > hourIdx) minute + 1 else hourIdx + 1
        if (t.getOrNull(at)?.literal == true && t.getOrNull(at + 1)?.let { !it.literal && it.text[0] == 's' } == true) at += 2
        t.add(at, Token(" ", true))
        t.add(at + 1, Token("a", false))
        return t.joinToString("") { it.text }
    }
}
