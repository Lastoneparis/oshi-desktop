package com.oshi.desktop.ui.components

import com.oshi.desktop.i18n.Strings
import com.oshi.desktop.store.GuidePreferences
import com.oshi.desktop.ui.state.Lesson as L
import com.oshi.desktop.ui.state.GuideText
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * __FIRST_RUN_GUIDE_2026_12_02__ The "How to use OSHI" guide: who sees it, and what it says —
 * since __INTERACTIVE_TOUR_DESKTOP_2026_12_04__ the "Show me" lessons and their ticks.
 */
class FirstRunGuideTest {

    // ------------------------------------------------------------------ who sees it, once

    @Test fun `a new profile has not seen the guide, an existing one has`() {
        assertFalse(GuidePreferences.decide(stored = null, profileIsFresh = true))
        assertTrue(GuidePreferences.decide(stored = null, profileIsFresh = false))
        // Once decided, the stored answer wins whatever the vault says.
        assertFalse(GuidePreferences.decide(stored = false, profileIsFresh = false))
        assertTrue(GuidePreferences.decide(stored = true, profileIsFresh = true))
    }

    @Test fun `the preference round-trips and a corrupt file reads as undecided`() {
        val f = Files.createTempDirectory("oshi-guide").toFile().resolve(GuidePreferences.FILE_NAME)
        assertNull(GuidePreferences(f).load())
        GuidePreferences(f).save(false)
        assertEquals(false, GuidePreferences(f).load())
        GuidePreferences(f).save(true)
        assertEquals(true, GuidePreferences(f).load())
        f.writeText("{not json")
        assertNull(GuidePreferences(f).load())
    }

    @Test fun `new profile - shown once, then never by itself again`() {
        val home = Files.createTempDirectory("oshi-guide-new").toFile()
        FirstRunGuide.attach(home)
        assertTrue(FirstRunGuide.pendingFirstRun)
        // Closed before the window ever showed it: still pending on the next launch.
        FirstRunGuide.attach(home)
        assertTrue(FirstRunGuide.pendingFirstRun)
        FirstRunGuide.showIfFirstRun()
        assertTrue(FirstRunGuide.open.value)
        FirstRunGuide.dismiss()
        assertFalse(FirstRunGuide.open.value)
        FirstRunGuide.attach(home)
        assertFalse(FirstRunGuide.pendingFirstRun)
        FirstRunGuide.showIfFirstRun()
        assertFalse(FirstRunGuide.open.value)
    }

    @Test fun `an existing profile that updates is not sent through it, but can open it`() {
        val home = Files.createTempDirectory("oshi-guide-old").toFile()
        home.resolve(com.oshi.desktop.store.KeyVault.FILE_NAME).writeText("{}")
        FirstRunGuide.attach(home)
        assertFalse(FirstRunGuide.pendingFirstRun)
        FirstRunGuide.showIfFirstRun()
        assertFalse(FirstRunGuide.open.value)
        FirstRunGuide.show()
        assertTrue(FirstRunGuide.open.value)
        FirstRunGuide.dismiss()
        assertFalse(FirstRunGuide.open.value)
    }

    // ------------------------------------------------------------------ bold button names

    @Test fun `bold markers split into spans and vanish from the plain text`() {
        val s = "Click " + GuideText.bold("New") + " at the top."
        assertEquals(
            listOf(GuideText.Span("Click ", false), GuideText.Span("New", true), GuideText.Span(" at the top.", false)),
            GuideText.spans(s),
        )
        assertEquals("Click New at the top.", GuideText.plain(s))
        assertEquals(listOf(GuideText.Span("x", false)), GuideText.spans("x${GuideText.CLOSE}"))
        assertTrue(GuideText.spans("").isEmpty())
    }

    // ------------------------------------------------------------------ the lesson ticks

    @Test fun `learned lessons persist, and saving 'seen' keeps them`() {
        val f = Files.createTempDirectory("oshi-tour").toFile().resolve(GuidePreferences.FILE_NAME)
        val p = GuidePreferences(f)
        assertTrue(p.completedLessons().isEmpty())
        p.markLessonCompleted("USE_AI")
        p.markLessonCompleted("ADD_SOMEONE")
        p.markLessonCompleted("USE_AI")
        p.save(true)
        assertEquals(setOf("USE_AI", "ADD_SOMEONE"), GuidePreferences(f).completedLessons())
        assertEquals(true, GuidePreferences(f).load())
        f.writeText("{not json")
        assertTrue(GuidePreferences(f).completedLessons().isEmpty())
    }

    @Test fun `attach reads the ticks back, and a finished lesson gets one`() {
        val home = Files.createTempDirectory("oshi-tour-home").toFile()
        FirstRunGuide.attach(home)
        assertTrue(FirstRunGuide.completedLessons.value.isEmpty())
        FirstRunGuide.markLessonCompleted(com.oshi.desktop.ui.state.Lesson.SEND_PRICE)
        FirstRunGuide.attach(home)
        assertEquals(setOf(com.oshi.desktop.ui.state.Lesson.SEND_PRICE), FirstRunGuide.completedLessons.value)
    }

    // ------------------------------------------------------------------ what it says

    /** Keys whose step names a real control, and how many. */
    private val labelled = mapOf(
        "desktop.guide.add.s1" to 1, "desktop.guide.add.s2" to 2, "desktop.guide.add.s3" to 1, "desktop.guide.add.s4" to 2,
        "desktop.guide.share.s2" to 1, "desktop.guide.group.s1_merged" to 2, "desktop.guide.group.s1_split" to 2,
        "desktop.guide.group.s4" to 1, "desktop.guide.ai.s1" to 1, "desktop.guide.ai.s2" to 1,
        "desktop.tour.click" to 1, "desktop.tour.insert" to 1,
    )

    @Test fun `every step of every lesson renders in every shipped language, with each control name in bold`() {
        val saved = Strings.activeTag
        val misses = ArrayList<String>()
        val savedHook = Strings.onMissingKey
        Strings.onMissingKey = { key, tag -> misses += "$tag:$key" }
        try {
            for (tag in Strings.availableTags.sorted()) {
                Strings.activeTag = tag
                for (merged in listOf(true, false)) for (lesson in com.oshi.desktop.ui.state.TourLessons.order) {
                    val texts = listOf(
                        com.oshi.desktop.i18n.t(com.oshi.desktop.ui.state.TourLessons.titleKey(lesson)),
                        com.oshi.desktop.i18n.t(com.oshi.desktop.ui.state.TourLessons.lineKey(lesson)),
                    )
                    for (text in texts) assertFalse("$tag: missing key in \"$text\"", text.contains("⟦"))
                    for (step in com.oshi.desktop.ui.state.TourLessons.steps(lesson, merged)) {
                        val text = stepString(step)
                        assertFalse("$tag: missing key in \"$text\"", text.contains("⟦"))
                        assertFalse("$tag: unformatted placeholder in \"$text\"", Regex("%(\\d+\\$)?[@d]").containsMatchIn(text))
                        val opens = text.count { it == GuideText.OPEN }
                        assertEquals("$tag: unbalanced bold in \"$text\"", opens, text.count { it == GuideText.CLOSE })
                        assertEquals("$tag: one bold run per named control in \"$text\"", step.argKeys.size, GuideText.spans(text).count { it.bold })
                    }
                }
                // The arity of each labelled step in THIS catalog is the English one: a dropped
                // placeholder would otherwise fall back to English silently.
                val cat = Strings.catalog(tag)!!
                for ((key, n) in labelled) {
                    val raw = cat[key] ?: error("$tag lacks $key")
                    assertEquals("$tag $key arity", n, com.oshi.desktop.i18n.IosFormat.arity(raw))
                }
                for (key in listOf("desktop.next_chat.label", "desktop.next_chat.keep", "desktop.next_chat.opening", "desktop.next_chat.open")) {
                    assertEquals("$tag $key arity", 1, com.oshi.desktop.i18n.IosFormat.arity(cat[key] ?: error("$tag lacks $key")))
                }
                assertEquals("$tag page_of arity", 2, com.oshi.desktop.i18n.IosFormat.arity(cat["desktop.guide.page_of"] ?: error("$tag lacks page_of")))
            }
        } finally {
            Strings.activeTag = saved
            Strings.onMissingKey = savedHook
        }
        assertTrue("missing keys: $misses", misses.isEmpty())
    }

    @Test fun `the English steps name the controls the window really draws`() {
        val saved = Strings.activeTag
        try {
            Strings.activeTag = "en"
            fun bold(l: com.oshi.desktop.ui.state.Lesson, merged: Boolean, i: Int) =
                GuideText.spans(stepString(com.oshi.desktop.ui.state.TourLessons.steps(l, merged)[i])).filter { it.bold }.map { it.text }
            assertEquals("Click New at the top of the window.", GuideText.plain(stepString(com.oshi.desktop.ui.state.TourLessons.steps(L.ADD_SOMEONE, true)[0])))
            assertEquals(listOf("New"), bold(L.ADD_SOMEONE, true, 0))
            assertEquals(listOf("Add Contact", "Start Conversation"), bold(L.ADD_SOMEONE, true, 1))
            assertEquals(listOf("Contact"), bold(L.SHARE_CONTACT, true, 1))
            assertEquals(listOf("Contact"), bold(L.SHARE_CONTACT, true, 2))
            assertEquals(listOf("Messages", "New group"), bold(L.CREATE_GROUP, true, 0))
            assertEquals(listOf("New group"), bold(L.CREATE_GROUP, true, 1))
            assertEquals(listOf("Messages", "Groups"), bold(L.CREATE_GROUP, false, 0))
            assertEquals(listOf("AI"), bold(L.USE_AI, true, 0))
            // The AI setup card's real button (the old guide named a label the window no longer draws).
            assertEquals(listOf(com.oshi.desktop.i18n.t("desktop.ai.models.add")), bold(L.USE_AI, true, 1))
            // The price step's example is a ticker the parser really turns into a chip.
            val price = stepString(com.oshi.desktop.ui.state.TourLessons.steps(L.SEND_PRICE, true)[1])
            val tickers = com.oshi.desktop.ticker.TickerLinks.matches(price).map { it.symbol }
            assertTrue("tickers in \"$price\": $tickers", tickers.containsAll(listOf("AAPL", "BTC")))
            assertTrue(com.oshi.desktop.ticker.TickerLinks.matches(com.oshi.desktop.ui.state.TourLessons.SAMPLE_TICKER).isNotEmpty())
        } finally {
            Strings.activeTag = saved
        }
    }
}
