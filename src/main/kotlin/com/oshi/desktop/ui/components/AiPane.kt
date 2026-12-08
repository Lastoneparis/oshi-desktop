package com.oshi.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oshi.desktop.i18n.t
import com.oshi.desktop.ui.OshiTheme
import com.oshi.desktop.ui.state.AiConsoleModel
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

/**
 * The AI destination — PARITY.md row 2.5, redrawn as the phones' AI tab: a chat with the
 * local model, suggestion chips, and the model chosen with a file picker instead of a
 * typed path.
 *
 * The honesty of the old screen is kept, just shorter: when the llama.cpp library or the
 * model file is missing, the setup card says so before anything else, and the composer
 * appears only when a question could actually be answered. Nothing leaves the machine —
 * there is no HTTP client anywhere in this path.
 */
/** __N8_AI_HISTORY_2026_12_02__ / __N8_AI_MODELS_2026_12_02__ the chat list and the models section. */
class AiPaneActions(
    val onOpenChat: (String) -> Unit = {},
    val onRenameChat: (id: String, title: String) -> Unit = { _, _ -> },
    val onDeleteChat: (String) -> Unit = {},
    val onRemoveModel: (String) -> Unit = {},
    /** True when removing this model deletes the file (it is in OSHI's models folder). */
    val removalDeletesFile: (String) -> Boolean = { false },
)

@Composable
fun AiPane(
    state: AiConsoleModel.AiState,
    onUseModel: (String) -> Unit,
    onAsk: (String) -> Unit,
    onForget: () -> Unit,
    modifier: Modifier = Modifier,
    /** Injectable so a render does not open a native dialog. */
    pickModel: () -> String? = ::pickGgufFile,
    actions: AiPaneActions = AiPaneActions(),
) = ProvideLocaleDirection {
    var question by remember { mutableStateOf("") }
    var setupOpen by remember { mutableStateOf(false) }
    val ready = state.modelPath != null && state.nativeProblem == null
    Row(modifier.fillMaxSize().background(OshiTheme.paneGround)) {
    // __N8_AI_HISTORY_2026_12_02__ the saved chats, newest first, beside the conversation.
    ChatList(state, onNew = { setupOpen = false; onForget() }, onOpen = { setupOpen = false; actions.onOpenChat(it) }, actions = actions,
        modifier = Modifier.width(240.dp).fillMaxHeight())
    Box(Modifier.width(1.dp).fillMaxHeight().background(OshiTheme.separator))
    Column(Modifier.weight(1f).fillMaxHeight()) {
        ToolHeader(t("ai_assistant"), t("ai_on_device_footer"), ToolGlyph.SPARKLE) {
            state.modelPath?.let { path ->
                ToolPill(File(path).name, modifier = Modifier.widthIn(max = 260.dp))
            }
            if (state.turns.isNotEmpty()) ToolIconButton(ToolGlyph.COMPOSE, t("ai_new_chat")) { onForget() }
            ToolIconButton(ToolGlyph.SETTINGS, t("pc.ai.model.title"), active = setupOpen) { setupOpen = !setupOpen }
        }
        Hairline()
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            if (!ready || setupOpen) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OshiTheme.xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(OshiTheme.lg)) {
                        if (!ready) ToolEmptyState(t("ai_offline_assistant"), t("pc.ai.setup.body"), mascot = "thinking")
                        state.notice?.let { ToolNotice(it.text, if (it.severity == com.oshi.desktop.ui.state.Severity.ERROR) ToolTone.ERROR else ToolTone.SUCCESS) }
                        ModelCard(state, onUseModel, pickModel, actions)
                        ToolCard {
                            for ((g, k) in listOf(ToolGlyph.SHIELD to t("ai_feature_privacy"), ToolGlyph.WIFI to t("ai_feature_offline"), ToolGlyph.TEXT to t("ai_feature_text"), ToolGlyph.EYE_OFF to t("ai_feature_no_image"))) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OshiTheme.md)) {
                                    ToolIcon(g, OshiTheme.brand, 18.dp)
                                    Text(k, style = ToolType.body, color = Ink.strong)
                                }
                            }
                        }
                    }
                }
            } else {
                Conversation(state, onAsk = onAsk, modifier = Modifier.fillMaxSize())
            }
        }
        if (ready && !setupOpen) {
            Hairline()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = OshiTheme.xl, vertical = OshiTheme.md),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm),
            ) {
                ToolField(
                    question, { question = it }, t("ai_ask_anything"),
                    Modifier.weight(1f).tourTarget(com.oshi.desktop.ui.state.TourTarget.AI_INPUT).onEnter { if (state.canAsk && question.isNotBlank()) { onAsk(question); question = "" } },
                    enabled = !state.busy,
                    container = OshiTheme.surfaceElevated,
                )
                Box(
                    Modifier.size(40.dp).clip(CircleShape)
                        .background(if (state.canAsk && question.isNotBlank()) OshiTheme.brandGradient else androidx.compose.ui.graphics.SolidColor(OshiTheme.separator))
                        .clickable(enabled = state.canAsk && question.isNotBlank(), role = Role.Button) { onAsk(question); question = "" }
                        .semantics { contentDescription = t("ai.a11y_send_message") },
                    contentAlignment = Alignment.Center,
                ) { ToolIcon(ToolGlyph.SEND, Color.White, 18.dp) }
            }
        }
    }
    }
}

/** __N8_AI_HISTORY_2026_12_02__ New chat, then every saved chat; rename and delete on hover. */
@Composable
private fun ChatList(state: AiConsoleModel.AiState, onNew: () -> Unit, onOpen: (String) -> Unit, actions: AiPaneActions, modifier: Modifier) {
    var renaming by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<AiConsoleModel.ChatSummary?>(null) }
    Column(modifier.background(OshiTheme.background).padding(OshiTheme.md), verticalArrangement = Arrangement.spacedBy(OshiTheme.xs)) {
        ToolButton(t("ai_new_chat"), Modifier.fillMaxWidth(), icon = ToolGlyph.COMPOSE, style = ToolButtonStyle.PRIMARY, enabled = !state.busy, onClick = onNew)
        Spacer(Modifier.height(OshiTheme.sm))
        Text(t("ai_recent_chats"), style = ToolType.caption, color = Ink.soft, modifier = Modifier.padding(horizontal = OshiTheme.sm))
        if (state.chats.isEmpty()) {
            ToolHint(t("ai_no_conversations"), Modifier.padding(OshiTheme.sm))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(state.chats, key = { it.id }) { chat ->
                if (renaming == chat.id) {
                    ToolField(
                        renameText, { renameText = it }, t("ai_new_chat"),
                        Modifier.fillMaxWidth().onEnter {
                            if (renameText.isNotBlank()) actions.onRenameChat(chat.id, renameText)
                            renaming = null
                        },
                        container = OshiTheme.surfaceElevated,
                    ) {
                        ToolIconButton(ToolGlyph.CHECK, t("common.save"), size = 26.dp) {
                            if (renameText.isNotBlank()) actions.onRenameChat(chat.id, renameText)
                            renaming = null
                        }
                        ToolIconButton(ToolGlyph.CLOSE, t("common.cancel"), size = 26.dp) { renaming = null }
                    }
                } else {
                    val (source, hovered) = rememberRowInteraction()
                    Row(
                        Modifier.fillMaxWidth().clip(OshiTheme.radiusSm)
                            .background(
                                when {
                                    state.currentChatId == chat.id -> OshiTheme.brand.copy(alpha = 0.12f)
                                    hovered.value -> OshiTheme.textPrimary.copy(alpha = 0.05f)
                                    else -> Color.Transparent
                                },
                            )
                            .clickable(interactionSource = source, indication = null, enabled = !state.busy) { onOpen(chat.id) }
                            .hoverable(source)
                            .padding(start = OshiTheme.sm, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            chat.title.ifBlank { t("ai_new_chat") },
                            style = ToolType.body, color = Ink.strong, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(vertical = OshiTheme.sm),
                        )
                        if (hovered.value || state.currentChatId == chat.id) {
                            ToolIconButton(ToolGlyph.EDIT, t("desktop.ai.chat.rename"), size = 28.dp) { renameText = chat.title; renaming = chat.id }
                            ToolIconButton(ToolGlyph.TRASH, t("desktop.ai.chat.delete"), size = 28.dp, tint = OshiTheme.danger) { deleting = chat }
                        }
                    }
                }
            }
        }
    }
    deleting?.let { chat ->
        ConfirmDestructiveDialog(
            title = t("desktop.ai.chat.delete"),
            text = t("desktop.ai.chat.delete_confirm", chat.title.ifBlank { t("ai_new_chat") }),
            confirmLabel = t("common.delete"),
            onConfirm = { actions.onDeleteChat(chat.id) },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun ModelCard(state: AiConsoleModel.AiState, onUseModel: (String) -> Unit, pickModel: () -> String?, actions: AiPaneActions) {
    var path by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<AiConsoleModel.ModelRow?>(null) }
    ToolCard(title = t("desktop.ai.models.title"), icon = ToolGlyph.CHIP) {
        // __N8_AI_MODELS_2026_12_02__ every installed model: name, size, where; use or remove.
        if (state.models.isEmpty()) ToolHint(t("pc.ai.model.none"))
        for (m in state.models) {
            ToolRow(
                m.name,
                subtitle = humanBytes(m.bytes) + " · " + (if (m.inAppFolder) t("desktop.ai.models.in_folder") else m.path),
                icon = ToolGlyph.CHIP,
                selected = m.inUse,
                onClick = if (m.inUse) null else ({ onUseModel(m.path) }),
            ) {
                if (m.inUse) ToolPill(t("pc.ai.model.inUse"))
                else ToolButton(t("pc.ai.model.use"), style = ToolButtonStyle.QUIET) { onUseModel(m.path) }
                ToolIconButton(ToolGlyph.TRASH, t("common.remove"), size = 30.dp, tint = OshiTheme.danger) { removing = m }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
            ToolButton(t("desktop.ai.models.add"), icon = ToolGlyph.PLUS, style = ToolButtonStyle.PRIMARY,
                modifier = Modifier.tourTarget(com.oshi.desktop.ui.state.TourTarget.AI_ADD_MODEL)) { pickModel()?.let(onUseModel) }
        }
        ToolField(path, { path = it }, "/path/to/model.gguf", Modifier.fillMaxWidth(), mono = true) {
            if (path.isNotBlank()) ToolIconButton(ToolGlyph.CHECK, t("pc.ai.model.use"), size = 28.dp) { onUseModel(path); path = "" }
        }
        state.nativeProblem?.let { ToolNotice(t("pc.ai.nativeMissing", it), ToolTone.WARNING) }
    }
    removing?.let { m ->
        val deletes = actions.removalDeletesFile(m.path)
        ConfirmDestructiveDialog(
            title = t("common.remove") + " " + m.name,
            text = if (deletes) t("desktop.ai.models.remove_delete", m.name) else t("desktop.ai.models.remove_unlink", m.name),
            confirmLabel = if (deletes) t("common.delete") else t("common.remove"),
            onConfirm = { actions.onRemoveModel(m.path) },
            onDismiss = { removing = null },
        )
    }
}

@Composable
private fun Conversation(state: AiConsoleModel.AiState, onAsk: (String) -> Unit, modifier: Modifier) {
    val list = rememberLazyListState()
    LaunchedEffect(state.turns.size, state.busy) { if (state.turns.isNotEmpty()) list.animateScrollToItem(state.turns.size + (if (state.busy) 1 else 0)) }
    if (state.turns.isEmpty() && !state.busy) {
        Column(modifier.padding(OshiTheme.xl), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            ToolEmptyState(t("ai_offline_assistant"), t("ai_powered_local"), mascot = "wave")
            Column(Modifier.widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
                for (s in listOf(t("ai_suggest_email"), t("ai_suggest_poem"), t("ai_suggest_quantum"), t("ai_suggest_capitals"))) {
                    ToolRow(s, icon = ToolGlyph.SPARKLE, onClick = { onAsk(s) }, modifier = Modifier.clip(OshiTheme.radiusMd).background(OshiTheme.surfaceElevated))
                }
            }
        }
        return
    }
    LazyColumn(modifier, state = list, contentPadding = PaddingValues(horizontal = OshiTheme.xl, vertical = OshiTheme.lg), verticalArrangement = Arrangement.spacedBy(OshiTheme.md)) {
        items(state.turns) { turn ->
            Column(verticalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
                Bubble(turn.question, mine = true)
                if (turn.ok) Bubble(turn.answer, mine = false, footnote = turn.detail)
                else Bubble(turn.detail.orEmpty(), mine = false, error = true)
            }
        }
        if (state.busy) item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
                AssistantAvatar()
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = OshiTheme.brand)
                Text(t("ai.a11y_thinking"), style = ToolType.caption, color = Ink.soft)
            }
        }
    }
}

@Composable
private fun AssistantAvatar() {
    Box(Modifier.size(30.dp).clip(CircleShape).background(OshiTheme.brandGradient), contentAlignment = Alignment.Center) {
        ToolIcon(ToolGlyph.SPARKLE, Color.White, 16.dp)
    }
}

@Composable
private fun Bubble(text: String, mine: Boolean, footnote: String? = null, error: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.Top) {
        if (!mine) { AssistantAvatar(); Spacer(Modifier.width(OshiTheme.sm)) }
        Column(
            Modifier.widthIn(max = 620.dp)
                .clip(RoundedCornerShape(18.dp))
                .then(
                    when {
                        mine -> Modifier.background(OshiTheme.brandGradient)
                        error -> Modifier.background(OshiTheme.danger.copy(alpha = 0.12f))
                        else -> Modifier.background(OshiTheme.surfaceElevated)
                    },
                )
                .padding(horizontal = OshiTheme.lg, vertical = OshiTheme.md),
            verticalArrangement = Arrangement.spacedBy(OshiTheme.xs),
        ) {
            if (error) Row(horizontalArrangement = Arrangement.spacedBy(OshiTheme.sm)) {
                ToolIcon(ToolGlyph.ALERT, OshiTheme.danger, 16.dp)
                Text(text, style = ToolType.body, color = Ink.strong)
            } else SelectionContainer {
                Text(text, style = ToolType.natural.copy(fontSize = 14.sp), color = if (mine) Ink.onBrandStrong else Ink.strong)
            }
            if (footnote != null) Text(footnote, style = ToolType.caption, color = if (mine) Ink.onBrandSoft else Ink.soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun pickGgufFile(): String? {
    val dialog = com.oshi.desktop.ui.DialogOwner.fileDialog(t("pc.ai.model.choose"), FileDialog.LOAD)
    return try {
        dialog.setFilenameFilter { _, name -> name.endsWith(".gguf", ignoreCase = true) }
        // __FILEDIALOG_FILTER_IS_A_NOOP_ON_WINDOWS_2026_11_19__ setFilenameFilter does nothing in
        // the Windows native dialog; a "*.gguf" file name is what that dialog filters on.
        if (com.oshi.desktop.store.DesktopPaths.isWindows) dialog.file = "*.gguf"
        dialog.isVisible = true
        dialog.file?.takeIf { it.endsWith(".gguf", ignoreCase = true) }?.let { File(dialog.directory, it).absolutePath }
    } finally { dialog.dispose() }
}
