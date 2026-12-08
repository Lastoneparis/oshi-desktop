package com.oshi.desktop.ui.components

import com.oshi.desktop.i18n.t
import com.oshi.desktop.i18n.catalogKey
import java.text.Normalizer
import java.util.Locale

/**
 * __N2_SETTINGS_SEARCH_2026_12_02__ One search box over EVERY Settings page.
 *
 * Each [Entry] is a row or a card of a page, named by the SAME catalog key the page draws, so
 * the result reads exactly like the row it opens, in the user's language, and a click can
 * find and highlight that row by its title ([SettingsNavigation.highlight]). The pages
 * themselves are entries too (title + subtitle). [Entry.aliases] are English words people
 * type for a thing that is called something else ("dark" for Theme); they are matched in
 * addition to the localized text, never shown.
 *
 * Matching: case- and accent-insensitive; every word of the query must appear in the entry's
 * text (title, detail, section name, aliases). Ranked: title starts with the query, then a
 * title word starts with it, then title contains, then anything else. Pure: [search] takes the
 * resolver, so the test runs it on a fixed catalog.
 */
object SettingsSearch {
    data class Entry(
        val section: SettingsSection,
        /** Null = the page itself. */
        val titleKey: String? = null,
        val detailKey: String? = null,
        val aliases: List<String> = emptyList(),
    )

    data class Hit(val entry: Entry, val title: String, val detail: String?, val sectionTitle: String)

    private fun e(section: SettingsSection, title: String?, detail: String? = null, vararg aliases: String) =
        Entry(section, title, detail, aliases.toList())

    val entries: List<Entry> = SettingsSection.entries.map { Entry(it) } + listOf(
        // Profile
        e(SettingsSection.PROFILE, catalogKey("desktop.nickname.title"), null, "name", "nickname", "display name", "photo", "avatar"),
        // Appearance
        e(SettingsSection.APPEARANCE, catalogKey("settings.appearance.theme"), null, "dark", "light", "mode", "colour", "color"),
        e(SettingsSection.APPEARANCE, catalogKey("settings.appearance.oledBlack"), catalogKey("settings.appearance.oledBlack.description"), "black", "oled", "dark"),
        e(SettingsSection.APPEARANCE, catalogKey("appearance_glass_effect"), catalogKey("appearance_glass_effect_footer"), "glass", "blur", "transparency"),
        e(SettingsSection.APPEARANCE, catalogKey("settings.appearance.fontSize"), null, "text size", "font", "zoom", "bigger", "smaller"),
        e(SettingsSection.APPEARANCE, catalogKey("settings.appearance.wallpaper"), null, "background", "wallpaper"),
        e(SettingsSection.APPEARANCE, catalogKey("desktop.settings.appearance.chats"), null, "chat list"),
        e(SettingsSection.APPEARANCE, catalogKey("chats.merged.setting_title"), catalogKey("chats.merged.setting_desc"), "merge", "inbox"),
        e(SettingsSection.APPEARANCE, catalogKey("desktop.reactions.animated"), catalogKey("desktop.reactions.animated.body"), "emoji", "animation"),
        e(SettingsSection.APPEARANCE, catalogKey("desktop.settings.language.title"), null, "language", "translate", "locale"),
        // Notifications
        e(SettingsSection.NOTIFICATIONS, catalogKey("settings.notifications.enable"), null, "alerts", "notify"),
        e(SettingsSection.NOTIFICATIONS, catalogKey("settings.notifications.sound"), null, "sound", "mute", "silent"),
        e(SettingsSection.NOTIFICATIONS, catalogKey("desktop.notifications.preview"), null, "preview", "content"),
        e(SettingsSection.NOTIFICATIONS, catalogKey("desktop.background.title"), null, "tray", "background", "menu bar"),
        e(SettingsSection.NOTIFICATIONS, catalogKey("desktop.background.login"), null, "startup", "login", "launch", "boot"),
        // Privacy
        e(SettingsSection.PRIVACY, catalogKey("desktop.settings.privacy.delivery"), catalogKey("desktop.settings.privacy.delivery.detail"), "receipts", "delivered"),
        e(SettingsSection.PRIVACY, catalogKey("settings.privacy.readReceipts"), null, "receipts", "read", "seen", "blue ticks"),
        e(SettingsSection.PRIVACY, catalogKey("settings.privacy.typing"), null, "typing"),
        e(SettingsSection.PRIVACY, catalogKey("settings.privacy.blockForwardCopy"), null, "forward", "copy"),
        e(SettingsSection.PRIVACY, catalogKey("settings.privacy.lastSeen"), catalogKey("pc.privacy.last_seen.detail"), "online", "last seen"),
        e(SettingsSection.PRIVACY, catalogKey("settings.privacy.profilePhoto"), catalogKey("pc.privacy.photo.detail"), "photo", "avatar", "picture"),
        e(SettingsSection.PRIVACY, catalogKey("settings.privacy.callsFromContactsOnly"), catalogKey("settings.privacy.callsFromContactsOnly.description"), "calls", "strangers"),
        e(SettingsSection.PRIVACY, catalogKey("settings.privacy.ohttp.title"), null, "relay", "ohttp", "ip", "tor", "network"),
        // Security
        e(SettingsSection.SECURITY, catalogKey("settings.security.section.authentication"), null, "passcode", "password", "pin", "lock"),
        e(SettingsSection.SECURITY, catalogKey("pc.lock.auto.title"), null, "auto lock", "timeout", "lock"),
        e(SettingsSection.SECURITY, catalogKey("desktop.strict.title"), catalogKey("desktop.strict.toggle.detail"), "strict", "paranoid", "hardened"),
        e(SettingsSection.SECURITY, catalogKey("desktop.strict.paste"), catalogKey("desktop.strict.paste.detail"), "paste", "clipboard"),
        e(SettingsSection.SECURITY, catalogKey("onboarding_feature_screenshot_title"), null, "screenshot", "screen capture", "recording", "screen share"),
        // Devices
        e(SettingsSection.DEVICES, catalogKey("desktop.settings.devices.thisDevice"), null, "this computer"),
        e(SettingsSection.DEVICES, catalogKey("desktop.settings.devices.linked"), null, "linked", "phone", "pair", "sync"),
        e(SettingsSection.DEVICES, catalogKey("desktop.settings.devices.direct"), catalogKey("devsync.footer"), "lan", "direct", "sync"),
        e(SettingsSection.DEVICES, catalogKey("desktop.devices.mailbox.title"), null, "mailbox", "offline"),
        // Backup
        e(SettingsSection.BACKUP, catalogKey("settings.backup.title"), null, "backup", "recovery key", "restore"),
        e(SettingsSection.BACKUP, catalogKey("desktop.export.card.title"), null, "export", "import", "history"),
        e(SettingsSection.BACKUP, catalogKey("desktop.switch.title"), null, "phone account", "switch"),
        e(SettingsSection.BACKUP, catalogKey("settings.calls.diaglog.title"), catalogKey("settings.calls.diaglog.subtitle"), "diagnostics", "log", "calls"),
        // Account
        e(SettingsSection.ACCOUNT, catalogKey("desktop.settings.account.sync"), null, "sync", "nickname", "push", "pull"),
        // Tools
        e(SettingsSection.TOOLS, catalogKey("desktop.settings.tools.covert"), catalogKey("desktop.settings.tools.covert.detail"), "covert", "hidden", "stego"),
        e(SettingsSection.TOOLS, catalogKey("desktop.settings.tools.scheduled"), catalogKey("desktop.settings.tools.scheduled.detail"), "schedule", "later", "timer"),
        e(SettingsSection.TOOLS, catalogKey("settings.section.longRange"), catalogKey("pc.radio.tool.detail"), "lora", "radio", "mesh", "meshtastic", "meshcore"),
        e(SettingsSection.TOOLS, catalogKey("desktop.settings.tools.peers"), catalogKey("desktop.settings.tools.peers.detail"), "nearby", "peers", "mesh", "lan"),
        e(SettingsSection.TOOLS, catalogKey("pc.groups.discover.title"), null, "public groups", "discover", "channels"),
        e(SettingsSection.TOOLS, catalogKey("mail.title"), catalogKey("desktop.settings.tools.mail.detail"), "mail", "email"),
        // Bots
        e(SettingsSection.BOTS, catalogKey("pc.bot.my_bots"), null, "bot", "commands"),
        // Help
        e(SettingsSection.HELP, catalogKey("desktop.guide.title"), catalogKey("desktop.guide.settings_sub"), "guide", "tutorial", "how to"),
        e(SettingsSection.HELP, catalogKey("settings.help.faq"), null, "faq", "questions"),
        e(SettingsSection.HELP, catalogKey("settings.help.contact"), null, "support", "contact", "email"),
        // About
        e(SettingsSection.ABOUT, catalogKey("settings.about.website"), null, "website"),
        e(SettingsSection.ABOUT, catalogKey("settings.about.sourceCode"), null, "github", "source", "open source"),
        e(SettingsSection.ABOUT, catalogKey("desktop.settings.about.ledger"), catalogKey("desktop.settings.about.ledger.detail"), "ledger"),
        e(SettingsSection.ABOUT, catalogKey("desktop.update.settings.title"), null, "update", "version", "upgrade"),
        e(SettingsSection.ABOUT, catalogKey("settings.help.privacy"), null, "privacy policy"),
        e(SettingsSection.ABOUT, catalogKey("settings.help.terms"), null, "terms"),
        // Delete
        e(SettingsSection.DELETE, null, null, "delete", "remove account", "erase", "wipe"),
    )

    /** Case- and accent-folded, for matching only. */
    fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT).trim()

    /**
     * Results for [query] (blank = none), best first, at most [limit]. [resolve] turns a catalog
     * key into the user's text; [sectionTitle] names a page (both injectable for the test).
     */
    fun search(
        query: String,
        resolve: (String) -> String = { t(it) },
        sectionTitle: (SettingsSection) -> String = { it.title() },
        sectionSubtitle: (SettingsSection) -> String = { it.subtitle() },
        limit: Int = 30,
    ): List<Hit> {
        val words = fold(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val whole = words.joinToString(" ")
        val scored = ArrayList<Pair<Int, Hit>>()
        val seen = HashSet<Pair<SettingsSection, String>>()
        for ((index, entry) in entries.withIndex()) {
            val page = sectionTitle(entry.section)
            val title = entry.titleKey?.let(resolve) ?: page
            if (title.isBlank()) continue
            val detail = entry.detailKey?.let(resolve) ?: if (entry.titleKey == null) sectionSubtitle(entry.section) else null
            val ft = fold(title)
            val hay = listOfNotNull(ft, detail?.let(::fold), fold(page)) + entry.aliases.map(::fold)
            if (!words.all { w -> hay.any { it.contains(w) } }) continue
            if (!seen.add(entry.section to title)) continue
            val rank = when {
                ft.startsWith(whole) -> 0
                ft.split(Regex("[^\\p{L}\\p{N}]+")).any { it.startsWith(words.first()) } -> 1
                ft.contains(whole) -> 2
                entry.aliases.any { fold(it).startsWith(whole) } -> 3
                else -> 4
            }
            scored += (rank * 10_000 + index) to Hit(entry, title, detail?.takeIf { it.isNotBlank() }, page)
        }
        return scored.sortedBy { it.first }.take(limit).map { it.second }
    }
}
