package com.oshi.desktop.ui.state

import com.oshi.desktop.i18n.catalogKey
import kotlin.math.max
import kotlin.math.min

/**
 * __INTERACTIVE_TOUR_DESKTOP_2026_12_04__ "The help guide should SHOW WHERE TO CLICK, not just
 * five screens of what to do." The desktop port of Android `ui/tour/TourModel.kt` (f31382ca8)
 * and iOS `GuidedTour.swift` (37dee7e1e).
 *
 * The pure half: what a lesson is, which real control each step points at, the state machine
 * that moves from one step to the next, and the coach mark's geometry. No Compose here, so every
 * rule is unit-tested (`TourMachineTest`, `TourGeometryTest`).
 *
 * How a lesson moves: the person performs the REAL click on the REAL control. The tour never
 * drives the app — it watches which marked controls ([TourTarget]) are on screen and moves on
 * when the next step's control appears (the pane opened, the card unfolded). Back out, and it
 * follows you back. Nothing is ever sent or created for the person.
 */

/** A real control the tour can point at. Marked in the UI with `Modifier.tourTarget(…)`. */
enum class TourTarget {
    /** The destination strip at the top of the window: AI and New. */
    DEST_AI,
    DEST_NEW,
    /** The conversation list (shown or empty): "there is no chat to open" is read from it. */
    CHAT_LIST,
    /** The first 1:1 or group row of the list, and the first 1:1 row. */
    CHAT_ROW,
    CHAT_ROW_DIRECT,
    /** Merged list: the compose button above the list, and its "New group" row. */
    NEW_BUTTON,
    NEW_MENU_GROUP,
    /** Two-half list: the Groups segment. */
    TAB_GROUPS,
    /** The create-group card: name, members, Create. */
    GROUP_NAME,
    GROUP_MEMBERS,
    GROUP_CREATE,
    /** New: the paste field, the camera button, the "copy invitation" link button. */
    NEW_PASTE,
    NEW_SCAN,
    NEW_SHARE,
    /** In a 1:1 chat only: "+" (a contact card is not offered in a group), and the panel's Contact tile, and its picker. */
    COMPOSER_PLUS,
    ATTACH_CONTACT,
    CONTACT_PICKER,
    /** The message box of any chat. */
    COMPOSER_FIELD,
    /** AI: "Add a model" (setup), and the question box. */
    AI_ADD_MODEL,
    AI_INPUT,
}

enum class Lesson { ADD_SOMEONE, SHARE_CONTACT, CREATE_GROUP, USE_AI, SEND_PRICE }

enum class StepKind {
    /** Click the highlighted control. Advances when a following step's control appears. */
    TAP,
    /** Read; the tooltip has a Next button (and Enter presses it). */
    INFO,
    /** Last card, no target. */
    FINISH,
}

enum class SpotShape { ROUNDED, CIRCLE }

/**
 * One step. [textKey] is a catalog key whose `%@` / `%1$@` are filled with the catalog strings
 * of [argKeys] — the REAL labels of the controls it names, drawn in bold (the old guide's rule:
 * never retype a button name in a sentence).
 */
data class TourStep(
    val target: TourTarget?,
    val kind: StepKind,
    val textKey: String,
    val argKeys: List<String> = emptyList(),
    /** May not exist here (no contacts to pick, a model already set up): skipped after a grace. */
    val optional: Boolean = false,
    /** When the control goes away after being shown, the step is done (a card or picker closed). */
    val advanceWhenGone: Boolean = false,
    /** Needs a conversation in the list; none → "This needs a chat". */
    val needsChat: Boolean = false,
    /** Offer "Type @BTC for me": it TYPES into the message box, never sends. */
    val insertTicker: Boolean = false,
    /** The control is a text field: Enter belongs to the field (sending, a new line), not to Next. */
    val typing: Boolean = false,
    /** The control is in a popup menu: put the tooltip BESIDE it, where the menu cannot cover it. */
    val beside: Boolean = false,
    val shape: SpotShape = SpotShape.ROUNDED,
)

/** The lessons, checked against the controls they point at (see each target's call site). */
object TourLessons {
    val order: List<Lesson> = listOf(
        Lesson.ADD_SOMEONE, Lesson.SHARE_CONTACT, Lesson.CREATE_GROUP, Lesson.USE_AI, Lesson.SEND_PRICE,
    )

    /** What "Type @BTC for me" puts in the message box. */
    const val SAMPLE_TICKER = "@BTC"

    /** The lesson list's title and line (the old guide's page title / subtitle). */
    fun titleKey(l: Lesson): String = when (l) {
        Lesson.ADD_SOMEONE -> catalogKey("desktop.guide.add.title")
        Lesson.SHARE_CONTACT -> catalogKey("desktop.guide.share.title")
        Lesson.CREATE_GROUP -> catalogKey("desktop.guide.group.title")
        Lesson.USE_AI -> catalogKey("desktop.guide.ai.title")
        Lesson.SEND_PRICE -> catalogKey("desktop.guide.price.title")
    }

    fun lineKey(l: Lesson): String = when (l) {
        Lesson.ADD_SOMEONE -> catalogKey("desktop.guide.add.sub")
        Lesson.SHARE_CONTACT -> catalogKey("desktop.guide.share.sub")
        Lesson.CREATE_GROUP -> catalogKey("desktop.guide.group.sub")
        Lesson.USE_AI -> catalogKey("desktop.guide.ai.sub")
        Lesson.SEND_PRICE -> catalogKey("desktop.guide.price.sub")
    }

    /**
     * [mergedChats]: the chat list is one list with a compose button (fresh profiles), or the
     * Messages / Groups halves (profiles that had the app before) — `ChatListSettings.merged`.
     */
    fun steps(lesson: Lesson, mergedChats: Boolean): List<TourStep> = when (lesson) {
        Lesson.ADD_SOMEONE -> listOf(
            TourStep(TourTarget.DEST_NEW, StepKind.TAP, catalogKey("desktop.guide.add.s1"), listOf(catalogKey("tab.new"))),
            TourStep(
                TourTarget.NEW_PASTE, StepKind.INFO, catalogKey("desktop.guide.add.s2"),
                listOf(catalogKey("new.add_contact"), catalogKey("new.start_conversation")), typing = true,
            ),
            TourStep(TourTarget.NEW_SCAN, StepKind.INFO, catalogKey("desktop.guide.add.s3"), listOf(catalogKey("a11y.scan_qr")), shape = SpotShape.CIRCLE),
            TourStep(
                TourTarget.NEW_SHARE, StepKind.INFO, catalogKey("desktop.guide.add.s4"),
                listOf(catalogKey("my_qr_code"), catalogKey("conv.new.copy_share_text")), shape = SpotShape.CIRCLE,
            ),
            TourStep(null, StepKind.FINISH, catalogKey("desktop.tour.done_add")),
        )
        // A contact card addresses one person: the desktop offers it in 1:1 chats only.
        Lesson.SHARE_CONTACT -> listOf(
            TourStep(TourTarget.CHAT_ROW_DIRECT, StepKind.TAP, catalogKey("desktop.guide.share.s1"), needsChat = true),
            TourStep(
                TourTarget.COMPOSER_PLUS, StepKind.TAP, catalogKey("desktop.guide.share.s2"),
                listOf(catalogKey("attach.option.contact")), shape = SpotShape.CIRCLE,
            ),
            TourStep(TourTarget.ATTACH_CONTACT, StepKind.TAP, catalogKey("desktop.tour.click"), listOf(catalogKey("attach.option.contact"))),
            TourStep(TourTarget.CONTACT_PICKER, StepKind.INFO, catalogKey("desktop.guide.share.s3"), advanceWhenGone = true),
            TourStep(null, StepKind.FINISH, catalogKey("desktop.guide.share.s4")),
        )
        Lesson.CREATE_GROUP -> (
            if (mergedChats) listOf(
                TourStep(
                    TourTarget.NEW_BUTTON, StepKind.TAP, catalogKey("desktop.guide.group.s1_merged"),
                    listOf(catalogKey("tab.messages"), catalogKey("chats.merged.new_group")), shape = SpotShape.CIRCLE,
                ),
                TourStep(TourTarget.NEW_MENU_GROUP, StepKind.TAP, catalogKey("desktop.tour.click"), listOf(catalogKey("chats.merged.new_group")), beside = true),
            ) else listOf(
                TourStep(
                    TourTarget.TAB_GROUPS, StepKind.TAP, catalogKey("desktop.guide.group.s1_split"),
                    listOf(catalogKey("tab.messages"), catalogKey("tab.groups")),
                ),
            )
            ) + listOf(
            TourStep(TourTarget.GROUP_NAME, StepKind.INFO, catalogKey("desktop.guide.group.s2"), typing = true),
            TourStep(TourTarget.GROUP_MEMBERS, StepKind.INFO, catalogKey("desktop.guide.group.s3"), optional = true),
            TourStep(
                TourTarget.GROUP_CREATE, StepKind.INFO, catalogKey("desktop.guide.group.s4"),
                listOf(catalogKey("button_create_group")), optional = true, advanceWhenGone = true,
            ),
            TourStep(null, StepKind.FINISH, catalogKey("desktop.tour.done_generic")),
        )
        Lesson.USE_AI -> listOf(
            TourStep(TourTarget.DEST_AI, StepKind.TAP, catalogKey("desktop.guide.ai.s1"), listOf(catalogKey("desktop.destination.ai"))),
            // Setup only shows while no model is ready; with one, this is skipped.
            TourStep(TourTarget.AI_ADD_MODEL, StepKind.INFO, catalogKey("desktop.guide.ai.s2"), listOf(catalogKey("desktop.ai.models.add")), optional = true),
            TourStep(TourTarget.AI_INPUT, StepKind.INFO, catalogKey("desktop.guide.ai.s3"), optional = true, typing = true),
            TourStep(null, StepKind.FINISH, catalogKey("desktop.guide.ai.s4")),
        )
        Lesson.SEND_PRICE -> listOf(
            TourStep(TourTarget.CHAT_ROW, StepKind.TAP, catalogKey("desktop.tour.open_chat"), needsChat = true),
            TourStep(TourTarget.COMPOSER_FIELD, StepKind.INFO, catalogKey("desktop.tour.price_type"), insertTicker = true, typing = true),
            TourStep(TourTarget.COMPOSER_FIELD, StepKind.INFO, catalogKey("desktop.guide.price.s2"), typing = true),
            TourStep(null, StepKind.FINISH, catalogKey("desktop.guide.price.s3")),
        )
    }
}

enum class TourPhase {
    /** The step's control is on screen: spotlight + tooltip. */
    SHOWING,
    /** Waiting for the step's control to appear (the person is on the way). Nothing drawn. */
    SEEKING,
    /** Waited too long: "Can't find it? Show me again". */
    LOST,
    /** On the chat list, but there is no conversation to open. */
    NEEDS_CHAT,
    /** Last card. */
    FINISHED,
    /** Closed (Done, Exit, Esc). */
    CLOSED,
}

data class TourState(
    val lesson: Lesson,
    val steps: List<TourStep>,
    val index: Int = 0,
    val phase: TourPhase = TourPhase.SEEKING,
    /** When the current target was last seen / the current wait began (ms, monotonic). */
    val since: Long = 0L,
    /** The step's control was on screen at least once (for [TourStep.advanceWhenGone]). */
    val seen: Boolean = false,
    /** Finished normally (the last card's Done): persisted as learned. */
    val completed: Boolean = false,
) {
    val step: TourStep get() = steps[index]

    /** The control the spotlight is on now, or null. */
    val shownTarget: TourTarget? get() = if (phase == TourPhase.SHOWING) step.target else null

    /** Steps that point at something (the counter: "Step 2 of 4"). */
    val countable: Int get() = steps.count { it.kind != StepKind.FINISH }

    val active: Boolean get() = phase != TourPhase.CLOSED
}

/**
 * The tour's rules. Every result is a function of the old state, [now] (a monotonic clock in
 * ms) and [visible] (the marked controls on screen now).
 */
object TourMachine {
    /** No control for this long → "Can't find it?". */
    const val LOST_AFTER_MS = 8_000L
    /** An optional step whose control never shows is skipped after this. */
    const val OPTIONAL_GRACE_MS = 1_200L
    /** An earlier step's control alone on screen this long → the person went back. */
    const val BACK_AFTER_MS = 700L
    /** On the chat list with no conversation row for this long → "This needs a chat". */
    const val NO_CHAT_AFTER_MS = 1_500L

    fun start(lesson: Lesson, mergedChats: Boolean, now: Long): TourState =
        TourState(lesson, TourLessons.steps(lesson, mergedChats), since = now)

    fun update(s: TourState, visible: Set<TourTarget>, now: Long): TourState {
        if (s.phase == TourPhase.CLOSED || s.phase == TourPhase.FINISHED) return s
        val step = s.step
        if (step.kind == StepKind.FINISH) return s.copy(phase = TourPhase.FINISHED)

        // 1. Forward: a following step's control appeared because the person did this step.
        // Optional steps in between may be passed over (the AI pane with a model already set up
        // has no "Add a model": the question box is what appears).
        if (step.kind == StepKind.TAP) {
            var k = s.index + 1
            while (k < s.steps.size) {
                val l = s.steps[k]
                if (l.kind == StepKind.FINISH) break
                if (l.target != null && l.target != step.target && l.target in visible) return moveTo(s, k, visible, now)
                if (!l.optional) break
                k++
            }
        }

        val on = step.target != null && step.target in visible
        if (on) return s.copy(phase = TourPhase.SHOWING, since = now, seen = true)

        // The control is not on screen.
        if (s.seen && step.advanceWhenGone && now - s.since >= BACK_AFTER_MS) {
            return moveTo(s, s.index + 1, visible, now)
        }

        // 2. Back: an earlier step's CLICK target is on screen and nothing after it is → the
        // person backed out (went to another destination, closed the chat or the menu).
        if (now - s.since >= BACK_AFTER_MS) {
            for (k in s.index - 1 downTo 0) {
                val e = s.steps[k]
                if (e.kind != StepKind.TAP || e.target == null || e.target !in visible) continue
                val laterOn = s.steps.drop(k + 1).any { l -> l.target != null && l.target != e.target && l.target in visible }
                if (!laterOn) return moveTo(s, k, visible, now)
            }
        }

        if (step.optional && now - s.since >= OPTIONAL_GRACE_MS) {
            return moveTo(s, s.index + 1, visible, now)
        }
        if (step.needsChat && TourTarget.CHAT_LIST in visible && now - s.since >= NO_CHAT_AFTER_MS) {
            return s.copy(phase = TourPhase.NEEDS_CHAT)
        }
        if (s.phase == TourPhase.NEEDS_CHAT) return s
        if (now - s.since >= LOST_AFTER_MS) return s.copy(phase = TourPhase.LOST)
        return s.copy(phase = if (s.phase == TourPhase.LOST) TourPhase.LOST else TourPhase.SEEKING)
    }

    /** The tooltip's Next (and Enter on an information step). */
    fun next(s: TourState, now: Long): TourState {
        if (!s.active) return s
        if (s.step.kind == StepKind.FINISH) return s.copy(phase = TourPhase.CLOSED, completed = true)
        return moveTo(s, s.index + 1, emptySet(), now)
    }

    /** "Show me again": back to the first step (the host returns to the chat list). */
    fun restart(s: TourState, now: Long): TourState =
        s.copy(index = 0, phase = TourPhase.SEEKING, since = now, seen = false)

    fun close(s: TourState): TourState = s.copy(phase = TourPhase.CLOSED)

    /** Does Enter mean Next right now? Only on an information step that is not a text field. */
    fun enterIsNext(s: TourState?): Boolean =
        s != null && s.phase == TourPhase.SHOWING && s.step.kind == StepKind.INFO && !s.step.typing

    private fun moveTo(s: TourState, index: Int, visible: Set<TourTarget>, now: Long): TourState {
        val i = index.coerceIn(0, s.steps.size - 1)
        val step = s.steps[i]
        val moved = s.copy(index = i, phase = TourPhase.SEEKING, since = now, seen = false)
        if (step.kind == StepKind.FINISH) return moved.copy(phase = TourPhase.FINISHED)
        val on = step.target != null && step.target in visible
        return if (on) moved.copy(phase = TourPhase.SHOWING, seen = true) else moved
    }
}

/** Where "Type @BTC for me" puts the symbol: after what is already typed, never sent. */
object TourComposer {
    fun insert(current: String, token: String): String = when {
        current.isBlank() -> token
        current.endsWith(" ") || current.endsWith("\n") -> current + token
        else -> "$current $token"
    }
}

/** A rectangle in window pixels. No Compose types, so the geometry is tested as is. */
data class PxRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val isEmpty: Boolean get() = width <= 0f || height <= 0f
    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
    fun offset(dx: Float, dy: Float) = PxRect(left + dx, top + dy, right + dx, bottom + dy)
    fun intersect(o: PxRect): PxRect = PxRect(max(left, o.left), max(top, o.top), min(right, o.right), min(bottom, o.bottom))
}

object TourGeometry {
    /**
     * The hole cut in the scrim around a control: its bounds grown by [padding], made square
     * around the centre for a [SpotShape.CIRCLE], then clamped to [screen].
     */
    fun spotlight(target: PxRect, padding: Float, screen: PxRect, shape: SpotShape): PxRect {
        var r = PxRect(target.left - padding, target.top - padding, target.right + padding, target.bottom + padding)
        if (shape == SpotShape.CIRCLE) {
            val radius = max(r.width, r.height) / 2f
            r = PxRect(r.centerX - radius, r.centerY - radius, r.centerX + radius, r.centerY + radius)
        }
        return PxRect(
            r.left.coerceIn(screen.left, screen.right),
            r.top.coerceIn(screen.top, screen.bottom),
            r.right.coerceIn(screen.left, screen.right),
            r.bottom.coerceIn(screen.top, screen.bottom),
        )
    }

    /** Is enough of a control on screen to point at it (at least [minFraction] of it)? */
    fun isVisible(target: PxRect, window: PxRect, minFraction: Float = 0.5f): Boolean {
        if (target.isEmpty) return false
        val i = target.intersect(window)
        if (i.isEmpty) return false
        return (i.width * i.height) >= minFraction * (target.width * target.height)
    }

    /**
     * The four blockers around the hole: top, bottom, left, right bands of [screen] that catch
     * clicks. The hole itself is covered by none of them, so a click there reaches the real
     * control under the overlay untouched. Empty bands are dropped.
     */
    fun blockers(hole: PxRect, screen: PxRect): List<PxRect> = bands(hole, screen).filterNot { it.isEmpty }

    /** The four bands of [blockers] in a fixed order (top, bottom, left, right), empty ones kept. */
    fun bands(hole: PxRect, screen: PxRect): List<PxRect> = listOf(
        PxRect(screen.left, screen.top, screen.right, hole.top),
        PxRect(screen.left, hole.bottom, screen.right, screen.bottom),
        PxRect(screen.left, hole.top, hole.left, hole.bottom),
        PxRect(hole.right, hole.top, screen.right, hole.bottom),
    )

    /**
     * Where the tooltip goes (its top-left corner). Default: below the hole if it fits, else
     * above, else beside, else pinned inside the window. [beside]: right of the hole first, then
     * left, then the default order — for a control in a popup menu, which would cover a tooltip
     * placed above or below it. Always kept [margin] inside [screen].
     */
    fun tooltipPosition(
        hole: PxRect?,
        tipW: Float,
        tipH: Float,
        screen: PxRect,
        margin: Float,
        gap: Float,
        beside: Boolean = false,
    ): Pair<Float, Float> {
        val minX = screen.left + margin
        val maxX = max(minX, screen.right - margin - tipW)
        val minY = screen.top + margin
        val maxY = max(minY, screen.bottom - margin - tipH)
        if (hole == null) {
            return (screen.centerX - tipW / 2f).coerceIn(minX, maxX) to (screen.centerY - tipH / 2f).coerceIn(minY, maxY)
        }
        val x = (hole.centerX - tipW / 2f).coerceIn(minX, maxX)
        val sideY = (hole.centerY - tipH / 2f).coerceIn(minY, maxY)
        val right = hole.right + gap
        val left = hole.left - gap - tipW
        val fitsRight = right + tipW <= screen.right - margin
        val fitsLeft = left >= screen.left + margin
        if (beside) {
            if (fitsRight) return right to sideY
            if (fitsLeft) return left to sideY
        }
        val below = hole.bottom + gap
        if (below + tipH <= screen.bottom - margin) return x to below
        val above = hole.top - gap - tipH
        if (above >= screen.top + margin) return x to above
        if (fitsRight) return right to sideY
        if (fitsLeft) return left to sideY
        return x to maxY
    }
}
