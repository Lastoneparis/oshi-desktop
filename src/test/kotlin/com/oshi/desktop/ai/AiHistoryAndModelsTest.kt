package com.oshi.desktop.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** __N8_AI_HISTORY_2026_12_02__ / __N8_AI_MODELS_2026_12_02__ */
class AiHistoryAndModelsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val key = ByteArray(32) { it.toByte() }

    @Test
    fun chatsPersistSealedAndSurviveARestart() {
        val f = File(tmp.root, AiHistoryStore.FILE_NAME)
        val store = AiHistoryStore(f, key)
        val chat = store.newChat(nowMs = 1_000)
        assertTrue("an empty chat is not written", store.all().isEmpty())
        store.append(chat, AiHistoryStore.Turn("What is OSHI?\nmore", "A messenger.", true, null), nowMs = 2_000)
        store.append(chat, AiHistoryStore.Turn("And offline?", "Yes.", true, null), nowMs = 3_000)
        assertFalse("sealed at rest: the question is not on disk in clear", f.readText().contains("What is OSHI"))

        val again = AiHistoryStore(f, key).all().single()
        assertEquals("What is OSHI?", again.title)
        assertEquals(2, again.turns.size)
        assertEquals("A messenger.", again.turns[0].answer)
    }

    @Test
    fun renameStopsRetitlingAndDeleteRemoves() {
        val store = AiHistoryStore(File(tmp.root, "h.json"), key)
        val a = store.append(store.newChat(1), AiHistoryStore.Turn("first", "x", true, null), nowMs = 10)
        val b = store.append(store.newChat(2), AiHistoryStore.Turn("second", "y", true, null), nowMs = 20)
        assertEquals("newest first", listOf(b.id, a.id), store.all().map { it.id })
        assertTrue(store.rename(a.id, "  Mine  "))
        assertEquals("Mine", store.get(a.id)!!.title)
        assertFalse("blank names are refused", store.rename(a.id, "  "))
        assertTrue(store.delete(b.id))
        assertEquals(listOf(a.id), store.all().map { it.id })
    }

    @Test
    fun aLongQuestionIsTrimmedToATitle() {
        val t = AiHistoryStore.titleFrom("x".repeat(100))
        assertTrue(t.length <= 48 && t.endsWith("…"))
    }

    private fun gguf(f: File): File = f.also { it.parentFile.mkdirs(); it.writeBytes(byteArrayOf(0x47, 0x47, 0x55, 0x46, 1, 2, 3)) }

    @Test
    fun aModelInOshisFolderIsDeletedOnRemoval() {
        val lib = AiModelLibrary(File(tmp.root, "ai"))
        val own = gguf(File(lib.modelsDir, "small.gguf"))
        assertEquals(listOf("small.gguf"), lib.all().map { it.name })
        assertTrue(lib.all().single().inAppFolder)
        assertTrue(lib.deletesFile(own))
        assertTrue(lib.remove(own) is AiModelLibrary.Removal.Deleted)
        assertFalse(own.exists())
    }

    @Test
    fun aModelElsewhereIsOnlyUnlinked() {
        val lib = AiModelLibrary(File(tmp.root, "ai"))
        val elsewhere = gguf(File(tmp.root, "Downloads/big.gguf"))
        lib.add(elsewhere)
        lib.add(elsewhere)
        assertEquals("added once", 1, lib.all().size)
        assertFalse(lib.all().single().inAppFolder)
        assertFalse(lib.deletesFile(elsewhere))
        assertTrue(lib.remove(elsewhere) is AiModelLibrary.Removal.Unlinked)
        assertTrue("the user's file is untouched", elsewhere.exists())
        assertTrue(lib.all().isEmpty())
    }

    @Test
    fun aPathThatEscapesTheFolderIsNotInsideIt() {
        val lib = AiModelLibrary(File(tmp.root, "ai"))
        val outside = gguf(File(tmp.root, "victim.gguf"))
        assertFalse(lib.isInside(File(lib.modelsDir, "../../victim.gguf")))
        assertTrue(lib.remove(File(lib.modelsDir, "../../victim.gguf")) == AiModelLibrary.Removal.NotListed)
        assertTrue(outside.exists())
    }
}
