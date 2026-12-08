package com.oshi.desktop.ui.state

import com.oshi.desktop.i18n.t
import com.oshi.desktop.ai.DesktopLlmManager
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * The AI destination's state — PARITY.md row 2.5.
 *
 * This line used to end "and the row says 'no inference has ever run'". The row says the
 * opposite now: the native was built on 2026-10-28 and three answers were generated on
 * 2026-10-29 (1431/1194/1444 ms). The paragraph below said "**Neither is shipped**, and on
 * this machine neither has ever been present at the same time" — also no longer true here,
 * though still true of what ships.
 *
 * ============================================================ WHAT THIS SCREEN IS FOR
 *
 * The shipped app's AI tab runs a local model on the phone. The same is possible here and
 * the plumbing is shared source — `service/LlamaCpp.kt` is compiled straight out of the
 * Android tree so the desktop and the handset load a JNI shim built from one header — but
 * two things have to be true before a single token is generated: a `llama_jni` native has to
 * be on `java.library.path`, and a GGUF file has to be pointed at. **Neither is SHIPPED** —
 * that part stands — but both have been present together on a development machine since
 * 2026-10-28, which is what closed row 2.5.
 *
 * So the honest screen is not a chat box that silently does nothing. It is a screen that
 * reports, in order: whether the native loaded, whether a model is configured, and only then
 * a composer. Every refusal `DesktopLlmManager` can return has its own sentence here, because
 * "no native library" and "the model file moved" send a user to two different places and a
 * shared "AI unavailable" would send them to neither.
 *
 * ============================================================ NOTHING LEAVES THE MACHINE
 *
 * This is stated on screen and it is a property of the code rather than a promise: the only
 * call this model makes is [DesktopLlmManager.generate], which is `System.loadLibrary` and a
 * JNI call into llama.cpp. There is no HTTP client anywhere in this path — no relay, no
 * vendor, no telemetry. A local model is the only kind OSHI has ever had.
 *
 * ============================================================ NO COMPOSE IMPORTS
 *
 * Same rule as [ChatShellModel] and for the same reason: everything that could be WRONG here
 * — which answer maps to which explanation, whether a second question can be asked while one
 * is running — is decided in plain Kotlin where a headless runner can hold it to account.
 */
class AiConsoleModel(
    private val manager: DesktopLlmManager,
    private val worker: Executor = defaultWorker(),
    /** __N8_AI_HISTORY_2026_12_02__ where chats are kept; null = in memory only (as before). */
    private val history: com.oshi.desktop.ai.AiHistoryStore? = null,
    /** __N8_AI_MODELS_2026_12_02__ the models section. */
    private val library: com.oshi.desktop.ai.AiModelLibrary = com.oshi.desktop.ai.AiModelLibrary(manager.stateDirectory, manager.modelsDir),
) {

    data class Turn(val question: String, val answer: String, val ok: Boolean, val detail: String?)

    /** __N8_AI_HISTORY_2026_12_02__ one saved chat in the list. */
    data class ChatSummary(val id: String, val title: String, val updatedAtMs: Long, val turns: Int)

    /** __N8_AI_MODELS_2026_12_02__ one installed model. */
    data class ModelRow(val path: String, val name: String, val bytes: Long, val inAppFolder: Boolean, val inUse: Boolean)

    data class AiState(
        val modelPath: String?,
        val nativeProblem: String?,
        val turns: List<Turn>,
        val busy: Boolean,
        val notice: Notice?,
        val chats: List<ChatSummary> = emptyList(),
        /** The open chat's id (null = a new chat nothing has been asked in yet). */
        val currentChatId: String? = null,
        val models: List<ModelRow> = emptyList(),
        val modelsDir: String = "",
    ) {
        /** A composer is only offered when a question could actually be answered. */
        val canAsk: Boolean get() = modelPath != null && nativeProblem == null && !busy
    }

    private val lock = Any()
    private val turns = ArrayList<Turn>()
    /** The open chat (not stored until its first turn). */
    private var chat: com.oshi.desktop.ai.AiHistoryStore.Chat? = history?.newChat()
    private var chatStored = false
    private var busy = false
    private var notice: Notice? = null

    var onChange: (AiState) -> Unit = {}

    @Volatile
    var state: AiState = snapshot()
        private set

    /** Point the manager at a GGUF file. Validation is the manager's, verbatim. */
    fun useModel(path: String) {
        val outcome = manager.configureModel(path.trim())
        // __N8_AI_MODELS_2026_12_02__ a model chosen once is in the Models list from then on.
        if (outcome is DesktopLlmManager.ModelOutcome.Accepted) runCatching { library.add(outcome.file) }
        synchronized(lock) {
            notice = when (outcome) {
                is DesktopLlmManager.ModelOutcome.Accepted -> Notice(
                    t("pc.ai.modelAccepted", outcome.file.name, com.oshi.desktop.ui.components.humanBytes(outcome.bytes)),
                    Severity.OK,
                )
                else -> Notice(modelProblem(outcome), Severity.ERROR)
            }
        }
        publish()
    }

    fun ask(question: String) {
        val q = question.trim()
        val go = synchronized(lock) {
            when {
                q.isEmpty() -> { notice = Notice(t("pc.ai.nothingToAsk"), Severity.INFO); false }
                busy -> false
                else -> { busy = true; notice = null; true }
            }
        }
        if (!go) { publish(); return }

        worker.execute {
            val answer = try {
                manager.generate(q)
            } catch (e: Exception) {
                DesktopLlmManager.Answer.NativeCallFailed("${e.javaClass.simpleName}: ${e.message}")
            }
            val turn = turnFor(q, answer)
            val current = synchronized(lock) {
                busy = false
                turns += turn
                chat
            }
            // __N8_AI_HISTORY_2026_12_02__ every answered question is kept in this chat.
            val h = history
            if (h != null && current != null) {
                runCatching { h.append(current, com.oshi.desktop.ai.AiHistoryStore.Turn(turn.question, turn.answer, turn.ok, turn.detail)) }
                    .onSuccess { stored -> synchronized(lock) { if (chat?.id == stored.id) { chat = stored; chatStored = true } } }
                    .onFailure { e -> synchronized(lock) { notice = Notice(e.message ?: e.javaClass.simpleName, Severity.ERROR) } }
            }
            publish()
        }
    }

    /**
     * Drop the conversation the manager is keeping, and this screen's copy of it.
     * __N8_AI_HISTORY_2026_12_02__ = "New chat": the previous chat stays in the history.
     */
    fun forget() {
        manager.forget()
        synchronized(lock) {
            turns.clear()
            chat = history?.newChat()
            chatStored = false
            notice = if (history == null) Notice(t("pc.ai.cleared"), Severity.OK) else null
        }
        publish()
    }

    /** __N8_AI_HISTORY_2026_12_02__ Reopen a saved chat; the model continues it. */
    fun openChat(id: String) {
        val h = history ?: return
        val c = runCatching { h.get(id) }.getOrNull() ?: return
        synchronized(lock) {
            if (busy) return
            chat = c; chatStored = true
            turns.clear()
            turns += c.turns.map { Turn(it.question, it.answer, it.ok, it.detail) }
            notice = null
        }
        manager.restoreHistory(c.turns.filter { it.ok }.map { it.question to it.answer })
        publish()
    }

    fun renameChat(id: String, title: String) {
        val h = history ?: return
        runCatching { h.rename(id, title) }
        synchronized(lock) { if (chat?.id == id) chat = h.get(id) ?: chat }
        publish()
    }

    fun deleteChat(id: String) {
        val h = history ?: return
        runCatching { h.delete(id) }
        val wasOpen = synchronized(lock) { chat?.id == id }
        if (wasOpen) forget() else publish()
    }

    // ---------------------------------------------------------------- models (N8)

    /** Add a .gguf (validated, linked or already in OSHI's folder) and use it. */
    fun addModel(path: String) = useModel(path)

    /** Whether removing [path] deletes the file (OSHI's folder) or only unlinks it. */
    fun removalDeletesFile(path: String): Boolean = library.deletesFile(java.io.File(path))

    fun removeModel(path: String) {
        val f = java.io.File(path).absoluteFile
        val inUse = manager.modelPath()?.let { java.io.File(it).absoluteFile == f } == true
        val result = library.remove(f).let {
            // A model in use from before the Models list existed was never linked: unlinking is forgetting it.
            if (it == com.oshi.desktop.ai.AiModelLibrary.Removal.NotListed && inUse && !library.isInside(f)) com.oshi.desktop.ai.AiModelLibrary.Removal.Unlinked(f) else it
        }
        if (manager.modelPath()?.let { java.io.File(it).absoluteFile == f } == true &&
            (result is com.oshi.desktop.ai.AiModelLibrary.Removal.Deleted || result is com.oshi.desktop.ai.AiModelLibrary.Removal.Unlinked)
        ) {
            manager.clearModel()
            // Another installed model takes over, so the AI tab does not fall back to setup for nothing.
            library.all().firstOrNull()?.let { manager.configureModel(it.path) }
        }
        synchronized(lock) {
            notice = when (result) {
                is com.oshi.desktop.ai.AiModelLibrary.Removal.Deleted -> Notice(t("desktop.ai.models.deleted", f.name), Severity.OK)
                is com.oshi.desktop.ai.AiModelLibrary.Removal.Unlinked -> Notice(t("desktop.ai.models.unlinked", f.name), Severity.OK)
                is com.oshi.desktop.ai.AiModelLibrary.Removal.Failed -> Notice(t("pc.ai.model.unreadable", f.path), Severity.ERROR)
                com.oshi.desktop.ai.AiModelLibrary.Removal.NotListed -> null
            }
        }
        publish()
    }

    // ---------------------------------------------------------------- rendering the answer

    /**
     * Every `Answer` the manager can return, each with its own sentence.
     *
     * This `when` is deliberately EXHAUSTIVE over a sealed hierarchy rather than falling
     * back on an `else`. When somebody adds a new failure mode to `DesktopLlmManager`, this
     * file must stop compiling — an unhandled refusal quietly rendered as "AI unavailable"
     * is precisely the outcome the row's honesty is meant to prevent.
     */
    private fun turnFor(q: String, a: DesktopLlmManager.Answer): Turn = when (a) {
        is DesktopLlmManager.Answer.Generated ->
            Turn(q, a.text, true, t("pc.ai.generatedIn", "%.1f".format(java.util.Locale.ROOT, a.elapsedMs / 1000.0)))
        is DesktopLlmManager.Answer.NoNativeLibrary ->
            Turn(q, "", false, t("pc.ai.noNative") + " " + a.explain)
        DesktopLlmManager.Answer.NoModel ->
            Turn(q, "", false, t("pc.ai.noModel"))
        is DesktopLlmManager.Answer.ModelGone ->
            Turn(q, "", false, t("pc.ai.modelGone", modelProblem(a.outcome)))
        is DesktopLlmManager.Answer.ModelLoadFailed ->
            Turn(q, "", false, t("pc.ai.loadFailed", a.path))
        is DesktopLlmManager.Answer.NativeCallFailed ->
            Turn(q, "", false, t("pc.ai.nativeFailed", a.detail))
        is DesktopLlmManager.Answer.TimedOut ->
            Turn(q, "", false, t("pc.ai.timedOut", (a.afterMs / 1000).toInt()))
        DesktopLlmManager.Answer.Busy ->
            Turn(q, "", false, t("pc.ai.busy"))
        is DesktopLlmManager.Answer.EmptyOutput ->
            Turn(q, "", false, t("pc.ai.emptyOutput"))
    }

    private fun modelProblem(o: DesktopLlmManager.ModelOutcome): String = when (o) {
        is DesktopLlmManager.ModelOutcome.Accepted -> "accepted"
        is DesktopLlmManager.ModelOutcome.NotFound -> t("pc.ai.model.notFound", o.path)
        is DesktopLlmManager.ModelOutcome.NotAFile -> t("pc.ai.model.notAFile", o.path)
        is DesktopLlmManager.ModelOutcome.Unreadable -> t("pc.ai.model.unreadable", o.path)
        is DesktopLlmManager.ModelOutcome.Empty -> t("pc.ai.model.empty", o.path)
        is DesktopLlmManager.ModelOutcome.NotGguf ->
            t("pc.ai.model.notGguf", o.path)
    }

    // ---------------------------------------------------------------- plumbing

    private fun snapshot(): AiState {
        val inUse = manager.modelPath()
        // The model in use is always listed, even if it predates the library (old `model.path`).
        val models = runCatching {
            val all = library.all()
            val extra = inUse?.takeIf { p -> all.none { it.path == java.io.File(p).absolutePath } }
                ?.let { java.io.File(it) }?.takeIf { it.isFile }
                ?.let { com.oshi.desktop.ai.AiModelLibrary.Model(it.absoluteFile, it.length(), library.isInside(it)) }
            (all + listOfNotNull(extra)).map { m ->
                ModelRow(m.path, m.name, m.bytes, m.inAppFolder, inUse != null && java.io.File(inUse).absolutePath == m.path)
            }
        }.getOrDefault(emptyList())
        return AiState(
            modelPath = inUse,
            nativeProblem = manager.nativeProblem(),
            turns = synchronized(lock) { turns.toList() },
            busy = synchronized(lock) { busy },
            notice = synchronized(lock) { notice },
            chats = runCatching { history?.all().orEmpty() }.getOrDefault(emptyList())
                .map { ChatSummary(it.id, it.title, it.updatedAtMs, it.turns.size) },
            currentChatId = synchronized(lock) { chat?.id?.takeIf { chatStored } },
            models = models,
            modelsDir = library.modelsDir.absolutePath,
        )
    }

    private fun publish() {
        val next = snapshot()
        state = next
        onChange(next)
    }

    companion object {
        private fun defaultWorker(): Executor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "oshi-ui-ai").apply { isDaemon = true }
        }
    }
}
