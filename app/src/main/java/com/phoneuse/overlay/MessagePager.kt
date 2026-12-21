package com.phoneuse.overlay

import android.view.MotionEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PuIcons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.tanh

/*
 * Hold-and-swipe on the cursor's card, shared by point mode's answer bubble and the run cursor's card.
 *
 * Touch and hold the card: a soft haptic, and round arrows fade in at its sides (dimmed where there is nothing further).
 * Still holding, slide sideways: the card follows the finger (rubber-banding where there is nothing more), and past a
 * quarter of its width the next or previous message slides in with a light tick; keep sliding to go on. A second finger
 * tapped beside the held one turns a page that way. Lift: the arrows go, the card springs back to rest. A quick
 * sideways swipe without the hold turns one page too; a short tap is the owner's (point mode: the next line).
 *
 * The gesture reads raw screen coordinates, so it is unaffected when the window under the finger moves or grows
 * mid-gesture (the run cursor's touch layer grows to cover the arrows while held). Dragging writes snapshot floats that
 * are read only in graphicsLayer / drawBehind: a drag never recomposes the card.
 */

/** Long enough to tell a hold from a tap, short enough to feel immediate. */
private const val HOLD_MS = 380L
/** A page turns once the finger has gone this share of the card's width... */
private const val TURN_SHARE = 0.25f
/** ...but never less than this. */
private const val MIN_TURN_DP = 44f
/** A release at least this fast (dp/s) turns a page even short of the distance, once per gesture. */
private const val FLICK_DP_PER_S = 650f

private val ARROW = 28.dp
private val ArrowInk = Color(0xD9111111)
private val ArrowLine = Color(0x33FFFFFF)
private val JoyrideBlue = Color(0xFF347AFF)
private val DotIdle = Color(0x66FFFFFF)

/** The card's hold-and-swipe state. The gesture writes it; the card reads it (also from another window). */
@Stable
class CardPager {
    /** A finger is on the card. */
    var touching by mutableStateOf(false)
        internal set
    /** The finger held still long enough: the arrows are out. */
    var held by mutableStateOf(false)
        internal set
    /** The run cursor's card shows [index] of its pages instead of its live line. Point mode does not use it. */
    var browsing by mutableStateOf(false)
    /** The page shown while [browsing]. */
    var index by mutableIntStateOf(0)
    /** Which way the last page turn went: +1 to a later message, -1 to an earlier one. */
    var turn by mutableIntStateOf(0)
    /** -1..1: how far the drag leans toward turning back (-) or forward (+). The arrow that way lights up. */
    var lean by mutableFloatStateOf(0f)
        internal set
    internal var finger by mutableFloatStateOf(0f)
    internal var settle by mutableFloatStateOf(0f)
    /** The card's width in px, for the page-turn distance. */
    internal var width = 0f

    /** Where the card sits now, px right of rest. Read it in a graphicsLayer, so following the finger never recomposes. */
    val offset: Float get() = finger + settle
}

/** The pure parts of paging, unit tested. */
object PagerMath {
    /** iOS's rubber band: pulling [offset] past an edge moves the card less and less, never beyond [dimension]. */
    fun rubberBand(offset: Float, dimension: Float, coefficient: Float = 0.55f): Float {
        if (dimension <= 0f || offset == 0f) return 0f
        val a = abs(offset)
        return sign(offset) * (1f - 1f / (a * coefficient / dimension + 1f)) * dimension
    }

    /** 1:1 near zero, easing off smoothly toward [cap] and never past it. An infinite cap changes nothing. */
    fun softCap(offset: Float, cap: Float): Float = if (cap.isInfinite() || cap <= 0f) offset else cap * tanh(offset / cap)

    /**
     * Where the card sits for a finger [dx] px from where it started: with it 1:1 when there is a page that way
     * ([canGo]), rubber-banded when there is not, and never further than [cap] (what the window has room for).
     */
    fun follow(dx: Float, width: Float, canGo: Boolean, cap: Float = Float.POSITIVE_INFINITY): Float =
        softCap(if (canGo) dx else rubberBand(dx, width.coerceAtLeast(1f)), cap)

    /** The way a drag of [dx] heads: dragging the card left brings a later page (+1), right an earlier one (-1). */
    fun heading(dx: Float): Int = when {
        dx < 0f -> 1
        dx > 0f -> -1
        else -> 0
    }

    /** The page turn a drag of [dx] asks for once it is at least [threshold] px long, else 0. */
    fun turnFor(dx: Float, threshold: Float): Int = if (abs(dx) >= threshold && threshold > 0f) heading(dx) else 0

    /** The page turn a release at [velocityX] px/s asks for when it is at least [minVelocity], else 0. */
    fun flick(velocityX: Float, minVelocity: Float): Int = if (abs(velocityX) >= minVelocity) heading(velocityX) else 0

    /** The distance a finger must go to turn a page on a card [width] px wide. */
    fun threshold(width: Float, density: Float): Float = maxOf(width * TURN_SHARE, MIN_TURN_DP * density)

    /** -1..1: how far a drag of [dx] has gone toward a turn; 0 when there is nothing that way. */
    fun lean(dx: Float, threshold: Float, canGo: Boolean): Float =
        if (!canGo || threshold <= 0f) 0f else (-dx / threshold).coerceIn(-1f, 1f)

    fun canGo(index: Int, count: Int, step: Int): Boolean = step != 0 && index + step in 0 until count

    /** The dots under the card: at most [max], a window around [index]. */
    fun dotWindow(index: Int, count: Int, max: Int = 9): IntRange {
        if (count <= 0) return IntRange.EMPTY
        val from = (index - max / 2).coerceIn(0, maxOf(0, count - max))
        return from until minOf(count, from + max)
    }
}

/**
 * The hold-and-swipe gesture, fed MotionEvents (see [rememberHoldToPage]). [canGo] says whether there is a page that
 * way (+1 later, -1 earlier); [onPage] turns it. [onTap] is a short tap; [onTouch] runs on every event; [onStart]
 * when a hold or a swipe begins, [onEnd] when it ends. [maxOffset] is how far the card may move with the finger.
 */
class HoldToPage internal constructor(
    private val pager: CardPager,
    private val scope: CoroutineScope,
    private val haptics: HapticFeedback,
    private val density: Float,
    private val slop: Float,
) {
    internal var canGo: (Int) -> Boolean = { false }
    internal var onPage: (Int) -> Unit = {}
    internal var onTap: () -> Unit = {}
    internal var onTouch: () -> Unit = {}
    internal var onStart: () -> Unit = {}
    internal var onEnd: () -> Unit = {}
    internal var maxOffset = Float.POSITIVE_INFINITY

    private enum class Mode { IDLE, PRESSED, HELD, SWIPING, IGNORED }

    private var mode = Mode.IDLE
    private var pointer = -1
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var anchor = 0f
    private var turns = 0
    private var holdJob: Job? = null
    private var settleJob: Job? = null
    private val velocity = VelocityTracker()

    /** For `Modifier.pointerInteropFilter`: takes every event of a gesture that starts here. */
    fun onTouchEvent(e: MotionEvent): Boolean {
        onTouch()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(e)
            MotionEvent.ACTION_MOVE -> move(e)
            MotionEvent.ACTION_POINTER_DOWN -> secondFinger(e)
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pointer) end(e, lifted = true)
            MotionEvent.ACTION_UP -> end(e, lifted = true)
            MotionEvent.ACTION_CANCEL -> end(e, lifted = false)
        }
        return true
    }

    private fun down(e: MotionEvent) {
        holdJob?.cancel()
        pointer = e.getPointerId(0)
        downX = e.rawX
        downY = e.rawY
        anchor = downX
        downAt = e.eventTime
        turns = 0
        velocity.resetTracking()
        velocity.addPosition(e.eventTime, Offset(e.rawX, e.rawY))
        mode = Mode.PRESSED
        pager.touching = true
        holdJob = scope.launch {
            delay(HOLD_MS)
            if (mode == Mode.PRESSED) hold()
        }
    }

    private fun hold() {
        mode = Mode.HELD
        pager.held = true
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onStart()
    }

    private fun move(e: MotionEvent) {
        val i = e.findPointerIndex(pointer)
        if (i < 0) return
        val x = e.getRawX(i)
        val y = e.getRawY(i)
        velocity.addPosition(e.eventTime, Offset(x, y))
        when (mode) {
            Mode.PRESSED -> {
                val dx = x - downX
                val dy = y - downY
                if (abs(dx) > slop && abs(dx) > abs(dy)) {
                    // A sideways swipe without the hold: the card follows it too, without the arrows.
                    holdJob?.cancel()
                    mode = Mode.SWIPING
                    anchor = downX + sign(dx) * slop
                    onStart()
                    drag(x)
                } else if (hypot(dx, dy) > slop) {
                    holdJob?.cancel()
                    mode = Mode.IGNORED
                }
            }
            Mode.HELD, Mode.SWIPING -> drag(x)
            else -> Unit
        }
    }

    private fun drag(x: Float) {
        val threshold = PagerMath.threshold(pager.width, density)
        var dx = x - anchor
        val step = PagerMath.turnFor(dx, threshold)
        if (step != 0 && canGo(step)) {
            turnPage(step)
            anchor = x
            dx = 0f
        }
        val way = PagerMath.heading(dx)
        val open = way != 0 && canGo(way)
        pager.finger = PagerMath.follow(dx, pager.width, open, maxOffset)
        pager.lean = PagerMath.lean(dx, threshold, open)
    }

    /** A second finger tapped beside the held one turns a page that way (the arrows sit there). */
    private fun secondFinger(e: MotionEvent) {
        if (mode != Mode.HELD && mode != Mode.SWIPING) return
        val held = e.findPointerIndex(pointer)
        if (held < 0 || e.actionIndex == held) return
        val step = if (e.getRawX(e.actionIndex) < e.getRawX(held)) -1 else 1
        if (canGo(step)) {
            turnPage(step)
            anchor = e.getRawX(held)
        }
    }

    private fun end(e: MotionEvent, lifted: Boolean) {
        holdJob?.cancel()
        val was = mode
        mode = Mode.IDLE
        pointer = -1
        pager.touching = false
        when (was) {
            Mode.PRESSED -> if (lifted && e.eventTime - downAt < HOLD_MS) onTap()
            Mode.HELD, Mode.SWIPING -> {
                if (lifted && turns == 0 && abs(pager.finger) > slop / 2) {
                    // A quick swipe that did not go the distance still turns one page.
                    val step = PagerMath.flick(velocity.calculateVelocity().x, FLICK_DP_PER_S * density)
                    if (step != 0 && step == PagerMath.heading(pager.finger) && canGo(step)) turnPage(step)
                }
                pager.held = false
                pager.lean = 0f
                springBack(Motion.Card)
                onEnd()
            }
            else -> Unit
        }
    }

    private fun turnPage(step: Int) {
        turns++
        pager.turn = step
        onPage(step)
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        // The card carries on from where the finger had it, then settles: no jump when the anchor resets.
        springBack(Motion.Page)
        pager.lean = 0f
    }

    /** Moves the whole offset into the settling spring (finger at 0) and lets it come to rest. */
    private fun springBack(spec: androidx.compose.animation.core.AnimationSpec<Float>) {
        val from = pager.offset
        pager.finger = 0f
        pager.settle = from
        settleJob?.cancel()
        settleJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            animate(from, 0f, animationSpec = spec) { value, _ -> pager.settle = value }
        }
    }
}

/**
 * The gesture for [pager], kept across recompositions with its callbacks up to date. Give its [HoldToPage.onTouchEvent]
 * to `Modifier.pointerInteropFilter` on the card (point mode) or on the touch layer over it (run cursor).
 */
@Composable
fun rememberHoldToPage(
    pager: CardPager,
    canGo: (Int) -> Boolean,
    onPage: (Int) -> Unit,
    onTap: () -> Unit = {},
    onTouch: () -> Unit = {},
    onStart: () -> Unit = {},
    onEnd: () -> Unit = {},
    maxOffset: Float = Float.POSITIVE_INFINITY,
): HoldToPage {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density
    val slop = LocalViewConfiguration.current.touchSlop
    val gesture = remember(pager) { HoldToPage(pager, scope, haptics, density, slop) }
    SideEffect {
        gesture.canGo = canGo
        gesture.onPage = onPage
        gesture.onTap = onTap
        gesture.onTouch = onTouch
        gesture.onStart = onStart
        gesture.onEnd = onEnd
        gesture.maxOffset = maxOffset
    }
    return gesture
}

/**
 * A card that pages: [face] is what it shows, [contentKey] which message that is (a new key slides in from the side
 * [turn] gives for the change: +1 from the right, -1 from the left, 0 a cross-fade; the same key just updates, e.g.
 * while typing). With a [pager], it follows the finger and shows the arrows while held ([arrowOutset]: how far
 * beyond the card's edge an arrow's centre sits). Dots for [index] of [count] show under it when [showDots]; with
 * [dotsInLayout] false they are drawn below the card without adding to its size (the run cursor's card is placed by
 * its size). [footer] goes between the card and the dots.
 */
@Composable
fun <T> PagedCard(
    face: T,
    contentKey: (T) -> Any?,
    turn: (from: T, to: T) -> Int,
    pager: CardPager?,
    count: Int,
    index: Int,
    modifier: Modifier = Modifier,
    showDots: Boolean = count > 1,
    dotsInLayout: Boolean = true,
    arrowOutset: Dp = 0.dp,
    dotColor: (Int) -> Color = { DotIdle },
    footer: @Composable () -> Unit = {},
    content: @Composable (T) -> Unit,
) {
    Column(modifier) {
        Box {
            Box(
                Modifier
                    .onSizeChanged { if (pager != null) pager.width = it.width.toFloat() }
                    .graphicsLayer { translationX = pager?.offset ?: 0f },
            ) {
                AnimatedContent(
                    targetState = face,
                    transitionSpec = {
                        val dir = turn(initialState, targetState)
                        val slide = Motion.page(IntOffset.VisibilityThreshold)
                        val change = if (dir == 0) {
                            (fadeIn(Motion.fade()) + scaleIn(Motion.card(), initialScale = 0.96f)) togetherWith
                                fadeOut(Motion.fadeOut())
                        } else {
                            (slideInHorizontally(slide) { w -> dir * w / 3 } + fadeIn(Motion.fade())) togetherWith
                                (slideOutHorizontally(slide) { w -> -dir * w / 3 } + fadeOut(Motion.fadeOut()))
                        }
                        // Not clipped: the card's shadow stays whole while it changes size.
                        change using SizeTransform(clip = false) { _, _ -> Motion.card(IntSize.VisibilityThreshold) }
                    },
                    contentKey = contentKey,
                    label = "card",
                ) { f -> content(f) }
            }
            if (pager != null) Arrows(pager, count, index, arrowOutset)
            if (showDots && !dotsInLayout) {
                Box(Modifier.matchParentSize()) {
                    Dots(
                        index, count, dotColor,
                        Modifier.align(Alignment.BottomStart).offset { IntOffset(10.dp.roundToPx(), 13.dp.roundToPx()) },
                    )
                }
            }
        }
        footer()
        if (showDots && dotsInLayout) Dots(index, count, dotColor, Modifier.padding(start = 10.dp, top = 5.dp))
    }
}

/** The round arrows at the card's sides while it is held; over the card's box without adding to its size. */
@Composable
private fun BoxScope.Arrows(pager: CardPager, count: Int, index: Int, outset: Dp) {
    val shown = animateFloatAsState(if (pager.held) 1f else 0f, Motion.Soft, label = "arrows")
    if (!pager.held && shown.value <= 0.01f) return
    Box(Modifier.matchParentSize()) {
        Arrow(PuIcons.ChevronLeft, side = -1, enabled = index > 0, shown, pager, outset)
        Arrow(PuIcons.ChevronRight, side = 1, enabled = index < count - 1, shown, pager, outset)
    }
}

@Composable
private fun BoxScope.Arrow(icon: ImageVector, side: Int, enabled: Boolean, shown: State<Float>, pager: CardPager, outset: Dp) {
    val shift = outset + ARROW / 2
    Box(
        Modifier
            .align(if (side < 0) Alignment.CenterStart else Alignment.CenterEnd)
            .offset(x = if (side < 0) -shift else shift)
            .size(ARROW)
            .graphicsLayer {
                val s = shown.value
                val armed = if (enabled) (pager.lean * side).coerceIn(0f, 1f) else 0f
                alpha = s.coerceIn(0f, 1f) * if (enabled) 1f else 0.35f
                val k = (0.6f + 0.4f * s) * (1f + 0.14f * armed)
                scaleX = k
                scaleY = k
            }
            .drawBehind {
                val armed = if (enabled) (pager.lean * side).coerceIn(0f, 1f) else 0f
                drawCircle(lerp(ArrowInk, JoyrideBlue, armed))
                drawCircle(ArrowLine, style = Stroke(1.dp.toPx()))
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

/** Where in the list the card is: a dot per message (at most nine), the current one a wider white pill. */
@Composable
private fun Dots(index: Int, count: Int, color: (Int) -> Color, modifier: Modifier) {
    val window = PagerMath.dotWindow(index, count)
    if (window.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in window) {
            key(i) {
                val current = i == index
                // The outermost dots are small when the list goes on past them.
                val edge = (i == window.first && window.first > 0) || (i == window.last && window.last < count - 1)
                val w by animateDpAsState(
                    when {
                        current -> 14.dp
                        edge -> 3.dp
                        else -> 5.dp
                    },
                    Motion.soft(Dp.VisibilityThreshold),
                    label = "dotWidth",
                )
                val c by animateColorAsState(if (current) Color.White else color(i), Motion.fade(), label = "dotColor")
                Box(Modifier.size(w, if (edge && !current) 3.dp else 5.dp).clip(CircleShape).background(c))
            }
        }
    }
}

/**
 * The run cursor's card is drawn in a window that never takes touches; this transparent layer, laid over the card,
 * takes them for [gesture]. [onStep] pages for accessibility services (earlier / later).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CardTouchLayer(gesture: HoldToPage, onStep: (Int) -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .semantics {
                contentDescription = tr(
                    "What I said. Touch and hold, then slide sideways to read the other messages.",
                    "제가 한 말. 길게 누른 채 옆으로 밀면 다른 말을 볼 수 있어요.",
                )
                customActions = listOf(
                    CustomAccessibilityAction(tr("Earlier message", "이전 말")) { onStep(-1); true },
                    CustomAccessibilityAction(tr("Later message", "다음 말")) { onStep(1); true },
                )
            }
            .pointerInteropFilter(onTouchEvent = gesture::onTouchEvent),
    )
}
