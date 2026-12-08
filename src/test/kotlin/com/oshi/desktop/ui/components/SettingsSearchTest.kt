package com.oshi.desktop.ui.components

import com.oshi.desktop.i18n.Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** __N2_SETTINGS_SEARCH_2026_12_02__ the index behind the Settings search box. */
class SettingsSearchTest {
    private fun en(key: String) = Strings.get(key, tag = "en")
    private fun fr(key: String) = Strings.get(key, tag = "fr")
    private fun search(q: String, resolve: (String) -> String = ::en) = SettingsSearch.search(
        q, resolve = resolve, sectionTitle = { it.name.lowercase() }, sectionSubtitle = { "" },
    )

    @Test
    fun everyKeyOfTheIndexIsInTheCatalog() {
        for (e in SettingsSearch.entries) {
            for (k in listOfNotNull(e.titleKey, e.detailKey)) {
                assertTrue("missing key $k", Strings.lookup(k, tag = "en") != null)
            }
        }
    }

    @Test
    fun aRowIsFoundByItsTitleAndOpensItsPage() {
        val hit = search("typing").first()
        assertEquals(SettingsSection.PRIVACY, hit.entry.section)
        assertEquals(en("settings.privacy.typing"), hit.title)
    }

    @Test
    fun aliasesFindThingsCalledSomethingElse() {
        assertTrue(search("dark").any { it.entry.titleKey == "settings.appearance.theme" })
        assertTrue(search("passcode").any { it.entry.section == SettingsSection.SECURITY })
        assertTrue(search("lora").any { it.entry.section == SettingsSection.TOOLS })
    }

    @Test
    fun localizedAndAccentInsensitive() {
        val title = fr("settings.privacy.readReceipts")
        val word = title.split(" ").maxBy { it.length }
        val folded = SettingsSearch.fold(word).uppercase()
        val hits = search(folded, ::fr)
        assertTrue("'$folded' finds '$title'", hits.any { it.entry.titleKey == "settings.privacy.readReceipts" })
        assertEquals("accents fold", "ecran", SettingsSearch.fold("Écran"))
    }

    @Test
    fun everyWordMustMatchAndBlankFindsNothing() {
        assertTrue(search("   ").isEmpty())
        assertTrue(search("typing zzzqqq").isEmpty())
    }

    @Test
    fun titleMatchesRankFirst() {
        val hits = search("wallpaper")
        assertEquals("settings.appearance.wallpaper", hits.first().entry.titleKey)
    }

    @Test
    fun pagesAreEntriesToo() {
        assertTrue(search("delete").any { it.entry.section == SettingsSection.DELETE && it.entry.titleKey == null })
    }
}
