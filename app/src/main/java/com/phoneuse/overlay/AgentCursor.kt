package com.phoneuse.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.BubbleInk
import com.phoneuse.ui.theme.CursorBubble
import com.phoneuse.ui.theme.Reveal
import com.phoneuse.ui.theme.Motion
import com.phoneuse.agent.TouchStroke
import com.phoneuse.ui.theme.EYE_CURSOR_TIP
import com.phoneuse.ui.theme.EyeCursor
import com.phoneuse.ui.theme.EyeMood
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Where the agent's cursor points, in screen pixels, and the few words it carries ("Tap Search"). */
/**
 * [held]: the person is dragging the cursor, so it follows the finger at once instead of gliding. [track]: a stroke
 * the agent's finger makes now (a scroll, a drawing); the cursor goes along it as fast as the finger does.
 */
data class CursorState(val x: Int, val y: Int, val label: String, val held: Boolean = false, val track: TouchStroke? = null)

/** How long the cursor takes to glide to its next target: long enough to follow, short enough not to slow a run. */
const val CURSOR_GLIDE_MS = 220

private const val LABEL_MS = 1400L
private const val FLY_IN_MS = 620
/** After this long with no new target the cursor looks like it is thinking. */
private const val THINK_AFTER_MS = 1200L

/** The cursor's box on screen (its tip sits at [EYE_CURSOR_TIP] of it). */
val CURSOR_SIZE = 52.dp

/** Where the pill sits on screen, so a touch window can be laid over it (hold it to page through what was said). */
data class BubbleBox(val x: Int, val y: Int, val width: Int, val height: Int)

/** What the cursor's card shows: [key] names the message (a new one slides in), [page] is its place when paging. */
private data class CardFace(
    val key: Long,
    val text: String,
    val lines: Int,
    val mine: Boolean = false,
    val page: Int = -1,
    /** The card types [text] in (see CursorBubble's reveal); false shows it at once. */
    val reveal: Boolean = false,
)

/** Keys for faces that are not a spoken line: the action label, and pages while the card is held ([page] added). */
private const val LABEL_KEY = -1L
private const val PAGE_KEY = Long.MIN_VALUE / 2

/**
 * The agent's hand on screen: DoThis bot's cursor with eyes, after Joyride's. It flies in when the run starts, glides
 * between targets with its eyes looking where it is going, focuses before a touch and squashes on it, and thinks while
 * the model works. Beside it a dark card says what it is doing or what it has to tell the person ([say], typed out).
 * Held (through the touch layer over it, see [OverlayManager]), the card pages through [pages] with [pager].
 * Drawn on the border layer, which never takes touches and is hidden for screenshots, so the model never sees it.
 */
@Composable
fun AgentCursor(
    cursor: CursorState?,
    showLabel: Boolean = true,
    /** A screenshot is being taken: the card is gone at once (no fade, which read as a glitch) and back right after. */
    capturing: Boolean = false,
    phase: AgentPhase = AgentPhase.ACTING,
    say: Speech? = null,
    pager: CardPager? = null,
    pages: List<String> = emptyList(),
    onBubble: (BubbleBox?) -> Unit = {},
    /** What the cursor points at (the outlined thing), in screen pixels: the card keeps off it where it can. */
    avoid: com.phoneuse.screen.Bounds? = null,
    /** The reply bar or folded dock, in screen pixels: a card under it cannot be read, so that comes first. */
    keepClear: com.phoneuse.screen.Bounds? = null,
) {
    val browsing = pager != null && pager.browsing && pages.isNotEmpty()
    // Before any touch and after the run it still shows while it has something to say (the final reply, a question).
    if (cursor == null && phase == AgentPhase.IDLE && say == null && !browsing) {
        androidx.compose.runtime.SideEffect { onBubble(null) }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        // Before its first touch it waits in the middle of the screen, a little right, like Joyride's greeting.
        val rest = Offset(w * 0.34f, h * 0.42f)
        val target = cursor?.let { Offset(it.x.toFloat(), it.y.toFloat()) } ?: rest
        var from by remember { mutableStateOf<Offset?>(null) }
        var to by remember { mutableStateOf(target) }
        val flight = remember { Animatable(1f) }
        val entrance = remember { Animatable(0f) }
        val press = remember { Animatable(0f) }
        var track by remember { mutableStateOf<TouchStroke?>(null) }
        val along = remember { Animatable(0f) }
        var mood by remember { mutableStateOf(EyeMood.WOW) }
        var look by remember { mutableStateOf(Offset.Zero) }
        LaunchedEffect(Unit) {
            // The entrance: a swoop up from below with a little overshoot, eyes wide, then settling.
            entrance.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow))
        }
        LaunchedEffect(target, cursor?.held, cursor?.track) {
            if (cursor?.held == true) {
                // Under the person's finger: no glide, no touch squash; the eyes stay on what is under the tip.
                from = null
                to = target
                flight.snapTo(1f)
                track = null
                look = Offset.Zero
                mood = EyeMood.FOCUS
                return@LaunchedEffect
            }
            cursor?.track?.let { stroke ->
                // The finger is down and moves: so does the cursor, squashed, and it lets go at the end.
                along.snapTo(0f)
                track = stroke
                from = null
                to = target
                flight.snapTo(1f)
                mood = EyeMood.FOCUS
                launch { press.animateTo(1f, tween(90)) }
                along.animateTo(1f, tween(stroke.ms.toInt(), easing = LinearEasing))
                track = null
                press.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium))
                mood = EyeMood.IDLE
                delay(THINK_AFTER_MS)
                mood = EyeMood.THINK
                return@LaunchedEffect
            }
            val start = track?.point(along.value) ?: currentPos(from, to, flight.value)
            val dx = target.x - start.x
            val dy = target.y - start.y
            val dist = hypot(dx, dy)
            if (dist > 4f) {
                look = Offset(dx / dist, dy / dist)
                mood = EyeMood.FOCUS
                from = start
                to = target
                flight.snapTo(0f)
                track = null
                flight.animateTo(1f, tween(CURSOR_GLIDE_MS, easing = FastOutSlowInEasing))
            } else {
                to = target
                track = null
            }
            look = Offset.Zero
            if (cursor != null) {
                // The touch: a quick squash and rebound at the tip.
                press.animateTo(1f, tween(90))
                press.animateTo(0f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium))
                mood = EyeMood.IDLE
            } else {
                delay(FLY_IN_MS.toLong())
                mood = EyeMood.IDLE
            }
            delay(THINK_AFTER_MS)
            mood = EyeMood.THINK
        }
        val shownMood = when {
            phase == AgentPhase.WAITING_USER -> EyeMood.ASK
            say?.mood != null -> say.mood
            else -> mood
        }
        val sizePx = with(density) { CURSOR_SIZE.toPx() }
        // Where the tip is at this moment. Read while placing and drawing only: a glide composes nothing again.
        val tipNow = { (track?.point(along.value) ?: curve(from ?: to, to, flight.value)) + Offset(0f, (1f - entrance.value) * h * 0.35f) }
        EyeCursor(
            shownMood,
            Modifier
                .size(CURSOR_SIZE)
                .graphicsLayer {
                    val e = entrance.value
                    val tip = tipNow()
                    translationX = tip.x - sizePx * EYE_CURSOR_TIP
                    translationY = tip.y - sizePx * EYE_CURSOR_TIP
                    val s = 0.55f + 0.45f * e
                    scaleX = s
                    scaleY = s
                    alpha = e.coerceIn(0f, 1f)
                },
            look = look,
            press = { press.value },
            glow = true,
            calm = true,
        )
        // What the pill says: the agent's own words while it talks, else the action label for a moment.
        var labelFresh by remember { mutableStateOf(true) }
        LaunchedEffect(cursor) {
            labelFresh = true
            delay(LABEL_MS)
            labelFresh = false
        }
        // Only at the very start: later, a cursor that has not moved yet (a replay, a link) stays quiet.
        val greeting = cursor == null && say == null && labelFresh
        val face = when {
            // Held: the page the finger is on. A page holds about five lines.
            browsing -> {
                val i = (pager?.index ?: 0).coerceIn(0, pages.lastIndex)
                CardFace(PAGE_KEY + i, pages[i], lines = 5, page = i)
            }
            say != null -> CardFace(
                say.key, say.full,
                lines = when {
                    say.kept || phase == AgentPhase.WAITING_USER -> 6
                    say.whole -> 5
                    else -> 3
                },
                mine = say.mine,
                reveal = say.reveal,
            )
            greeting -> CardFace(LABEL_KEY, tr("Let's Do this!", "가볼게요!"), lines = 3)
            labelFresh -> CardFace(LABEL_KEY, cursor?.label.orEmpty(), lines = 3)
            else -> CardFace(LABEL_KEY, "", lines = 3)
        }
        val visible = showLabel && face.text.isNotBlank()
        // While it fades out, the card keeps its last words rather than going blank.
        val lastFace = remember { arrayOf(face) }
        if (visible) lastFace[0] = face
        val drawn = if (visible) face else lastFace[0]
        // The card's entrance and exit: a spring from 92% with a fade, from the cursor's side.
        val appear = animateFloatAsState(if (visible) 1f else 0f, Motion.Card, label = "pill")
        val gone by remember { derivedStateOf { appear.value <= 0.01f } }
        // Touchable only while it speaks (or is being read): action labels come and go with the agent's own touches.
        val readable = say != null || browsing
        if (gone) {
            androidx.compose.runtime.SideEffect { onBubble(null) }
            return@BoxWithConstraints
        }
        var pill by remember { mutableStateOf(IntSize.Zero) }
        val gap = with(density) { 6.dp.toPx() }
        // Held, the card eases in from the screen's edges far enough for its arrows to show beside it.
        val roomWanted = if (pager?.held == true) with(density) { (CARD_ARROW_OUTSET + CARD_ARROW).toPx() } else 0f
        val arrowRoom = animateFloatAsState(roomWanted, Motion.Soft, label = "arrowRoom")
        // Level with the eyes, on whichever side has room. A card too wide for either side goes under the cursor (over
        // it near the bottom of the screen): pushed in from the edge, it used to sit on top of the cursor.
        fun fits(s: CardSide, tip: Offset): Boolean {
            val left = tip.x - sizePx * EYE_CURSOR_TIP
            val top = tip.y - sizePx * EYE_CURSOR_TIP
            return when (s) {
                CardSide.RIGHT -> left + sizePx + gap + pill.width <= w - gap
                CardSide.LEFT -> left - gap - pill.width >= gap
                CardSide.BELOW -> top + sizePx + gap + pill.height <= h - gap
                CardSide.ABOVE -> top - gap - pill.height >= gap
            }
        }
        fun at(s: CardSide, tip: Offset, room: Float): Offset {
            val left = tip.x - sizePx * EYE_CURSOR_TIP
            val top = tip.y - sizePx * EYE_CURSOR_TIP
            val eyesY = tip.y + sizePx * (10f / 28f - EYE_CURSOR_TIP) * 1.6f
            val rawX = when (s) {
                CardSide.RIGHT -> left + sizePx + gap
                CardSide.LEFT -> left - gap - pill.width
                else -> left + sizePx / 2f - pill.width / 2f
            }
            val rawY = when (s) {
                CardSide.BELOW -> top + sizePx + gap
                CardSide.ABOVE -> top - gap - pill.height
                else -> eyesY - pill.height / 2f
            }
            val edge = gap + room
            return Offset(
                rawX.coerceIn(edge, (w - pill.width - edge).coerceAtLeast(edge)),
                rawY.coerceIn(gap, (h - pill.height - gap).coerceAtLeast(gap)),
            )
        }
        // Pointing at something: the first side that fits and leaves it in view. Once the outline goes (the person
        // scrolled or moved on), the card keeps clear of where it was instead of jumping onto it, until the cursor moves.
        val keptAvoid = remember(to) { arrayOfNulls<com.phoneuse.screen.Bounds>(1) }
        if (avoid != null) keptAvoid[0] = avoid
        val outline = avoid ?: keptAvoid[0]
        // The side is picked for where the cursor is going, so the card never swaps sides on the way. In order: clear of
        // both the outline and the reply bar; then of the bar alone (under it, the card cannot be read at all); then the
        // first side that fits (right, left, below, above).
        val side by remember(outline, keepClear, w, h, sizePx) {
            derivedStateOf {
                fun clearOf(s: CardSide, a: com.phoneuse.screen.Bounds?) = a == null || at(s, to, 0f).let { o ->
                    o.x >= a.right || o.x + pill.width <= a.left || o.y >= a.bottom || o.y + pill.height <= a.top
                }
                CardSide.entries.firstOrNull { fits(it, to) && clearOf(it, outline) && clearOf(it, keepClear) }
                    ?: CardSide.entries.firstOrNull { fits(it, to) && clearOf(it, keepClear) }
                    ?: CardSide.entries.firstOrNull { fits(it, to) }
                    ?: CardSide.ABOVE
            }
        }
        val maxWidth = with(density) { (w * 0.68f).toDp() }
        Box(
            Modifier
                .offset { at(side, tipNow(), arrowRoom.value).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
                .onSizeChanged { pill = it }
                .graphicsLayer {
                    val a = appear.value
                    alpha = if (capturing) 0f else a.coerceIn(0f, 1f)
                    val s = 0.92f + 0.08f * a
                    scaleX = s
                    scaleY = s
                    transformOrigin = when (side) {
                        CardSide.RIGHT -> androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                        CardSide.LEFT -> androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
                        CardSide.BELOW -> androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                        CardSide.ABOVE -> androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                    }
                },
        ) {
            PagedCard(
                face = drawn,
                contentKey = { it.key },
                turn = { from, to ->
                    when {
                        // Paging: from the side the finger brought it.
                        from.page >= 0 && to.page >= 0 -> (to.page - from.page).coerceIn(-1, 1)
                        // A new line (or the next page of the reply) comes in from the right.
                        from.page < 0 && to.page < 0 && to.key != LABEL_KEY -> 1
                        else -> 0
                    }
                },
                pager = pager,
                count = pages.size,
                index = if (browsing) drawn.page else pages.lastIndex,
                showDots = browsing && pages.size > 1,
                dotsInLayout = false,
                arrowOutset = CARD_ARROW_OUTSET,
            ) { f ->
                CursorBubble(
                    f.text.ifEmpty { " " },
                    Modifier.widthIn(max = maxWidth),
                    maxLines = f.lines,
                    container = if (f.mine) JoyrideBlue else BubbleInk,
                    animateSize = true,
                    reveal = if (f.reveal) Reveal(f.key) else null,
                )
            }
        }
        // The touch layer goes straight to where the card will rest, instead of moving its window along on every frame.
        val latestOnBubble by rememberUpdatedState(onBubble)
        LaunchedEffect(readable, roomWanted, w, h) {
            snapshotFlow {
                if (!readable || pill == IntSize.Zero) null
                else at(side, to, roomWanted).let { BubbleBox(it.x.roundToInt(), it.y.roundToInt(), pill.width, pill.height) }
            }.collect { latestOnBubble(it) }
        }
    }
}

private val JoyrideBlue = androidx.compose.ui.graphics.Color(0xFF347AFF)

/** Where the card sits around the cursor. */
private enum class CardSide { RIGHT, LEFT, BELOW, ABOVE }

/** The held card's arrows: this far beyond its edge, and this wide (see [PagedCard]). */
private val CARD_ARROW_OUTSET = 4.dp
private val CARD_ARROW = 28.dp

/** A gentle arc from [a] to [b]: the control point sits off the straight line, so moves swoop instead of slide. */
private fun curve(a: Offset, b: Offset, f: Float): Offset {
    val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
    val dx = b.x - a.x
    val dy = b.y - a.y
    val ctrl = mid + Offset(-dy * 0.25f, dx * 0.25f)
    val u = 1f - f
    return Offset(u * u * a.x + 2 * u * f * ctrl.x + f * f * b.x, u * u * a.y + 2 * u * f * ctrl.y + f * f * b.y)
}

private fun TouchStroke.point(f: Float): Offset = at(f).let { (x, y) -> Offset(x, y) }

private fun currentPos(from: Offset?, to: Offset, f: Float): Offset = if (from == null || f >= 1f) to else curve(from, to, f)
