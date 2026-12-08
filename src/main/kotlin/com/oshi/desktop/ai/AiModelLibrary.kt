package com.oshi.desktop.ai

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * __N8_AI_MODELS_2026_12_02__ The models OSHI knows on this computer — "a section to add or
 * remove a model". The desktop ships no weights and downloads none, so a model is ADDED from a
 * file the user already has:
 *
 *  - every `.gguf` inside OSHI's own models folder ([modelsDir]) is listed by itself;
 *  - a `.gguf` anywhere else is LINKED (its path remembered in `models.json`), never copied:
 *    duplicating a multi-gigabyte file to "own" it would double the disk it takes.
 *
 * Removing is therefore two different things, and the UI says which before it happens: a model
 * inside [modelsDir] is DELETED from disk; a linked one is only UNLINKED, the file stays where
 * the user put it. Paths are not secrets (a public download's location) and live beside
 * `model.path`, as [DesktopAi] describes.
 */
class AiModelLibrary(private val stateDir: File, val modelsDir: File = File(stateDir, "models")) {
    data class Model(val file: File, val bytes: Long, val inAppFolder: Boolean) {
        val name: String get() = file.name
        val path: String get() = file.absolutePath
    }

    sealed interface Removal {
        /** The file was in OSHI's folder and is gone from disk. */
        data class Deleted(val file: File) : Removal
        /** The file was elsewhere: OSHI forgot it, the file is untouched. */
        data class Unlinked(val file: File) : Removal
        data class Failed(val file: File, val why: String) : Removal
        data object NotListed : Removal
    }

    private val links = File(stateDir, "models.json")

    /** Folder models first, then links; a missing linked file is dropped from the list (not from disk). */
    @Synchronized
    fun all(): List<Model> {
        val own = modelsDir.listFiles { f -> f.isFile && f.name.endsWith(".gguf", ignoreCase = true) }
            .orEmpty().sortedBy { it.name.lowercase() }
            .map { Model(it.absoluteFile, it.length(), inAppFolder = true) }
        val linked = readLinks().map { File(it).absoluteFile }
            .filter { it.isFile && !isInside(it) }
            .map { Model(it, it.length(), inAppFolder = false) }
        return (own + linked).distinctBy { it.path }
    }

    /** Remember [file] (already validated as a GGUF by the caller). Idempotent. */
    @Synchronized
    fun add(file: File): Model {
        val f = file.absoluteFile
        if (!isInside(f)) {
            val list = readLinks()
            if (f.path !in list) writeLinks(list + f.path)
        }
        return Model(f, f.length(), isInside(f))
    }

    /** True when removing [file] would delete it from disk (it lives in OSHI's folder). */
    fun deletesFile(file: File): Boolean = isInside(file.absoluteFile)

    @Synchronized
    fun remove(file: File): Removal {
        val f = file.absoluteFile
        if (isInside(f)) {
            if (!f.isFile) return Removal.NotListed
            return if (f.delete()) Removal.Deleted(f) else Removal.Failed(f, "could not delete")
        }
        val list = readLinks()
        if (f.path !in list) return Removal.NotListed
        writeLinks(list - f.path)
        return Removal.Unlinked(f)
    }

    /** Inside [modelsDir] by canonical path (so `models/../x.gguf` is NOT inside). */
    fun isInside(file: File): Boolean = runCatching {
        val dir = modelsDir.canonicalFile.toPath()
        file.canonicalFile.toPath().startsWith(dir) && file.canonicalFile != modelsDir.canonicalFile
    }.getOrDefault(false)

    private fun readLinks(): List<String> = runCatching {
        if (!links.isFile) return emptyList()
        val arr = JSONObject(links.readText()).optJSONArray("linked") ?: return emptyList()
        (0 until arr.length()).map { arr.getString(it) }
    }.getOrDefault(emptyList())

    private fun writeLinks(list: List<String>) {
        stateDir.mkdirs()
        links.writeText(JSONObject().put("v", 1).put("linked", JSONArray(list)).toString())
        runCatching { com.oshi.desktop.store.DesktopPaths.makePrivate(links) }
    }
}
