package com.oshi.desktop.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oshi.desktop.i18n.t
import com.oshi.desktop.ui.OshiTheme
import com.oshi.desktop.ui.state.ConversationRow

/**
 * __NEXT_UNREAD_CHAT_2026_12_02__ Which conversation the next switch should slide IN.
 *
 * The thread pane is one composable that stays on screen while the selected conversation
 * changes under it, so the "slide the next chat in from below" has to know that THIS change
 * came from the next-chat gesture (or its click, menu item or chord) and not from a click in
 * the sidebar, which should stay instant. Whoever starts such a switch [arm]s the id; the
 * thread pane [consume]s it when that conversation arrives.
 */
object NextChatMotion {
    @Volatile private var armed: String? = null

    fun arm(conversationId: String) { armed = conversationId }

    /** True once for [conversationId] if it was armed. */
    fun consume(conversationId: String): Boolean {
        if (armed != conversationId) return false
        armed = null
        return true
    }
}

/** Height the pill takes at the bottom of the thread (the list is padded by this much). */
val NEXT_CHAT_PILL_SPACE = 52.dp

/**
 * The pill under the newest message: "Next: Alice  3", whose background fills as the wheel
 * keeps scrolling past the end. Clicking it opens that chat at once.
 */
@Composable
fun NextChatPill(target: ConversationRow, progress: Float, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val shown by animateFloatAsState(progress.coerceIn(0f, 1f), tween(90), label = "next-chat-progress")
    val (source, hovered) = rememberRowInteraction()
    val label = when {
        progress >= 1f -> t("desktop.next_chat.opening", target.label)
        progress > 0f -> t("desktop.next_chat.keep", target.label)
        else -> t("desktop.next_chat.label", target.label)
    }
    Box(
        modifier
            .widthIn(max = 360.dp)
            .height(36.dp)
            .clip(CircleShape)
            .background(OshiTheme.surfaceElevated)
            .border(1.dp, if (hovered.value || progress > 0f) OshiTheme.brand.copy(alpha = 0.6f) else OshiTheme.separator, CircleShape)
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClick = onOpen)
            .semantics { contentDescription = t("desktop.next_chat.open", target.label) },
    ) {
        // The fill: grows left to right with the overscroll.
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(shown).background(OshiTheme.brand.copy(alpha = 0.22f)))
        }
        Row(
            Modifier.padding(horizontal = 14.dp).align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("↓", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = OshiTheme.brand)
            Text(
                label,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Ink.strong,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (target.unread > 0) {
                Box(
                    Modifier.clip(CircleShape).background(OshiTheme.brand).padding(horizontal = 7.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (target.unread > 99) "99+" else target.unread.toString(),
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White,
                    )
                }
            }
        }
    }
}
