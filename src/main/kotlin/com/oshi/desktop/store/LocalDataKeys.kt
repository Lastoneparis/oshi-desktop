package com.oshi.desktop.store

import com.oshi.messenger.network.v2.OSHICryptoV2
import java.security.SecureRandom

/**
 * __LOCAL_DATA_AT_REST_2026_09_22__ Keys for the local stores that are not message history.
 *
 * ONE new vault entry ([ACCOUNT], 32 random bytes) and one HKDF-SHA256 subkey per purpose
 * derived from it. The subkeys are never stored: they are recomputed from the vault entry on
 * every start, so there is exactly one secret to back up, restore or destroy, and it lives
 * where every other secret lives — in [KeyVault], under the OS-held master key.
 *
 * Why a NEW entry and not a subkey of [MessageStore.HISTORY_KEY_ACCOUNT]: that key is also
 * what an encrypted history export is keyed against (another agent's code), and tying the
 * contact list to it would make the two impossible to rotate separately.
 *
 * Distinct `info` per purpose means a sealed `groups.json` cannot be opened with the
 * contacts key even if the files are swapped on disk; each [SealedJsonFile] envelope also
 * binds its purpose in the AEAD's associated data, so the swap fails twice.
 */
object LocalDataKeys {
    const val ACCOUNT = "local-data-key-v1"

    const val CONTACTS = "contacts-v1"
    const val GROUPS = "groups-v1"
    const val SCHEDULED = "scheduled-messages-v1"
    const val MEDIA = "media-v1"
    /** __CALL_LOG_AT_REST_2026_09_23__ The sealed call diagnostics log ([com.oshi.desktop.diag.DesktopCallLog]). */
    const val CALL_LOG = "call-log-v1"
    /** __BLOCKED_NOTICE_SWITCH_2026_09_23__ [com.oshi.desktop.block.BlockedNoticeGate] stamps. */
    const val BLOCKED_NOTICE = "blocked-notice-v1"
    /** __BLOCKED_BY_PEER_2026_09_24__ [com.oshi.desktop.block.BlockedByPeerStore] records. */
    const val BLOCKED_BY_PEER = "blocked-by-peer-v1"
    /** __DESKTOP_REPORT_2026_09_23__ [com.oshi.desktop.net.V2ReportClient] local report log. */
    const val REPORTS = "reports-v1"

    /**
     * __DESKTOP_LORA_MANUAL_LINK_2026_10_28__ Radio node → contact identity.
     *
     * Sealed to the same standard as [CONTACTS] and for the same reason: the file says
     * which radio belongs to which person, which is the social graph the contact list
     * already holds. A separate purpose string so one file's key cannot open another's.
     */
    const val LORA_BINDINGS = "lora-node-bindings-v1"

    /**
     * __DESKTOP_BOT_COMMANDS_2026_11_24__ the bots this account owns ([com.oshi.desktop.bot.OwnedBotStore]):
     * each record holds the bot's TOKEN, its only server credential.
     */
    const val OWNED_BOTS = "owned-bots-v1"

    /** __BOTS_PHASE1_2026_11_24__ which bots serve which groups/channels ([com.oshi.desktop.bot.GroupBotRoster]). */
    const val GROUP_BOTS = "group-bots-v1"

    /** __BOTS_PHASE1_2026_11_24__ bot posts' sender + inline keyboard ([com.oshi.desktop.bot.BotPostStore]). */
    const val BOT_POSTS = "bot-posts-v1"

    /** __N8_AI_HISTORY_2026_12_02__ the local AI chats ([com.oshi.desktop.ai.AiHistoryStore]). */
    const val AI_HISTORY = "ai-history-v1"

    /**
     * __GROUP_RESEND_2026_11_25__ group messages some members have not received yet, with the
     * per-member plaintext to resend ([com.oshi.desktop.group.GroupPendingDeliveryStore]) — and
     * the media downloads waiting to resume ([com.oshi.desktop.net.PendingMediaDownloads]).
     */
    const val GROUP_PENDING_DELIVERY = "group-pending-delivery-v1"
    const val PENDING_MEDIA_DOWNLOADS = "pending-media-downloads-v1"
    /** __CHANNEL_WEB_2026_11_26__ the public-web outbox and postId → n map ([com.oshi.desktop.group.ChannelWebPublisher]). */
    const val CHANNEL_WEB = "channel-web-v1"
    /** __FEED_V2_2026_12_08__ the public Feed's local state: interests, location choice, hidden/blocked, comment outbox. */
    const val PUBLIC_FEED = "public-feed-v1"

    /**
     * __RATCHET_IS_SHARED_SOURCE_2026_10_28__ Legacy Double Ratchet session state.
     *
     * The most sensitive file this client writes: root keys, both chain keys, every
     * skipped message key and the ratchet private key. Android keeps the same blob in
     * EncryptedSharedPreferences and refuses to fall back to plaintext; the desktop seals
     * it under this purpose and [RatchetSessionStore] refuses the same degradation.
     */
    const val RATCHET_SESSIONS = "ratchet-sessions-v1"

    /** __PROFILE_PHOTOS_DESKTOP_2027__ contacts' and our own profile pictures ([ContactPhotoStore]). */
    const val CONTACT_PHOTOS = "contact-photos-v1"

    /**
     * __SOCIAL_GRAPH_LEAK_AT_REST_2026_11_20__ The five small maps keyed by contact / conversation
     * id that sat in plaintext beside the sealed contact list ([SealedSmallJson]).
     */
    const val CONVERSATION_PREFS = "conversation-preferences-v1"
    const val PINNED_MESSAGES = "pinned-messages-v1"
    const val POLL_BALLOTS = "poll-ballots-v1"
    const val OFFLINE_ONLY = "offline-only-v1"
    const val CONTACT_LINKS = "contact-links-v1"
    /** __ADV_CHAT_PRIVACY_2026_11_26__ protected conversations + peers that read the payload. */
    const val ADV_PRIVACY = "advanced-chat-privacy-v1"

    /**
     * __MAIL_OFFLINE_DESKTOP_2026_11_25__ the last mail account the server confirmed
     * ([com.oshi.desktop.mail.MailAccountCache]), so an offline launch still knows the
     * identity owns a mailbox instead of offering to claim one.
     */
    const val MAIL_ACCOUNT = "mail-account-v1"

    private val SALT = "oshi-desktop-local-data-at-rest-v1".toByteArray(Charsets.UTF_8)

    /** Read-or-create the root in one vault operation, so two callers cannot mint two roots. */
    fun root(vault: KeyVault): ByteArray =
        vault.getOrCreate(ACCOUNT) { ByteArray(32).also(SecureRandom()::nextBytes) }

    fun derive(root: ByteArray, purpose: String): ByteArray {
        require(root.size == 32) { "local data root key must be 32 bytes" }
        return OSHICryptoV2.hkdf(root, SALT, "oshi-desktop/$purpose".toByteArray(Charsets.UTF_8), 32)
    }
}
