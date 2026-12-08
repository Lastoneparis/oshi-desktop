package com.oshi.desktop.ai

import com.oshi.desktop.store.SealedJsonFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * __N8_AI_HISTORY_2026_12_02__ The local AI chats, kept on this computer only.
 *
 * Tester: "have a local history of AI conversations". Each chat has an id, a title (the first
 * question, until the user renames it), timestamps and its turns. The file is sealed with the
 * account's at-rest key ([SealedJsonFile], purpose [com.oshi.desktop.store.LocalDataKeys.AI_HISTORY])
 * like contacts and groups: what someone asked a local model is as private as a message.
 * Nothing here is sent anywhere. A null [key] (tests) writes plaintext.
 */
class AiHistoryStore(private val file: File, private val key: ByteArray?) {
    data class Turn(val question: String, val answer: String, val ok: Boolean, val detail: String?)

    data class Chat(
        val id: String,
        val title: String,
        /** True once the user named it: the first question no longer retitles it. */
        val renamed: Boolean,
        val createdAtMs: Long,
        val updatedAtMs: Long,
        val turns: List<Turn>,
    )

    private var cache: List<Chat>? = null

    /** Newest first. An unreadable file reads as an error, never as "no chats" ([SealedJsonFile]). */
    @Synchronized
    fun all(): List<Chat> = cache ?: load().also { cache = it }

    @Synchronized
    fun get(id: String): Chat? = all().firstOrNull { it.id == id }

    /** A new, empty chat (not written until it has a turn: an empty chat is not history). */
    fun newChat(nowMs: Long = System.currentTimeMillis()): Chat =
        Chat(UUID.randomUUID().toString(), "", renamed = false, createdAtMs = nowMs, updatedAtMs = nowMs, turns = emptyList())

    /** Append [turn] to [chat] (creating it on its first turn) and persist. Returns the chat as stored. */
    @Synchronized
    fun append(chat: Chat, turn: Turn, nowMs: Long = System.currentTimeMillis()): Chat {
        val current = get(chat.id) ?: chat
        val title = if (current.renamed || current.title.isNotBlank()) current.title else titleFrom(turn.question)
        val next = current.copy(title = title, updatedAtMs = nowMs, turns = current.turns + turn)
        write(listOf(next) + all().filterNot { it.id == chat.id })
        return next
    }

    @Synchronized
    fun rename(id: String, title: String): Boolean {
        val t = title.trim().take(MAX_TITLE)
        if (t.isEmpty()) return false
        val list = all()
        if (list.none { it.id == id }) return false
        write(list.map { if (it.id == id) it.copy(title = t, renamed = true) else it })
        return true
    }

    @Synchronized
    fun delete(id: String): Boolean {
        val list = all()
        if (list.none { it.id == id }) return false
        write(list.filterNot { it.id == id })
        return true
    }

    private fun load(): List<Chat> {
        val read = SealedJsonFile.read(file, key, PURPOSE) ?: return emptyList()
        val arr = JSONObject(read.json).optJSONArray("chats") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::decode) }
            .sortedByDescending { it.updatedAtMs }
    }

    private fun write(list: List<Chat>) {
        val sorted = list.sortedByDescending { it.updatedAtMs }.take(MAX_CHATS)
        val json = JSONObject().put("v", 1).put("chats", JSONArray().apply { sorted.forEach { put(encode(it)) } }).toString()
        SealedJsonFile.write(file, key, PURPOSE, json)
        cache = sorted
    }

    companion object {
        const val FILE_NAME = "ai-history.json"
        val PURPOSE: String = com.oshi.desktop.store.LocalDataKeys.AI_HISTORY
        const val MAX_TITLE = 80
        const val MAX_CHATS = 500

        /** The first line of the first question, trimmed to a title. */
        fun titleFrom(question: String): String {
            val line = question.trim().lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            return if (line.length <= 48) line else line.take(47).trimEnd() + "…"
        }

        internal fun encode(c: Chat): JSONObject = JSONObject()
            .put("id", c.id).put("title", c.title).put("renamed", c.renamed)
            .put("created", c.createdAtMs).put("updated", c.updatedAtMs)
            .put("turns", JSONArray().apply {
                c.turns.forEach { t ->
                    put(JSONObject().put("q", t.question).put("a", t.answer).put("ok", t.ok).apply { t.detail?.let { put("d", it) } })
                }
            })

        internal fun decode(o: JSONObject): Chat? {
            val id = o.optString("id", "").ifEmpty { return null }
            val arr = o.optJSONArray("turns") ?: JSONArray()
            val turns = (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { t ->
                    Turn(t.optString("q"), t.optString("a"), t.optBoolean("ok", true), if (t.has("d")) t.optString("d") else null)
                }
            }
            return Chat(id, o.optString("title"), o.optBoolean("renamed"), o.optLong("created"), o.optLong("updated"), turns)
        }
    }
}
