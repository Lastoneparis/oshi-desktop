package com.oshi.desktop.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oshi.desktop.i18n.t
import com.oshi.desktop.ui.ChatListSettings
import com.oshi.desktop.ui.MotionPreference
import com.oshi.desktop.ui.OshiTheme
import com.oshi.desktop.ui.state.GuideText
import com.oshi.desktop.ui.state.Lesson
import com.oshi.desktop.ui.state.PxRect
import com.oshi.desktop.ui.state.SpotShape
import com.oshi.desktop.ui.state.StepKind
import com.oshi.desktop.ui.state.TourGeometry
import com.oshi.desktop.ui.state.TourLessons
import com.oshi.desktop.ui.state.TourMachine
import com.oshi.desktop.ui.state.TourPhase
import com.oshi.desktop.ui.state.TourState
import com.oshi.desktop.ui.state.TourStep
import com.oshi.desktop.ui.state.TourTarget
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * __INTERACTIVE_TOUR_DESKTOP_2026_12_04__ The running "Show me" tour and the registry of marked
 * controls (the desktop port of Android `ui/tour/Tour.kt`, f31382ca8).
 *
 * One per process, on the UI thread. A control marks itself with [Modifier.tourTarget]; its
 * bounds are kept in WINDOW pixels (`boundsInWindow`, already clipped by every scrolling or
 * clipping ancestor, so a row scrolled out of the list is not "on screen"). [TourLayer], drawn
 * once over the whole window, reads them back.
 *
 * Every lesson is driven by the person: the tour points, the person clicks the real control,
 * and the tour moves on when the next control appears ([TourMachine]). It never clicks, types
 * a message into a chat on its own, sends or creates anything — the one helper, "Type @BTC for
 * me", puts the symbol in the message box and stops there.
 */
object Tour {
    class Registration(val targets: List<TourTarget>, val bounds: PxRect, val stamp: Long)

    private val regs = LinkedHashMap<Any, Registration>()
    private var stampCounter = 0L

    /** Bumped when a registration changes while a lesson runs, so the overlay redraws. */
    var registryVersion by mutableIntStateOf(0)
        private set

    /** The lesson in progress, or null. */
    var state by mutableStateOf<TourState?>(null)
        private set

    /** Bumped by start / "Show me again": the window returns to the chat list. */
    var goToChatsRequest by mutableIntStateOf(0)
        private set

    /** Clicks outside the spotlight since the step began (the tooltip says where to click). */
    var nudges by mutableIntStateOf(0)
        private set

    /** The window's size in pixels, as the overlay last measured it (null before). */
    var window: PxRect? = null
        internal set

    private val _composerInserts = MutableSharedFlow<String>(extraBufferCapacity = 1)
    /** What "Type @BTC for me" puts in the open chat's box. Never sent. */
    val composerInserts: SharedFlow<String> = _composerInserts

    private var merged = true

    val active: Boolean get() = state?.active == true

    fun start(lesson: Lesson, mergedChats: Boolean = ChatListSettings.merged, now: Long = now()) {
        merged = mergedChats
        state = TourMachine.start(lesson, mergedChats, now)
        nudges = 0
        goToChatsRequest++
    }

    fun next(now: Long = now()) {
        val s = state ?: return
        val n = TourMachine.next(s, now)
        if (n.completed) FirstRunGuide.markLessonCompleted(n.lesson)
        nudges = 0
        state = n.takeIf { it.active }
    }

    /** From the last card: straight into the following lesson. */
    fun nextLesson() {
        val s = state ?: return
        next()
        val following = TourLessons.order.getOrNull(TourLessons.order.indexOf(s.lesson) + 1) ?: return
        start(following, merged)
    }

    fun switchTo(lesson: Lesson) = start(lesson, merged)

    fun restart(now: Long = now()) {
        val s = state ?: return
        state = TourMachine.restart(s, now)
        nudges = 0
        goToChatsRequest++
    }

    fun close() {
        state = null
        nudges = 0
    }

    fun nudge() { nudges++ }

    fun insertTicker() {
        _composerInserts.tryEmit(TourLessons.SAMPLE_TICKER)
    }

    /** Called by [TourLayer] a few times a second while a lesson runs; tests call it directly. */
    fun tick(now: Long = now()) {
        val s = state ?: return
        val n = TourMachine.update(s, visibleTargets(), now)
        if (n.index != s.index) nudges = 0
        if (n != s) state = n
    }

    fun visibleTargets(): Set<TourTarget> {
        val w = window
        val out = HashSet<TourTarget>()
        for (r in regs.values) {
            if (w == null) { if (!r.bounds.isEmpty) out += r.targets }
            else if (TourGeometry.isVisible(r.bounds, w)) out += r.targets
        }
        return out
    }

    /** The on-screen bounds of [target]; the most recently laid out wins. */
    fun bounds(target: TourTarget): PxRect? {
        val w = window
        return regs.values.filter { target in it.targets && (w == null || TourGeometry.isVisible(it.bounds, w)) }
            .maxByOrNull { it.stamp }?.bounds
    }

    /**
     * Esc leaves the tour (on the last card it is Done); Enter is Next on an information step
     * that is not a text field. Called from the window's key preview; false = not ours.
     */
    fun handleKey(e: KeyEvent): Boolean {
        val s = state ?: return false
        if (e.type != KeyEventType.KeyDown) return false
        return when (e.key) {
            Key.Escape -> { if (s.phase == TourPhase.FINISHED) next() else close(); true }
            Key.Enter, Key.NumPadEnter -> when {
                s.phase == TourPhase.FINISHED -> { next(); true }
                TourMachine.enterIsNext(s) -> { next(); true }
                else -> false
            }
            else -> false
        }
    }

    internal fun update(token: Any, targets: List<TourTarget>, bounds: PxRect) {
        val old = regs[token]
        if (old != null && old.bounds == bounds && old.targets == targets) return
        regs[token] = Registration(targets, bounds, ++stampCounter)
        if (state != null) registryVersion++
    }

    internal fun unregister(token: Any) {
        if (regs.remove(token) != null && state != null) registryVersion++
    }

    /** Tests only. */
    internal fun resetForTest() {
        regs.clear(); state = null; window = null; nudges = 0
    }

    private fun now() = System.nanoTime() / 1_000_000L
}

/**
 * Marks a control the tour can point at. Cheap: a layout callback that records the bounds;
 * nothing is drawn or intercepted here. Null targets are ignored (a control that is a target
 * only in some states — "+" is the Share lesson's control only in a 1:1 chat).
 */
fun Modifier.tourTarget(vararg targets: TourTarget?): Modifier = composed {
    val list = remember(*targets) { targets.filterNotNull() }
    if (list.isEmpty()) return@composed Modifier
    val token = remember { Any() }
    DisposableEffect(token) { onDispose { Tour.unregister(token) } }
    Modifier.onGloballyPositioned { c ->
        if (!c.isAttached) return@onGloballyPositioned
        val b = c.boundsInWindow()
        Tour.update(token, list, PxRect(b.left, b.top, b.right, b.bottom))
    }
}

/**
 * The coach mark over the whole window, placed LAST in the window's root box. While a step
 * shows: a dim scrim with an animated hole around the real control, a pulsing ring, and the
 * tooltip. Clicks inside the hole reach the control (nothing of the overlay covers the hole:
 * the scrim is drawn by a Canvas with no pointer input, and four blockers catch clicks around
 * it); a click elsewhere is answered with a nudge instead of doing something else.
 *
 * While the person is on the way to the next control (SEEKING) nothing is drawn and nothing
 * is blocked. [onGoToChats] returns the window to the chat list when a lesson (re)starts.
 */
@Composable
fun TourLayer(onGoToChats: () -> Unit, ticking: Boolean = true) {
    val req = Tour.goToChatsRequest
    LaunchedEffect(req) { if (req > 0) onGoToChats() }
    val running = Tour.state != null
    if (ticking) LaunchedEffect(running) {
        while (running && Tour.state != null) {
            Tour.tick()
            delay(150)
        }
    }
    val s = Tour.state ?: return
    @Suppress("UNUSED_VARIABLE") val v = Tour.registryVersion
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { c ->
            val b = c.boundsInWindow()
            origin = Offset(b.left, b.top)
            Tour.window = PxRect(b.left, b.top, b.right, b.bottom)
        },
    ) {
        val target = s.shownTarget
        val bounds = target?.let { Tour.bounds(it) }
        when {
            s.phase == TourPhase.SHOWING && bounds != null -> {
                val density = LocalDensity.current
                val local = bounds.offset(-origin.x, -origin.y)
                val win = Tour.window?.let { it.offset(-origin.x, -origin.y) }
                    ?: PxRect(0f, 0f, Float.MAX_VALUE, Float.MAX_VALUE)
                val hole = TourGeometry.spotlight(local, with(density) { 6.dp.toPx() }, win, s.step.shape)
                CoachMark(hole, s.step.shape, Tour.nudges, beside = s.step.beside) { TourTooltip(s, Tour.nudges) }
            }
            s.phase == TourPhase.FINISHED -> Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)).blockAll(),
                contentAlignment = Alignment.Center,
            ) { FinishCard(s) }
            s.phase == TourPhase.LOST || s.phase == TourPhase.NEEDS_CHAT -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter,
            ) { HelpCard(s) }
        }
    }
}

/** Catches every click (and the scroll wheel) on this area; a press nudges. */
private fun Modifier.blockAll(nudge: Boolean = false): Modifier = pointerInput(nudge) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent()
            if (nudge && e.type == PointerEventType.Press) Tour.nudge()
            e.changes.forEach { it.consume() }
        }
    }
}

/**
 * The drawing alone — scrim, hole, ring, blockers, tooltip — so the screenshot harness can
 * render it over a real pane. [hole] is in this composable's own pixels.
 */
@Composable
fun CoachMark(
    hole: PxRect,
    shape: SpotShape,
    nudge: Int,
    beside: Boolean = false,
    modifier: Modifier = Modifier,
    tooltip: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val still = MotionPreference.systemReducedMotion
    val animated by animateRectAsState(
        Rect(hole.left, hole.top, hole.right, hole.bottom),
        animationSpec = if (still) snap() else spring(dampingRatio = 0.8f, stiffness = 300f),
        label = "tourHole",
    )
    val pulse = rememberInfiniteTransition(label = "tourPulse")
    val p by pulse.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(1_400, easing = LinearEasing), RepeatMode.Restart),
        label = "tourPulseP",
    )
    val nudgePulse = remember { Animatable(0f) }
    LaunchedEffect(nudge) {
        if (nudge > 0 && !still) {
            nudgePulse.snapTo(1f)
            nudgePulse.animateTo(0f, tween(450))
        }
    }
    val corner = with(density) { if (shape == SpotShape.CIRCLE) 999.dp.toPx() else 12.dp.toPx() }
    val ring = Color.White
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val r = animated
            val cr = CornerRadius(minOf(corner, r.width / 2f, r.height / 2f))
            // The scrim with the hole left out (even-odd): the same pixels on every renderer,
            // software included, and nothing drawn over the control itself.
            val scrim = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(Offset.Zero, size))
                addRoundRect(RoundRect(r, cr))
            }
            drawPath(scrim, Color.Black.copy(alpha = 0.58f))
            drawRoundRect(ring, Offset(r.left, r.top), Size(r.width, r.height), cr, style = Stroke(2.dp.toPx()))
            if (!still) {
                val grow = (6.dp.toPx() + 8.dp.toPx() * nudgePulse.value) * p
                drawRoundRect(
                    ring.copy(alpha = (1f - p) * (0.7f + 0.3f * nudgePulse.value)),
                    Offset(r.left - grow, r.top - grow), Size(r.width + 2 * grow, r.height + 2 * grow),
                    CornerRadius(cr.x + grow), style = Stroke((2.5.dp + 2.dp * nudgePulse.value).toPx()),
                )
            }
        }
        // Four blockers around the hole (never over it): see TourGeometry.blockers.
        val shown = PxRect(animated.left, animated.top, animated.right, animated.bottom)
        Layout(content = {
            Box(Modifier.blockAll(nudge = true)); Box(Modifier.blockAll(nudge = true))
            Box(Modifier.blockAll(nudge = true)); Box(Modifier.blockAll(nudge = true))
        }, modifier = Modifier.fillMaxSize()) { ms, c ->
            val screen = PxRect(0f, 0f, c.maxWidth.toFloat(), c.maxHeight.toFloat())
            val all = TourGeometry.bands(shown, screen)
            val ps = ms.mapIndexed { i, m ->
                val r = all[i]
                m.measure(Constraints.fixed(r.width.coerceAtLeast(0f).roundToInt(), r.height.coerceAtLeast(0f).roundToInt()))
            }
            layout(c.maxWidth, c.maxHeight) { ps.forEachIndexed { i, pl -> pl.place(all[i].left.roundToInt(), all[i].top.roundToInt()) } }
        }
        TooltipLayout(hole = shown, beside = beside, shake = nudgePulse.value) { tooltip() }
    }
}

@Composable
private fun TooltipLayout(hole: PxRect, beside: Boolean, shake: Float, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    Layout(content = content, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        val screen = PxRect(0f, 0f, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val margin = 16.dp.toPx()
        val maxW = minOf((screen.width - 2 * margin).roundToInt(), 360.dp.roundToPx()).coerceAtLeast(0)
        val tip = measurables.firstOrNull()?.measure(Constraints(maxWidth = maxW))
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (tip != null) {
                val (x, y) = TourGeometry.tooltipPosition(
                    hole, tip.width.toFloat(), tip.height.toFloat(), screen, margin, with(density) { 18.dp.toPx() }, beside,
                )
                val dx = kotlin.math.sin(shake * 18f) * shake * 10.dp.toPx()
                tip.place((x + dx).roundToInt(), y.roundToInt())
            }
        }
    }
}

/** The step's sentence with each control name, filled from its own catalog string, in bold. */
internal fun stepString(step: TourStep): String {
    val args = step.argKeys.map { GuideText.bold(t(it)) }
    return if (args.isEmpty()) t(step.textKey) else t(step.textKey, *args.toTypedArray())
}

@Composable
private fun stepText(step: TourStep): AnnotatedString {
    val text = stepString(step)
    return buildAnnotatedString {
        for (span in GuideText.spans(text)) {
            if (span.bold) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = OshiTheme.brand)) { append(span.text) }
            else append(span.text)
        }
    }
}

@Composable
private fun TourCardSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .shadow(16.dp, shape)
            .clip(shape)
            .background(OshiTheme.surfaceElevated)
            .border(1.dp, OshiTheme.separator, shape),
    ) { content() }
}

/** The bubble next to the hole: counter, text, Exit, and Next / "Type @BTC for me". */
@Composable
fun TourTooltip(s: TourState, nudge: Int = 0) {
    val step = s.step
    val counter = t("desktop.guide.page_of", (s.index + 1).coerceAtMost(s.countable), s.countable)
    val plain = GuideText.plain(stepString(step))
    TourCardSurface(
        Modifier.widthIn(max = 360.dp).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = "$counter. $plain"
        },
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    t(TourLessons.titleKey(s.lesson)) + " · " + counter,
                    style = OshiTheme.typography.labelMedium,
                    color = OshiTheme.brand,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                GlyphButton(Glyph.CLOSE, t("desktop.tour.exit"), size = 26.dp, glyphSize = 11.dp) { Tour.close() }
            }
            Text(stepText(step), style = OshiTheme.typography.bodyMedium, color = Ink.strong, modifier = Modifier.padding(end = 8.dp))
            if (nudge > 0 && step.kind == StepKind.TAP) {
                Spacer(Modifier.height(4.dp))
                Text(t("desktop.tour.nudge"), style = OshiTheme.typography.bodySmall, color = Ink.soft)
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(end = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (TourMachine.enterIsNext(s)) t("desktop.tour.keys_next") else t("desktop.tour.keys_exit"),
                    fontSize = 11.sp,
                    color = Ink.soft,
                    modifier = Modifier.weight(1f),
                )
                if (step.insertTicker) {
                    TextButton(onClick = { Tour.insertTicker() }) {
                        Text(t("desktop.tour.insert", TourLessons.SAMPLE_TICKER), color = OshiTheme.brand)
                    }
                }
                if (step.kind == StepKind.INFO) PrimaryButton(t("desktop.guide.next")) { Tour.next() }
            }
        }
    }
}

/** The last card of a lesson, centred over a dimmed window. */
@Composable
fun FinishCard(s: TourState) {
    val hasNext = TourLessons.order.indexOf(s.lesson) < TourLessons.order.size - 1
    TourCardSurface(Modifier.padding(24.dp).widthIn(max = 400.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(OshiTheme.success.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.CHECK, OshiTheme.success, 28.dp) }
            Spacer(Modifier.height(12.dp))
            Text(
                t("desktop.tour.done_title"),
                style = OshiTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = Ink.strong,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(8.dp))
            Text(stepText(s.step), style = OshiTheme.typography.bodyMedium, color = Ink.strong, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            PrimaryButton(t("desktop.guide.done")) { Tour.next() }
            if (hasNext) TextButton(onClick = { Tour.nextLesson() }) { Text(t("desktop.tour.next_lesson"), color = OshiTheme.brand) }
        }
    }
}

/** "Can't find it?" / "This needs a chat": small, at the bottom, nothing blocked. */
@Composable
fun HelpCard(s: TourState) {
    val needsChat = s.phase == TourPhase.NEEDS_CHAT
    val msg = if (needsChat) t("desktop.tour.needs_chat") else t("desktop.tour.lost")
    TourCardSurface(Modifier.padding(16.dp).padding(bottom = 24.dp).widthIn(max = 420.dp)) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    msg, style = OshiTheme.typography.bodyMedium, color = Ink.strong,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                GlyphButton(Glyph.CLOSE, t("desktop.tour.exit"), size = 26.dp, glyphSize = 11.dp) { Tour.close() }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().padding(end = 8.dp), horizontalArrangement = Arrangement.End) {
                if (needsChat) PrimaryButton(t("desktop.guide.add.title")) { Tour.switchTo(Lesson.ADD_SOMEONE) }
                else PrimaryButton(t("desktop.tour.show_again")) { Tour.restart() }
            }
        }
    }
}

/**
 * "What do you want to learn?" — the five lessons, each with a tick once learned and a "Show
 * me" that closes this dialog and starts pointing. Opened by itself once on a new profile, and
 * from Settings › Help and the app menu ([FirstRunGuide]).
 */
@Composable
fun TourLessonPickerDialog(onDismiss: () -> Unit = { FirstRunGuide.dismiss() }) {
    val done = FirstRunGuide.completedLessons.value
    OshiAlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(min = 440.dp, max = 540.dp),
        title = {
            Column {
                Text(t("desktop.tour.pick_title"), style = OshiTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Ink.strong)
                Spacer(Modifier.height(4.dp))
                Text(t("desktop.tour.pick_sub"), style = OshiTheme.typography.bodyMedium, color = Ink.soft)
            }
        },
        text = { LessonList(done) { lesson -> onDismiss(); Tour.start(lesson) } },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(t("desktop.tour.later"), color = Ink.soft) }
        },
    )
}

@Composable
internal fun LessonList(done: Set<Lesson>, onShowMe: (Lesson) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (lesson in TourLessons.order) LessonRow(lesson, lesson in done) { onShowMe(lesson) }
    }
}

@Composable
private fun LessonRow(lesson: Lesson, learned: Boolean, onShowMe: () -> Unit) {
    val (src, hovered) = rememberRowInteraction()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (hovered.value) OshiTheme.textPrimary.copy(alpha = 0.05f) else Color.Transparent)
            .clickable(interactionSource = src, indication = null, onClick = onShowMe)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(OshiTheme.brand),
            contentAlignment = Alignment.Center,
        ) { ToolIcon(lessonGlyph(lesson), Color.White, 20.dp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t(TourLessons.titleKey(lesson)), style = OshiTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Ink.strong)
            Text(t(TourLessons.lineKey(lesson)), style = OshiTheme.typography.bodySmall, color = Ink.soft)
        }
        Spacer(Modifier.width(8.dp))
        if (learned) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics { contentDescription = t("desktop.tour.learned") }) {
                GlyphIcon(Glyph.CHECK, OshiTheme.success, 14.dp)
                Spacer(Modifier.width(4.dp))
                Text(t("desktop.tour.learned"), fontSize = 12.sp, color = OshiTheme.success)
            }
            Spacer(Modifier.width(8.dp))
        }
        Box(
            Modifier.clip(OshiTheme.pill).background(OshiTheme.brand.copy(alpha = 0.12f))
                .clickable(onClick = onShowMe).padding(horizontal = 14.dp, vertical = 6.dp),
        ) { Text(t("desktop.tour.show_me"), style = OshiTheme.typography.labelLarge, color = OshiTheme.brand) }
    }
}

private fun lessonGlyph(l: Lesson): ToolGlyph = when (l) {
    Lesson.ADD_SOMEONE -> ToolGlyph.PLUS
    Lesson.SHARE_CONTACT -> ToolGlyph.SEND
    Lesson.CREATE_GROUP -> ToolGlyph.PEOPLE
    Lesson.USE_AI -> ToolGlyph.SPARKLE
    Lesson.SEND_PRICE -> ToolGlyph.SIGNAL
}
