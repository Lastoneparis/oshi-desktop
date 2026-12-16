package com.oshi.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oshi.desktop.i18n.t
import com.oshi.desktop.store.MediaType
import com.oshi.desktop.ui.OshiTheme
import com.oshi.desktop.ui.state.MessageRow
import com.oshi.desktop.ui.state.MessageSelection

/**
 * __MULTI_SELECT_2026_12_15__ The words [MessageSelection.copyText] needs, from the catalogs:
 * a row with no text is named for what it is, as the conversation list does.
 */
object CatalogSelectionLabels : MessageSelection.Labels {
    override val you: String get() = t("common.you")
    override val unknownSender: String get() = "?"
    override fun placeholder(row: MessageRow): String {
        row.poll?.let { return "📊 " + it.question }
        row.location?.let { loc -> return loc.address?.takeIf { it.isNotBlank() } ?: t("location.shared_location") }
        if (row.videoNote) return t("videonote.title")
        return when (MediaPresentation.of(row.attachment, probe = { null })?.kind) {
            MediaType.IMAGE -> t("media.photo")
            MediaType.VIDEO -> t("media.video")
            MediaType.AUDIO -> t("audio.voice_message")
            MediaType.CONTACT -> t("desktop.media.card.contact")
            MediaType.LOCATION -> t("location.shared_location")
            null -> ""
            else -> t("media_file")
        }
    }
}

/**
 * The header while messages are selected: close (Esc), "N selected", then Copy, Forward and
 * Delete. It takes focus when it appears, so Esc and Ctrl/Cmd+C reach the thread's key
 * handler even when the composer had it.
 */
@Composable
fun SelectionBar(
    count: Int,
    onClose: () -> Unit,
    onCopy: (() -> Unit)?,
    onForward: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .focusRequester(focus)
            .focusable()
            .padding(start = OshiTheme.sm, end = OshiTheme.sm, top = OshiTheme.sm, bottom = OshiTheme.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OshiTheme.xs),
    ) {
        GlyphButton(Glyph.CLOSE, t("common.cancel"), shortcut = "Esc", onClick = onClose)
        Text(
            t("attach.selected_count", count),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = Ink.strong,
            maxLines = 1,
            modifier = Modifier.weight(1f).padding(start = OshiTheme.xs),
        )
        onCopy?.let { GlyphButton(Glyph.COPY, t("message.action.copy"), shortcut = shortcutLabel("C", meta = true), onClick = it) }
        onForward?.let { GlyphButton(Glyph.FORWARD, t("message.action.forward"), onClick = it) }
        onDelete?.let { GlyphButton(Glyph.TRASH, t("message.action.delete"), onClick = it) }
    }
}

/**
 * One message row in selection mode: a check circle in the gutter, a tint when selected, and
 * a layer over the whole row that takes every click — so a click selects instead of opening
 * the photo or following the link under it. Shift-click extends, Ctrl/Cmd-click toggles.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SelectableMessageRow(
    selected: Boolean,
    selectable: Boolean,
    label: String,
    onClick: (shift: Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(OshiTheme.radiusMd)
            .background(if (selected) OshiTheme.brand.copy(alpha = 0.12f) else Color.Transparent),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                if (selectable) {
                    Box(
                        Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (selected) OshiTheme.brand else Color.Transparent)
                            .border(1.5.dp, if (selected) OshiTheme.brand else Ink.soft.copy(alpha = 0.6f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { if (selected) GlyphIcon(Glyph.CHECK, Color.White, 12.dp) }
                }
            }
            Box(Modifier.weight(1f)) { content() }
        }
        if (selectable) Box(
            Modifier
                .matchParentSize()
                .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { e ->
                    if (!e.buttons.isPrimaryPressed) return@onPointerEvent
                    e.changes.forEach { it.consume() }
                    onClick(e.keyboardModifiers.isShiftPressed)
                }
                .semantics {
                    role = Role.Checkbox
                    this.selected = selected
                    contentDescription = label
                    onClick { onClick(false); true }
                },
        )
    }
}
