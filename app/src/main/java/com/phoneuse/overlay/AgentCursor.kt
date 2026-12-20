package com.phoneuse.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.CursorBubble
import com.phoneuse.ui.theme.EYE_CURSOR_TIP
import com.phoneuse.ui.theme.EyeCursor
import com.phoneuse.ui.theme.EyeMood
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Where the agent's cursor points, in screen pixels, and the few words it carries ("Tap Search"). */
data class CursorState(val x: Int, val y: Int, val label: String)

/** How long the cursor takes to glide to its next target: long enough to follow, short enough not to slow a run. */
const val CURSOR_GLIDE_MS = 220

private const val LABEL_MS = 1400L
private const val FLY_IN_MS = 620
/** After this long with no new target the cursor looks like it is thinking. */
private const val THINK_AFTER_MS = 1200L

/** The cursor's box on screen (its tip sits at [EYE_CURSOR_TIP] of it). */
val CURSOR_SIZE = 52.dp

/** Where the pill sits on screen, so a touch window can be laid over it (long-press for history). */
data class BubbleBox(val x: Int, val y: Int, val width: Int, val height: Int)

/**
 * The agent's hand on screen: DoThis bot's cursor with eyes, after Joyride's. It flies in when the run starts, glides
 * between targets with its eyes looking where it is going, focuses before a touch and squashes on it, and thinks while
 * the model works. Beside it a dark pill says what it is doing or what it has to tell the person ([say], typed out).
 * Drawn on the border layer, which never takes touches and is hidden for screenshots, so the model never sees it.
 */
@Composable
fun AgentCursor(
    cursor: CursorState?,
    showLabel: Boolean = true,
    phase: AgentPhase = AgentPhase.ACTING,
    say: Speech? = null,
    onBubble: (BubbleBox?) -> Unit = {},
) {
    if (cursor == null && phase == AgentPhase.IDLE) {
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
        var mood by remember { mutableStateOf(EyeMood.WOW) }
        var look by remember { mutableStateOf(Offset.Zero) }
        LaunchedEffect(Unit) {
            // The entrance: a swoop up from below with a little overshoot, eyes wide, then settling.
            entrance.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow))
        }
        LaunchedEffect(target) {
            val start = currentPos(from, to, flight.value)
            val dx = target.x - start.x
            val dy = target.y - start.y
            val dist = hypot(dx, dy)
            if (dist > 4f) {
                look = Offset(dx / dist, dy / dist)
                mood = EyeMood.FOCUS
                from = start
                to = target
                flight.snapTo(0f)
                flight.animateTo(1f, tween(CURSOR_GLIDE_MS, easing = FastOutSlowInEasing))
            } else {
                to = target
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
        val e = entrance.value
        val tip = curve(from ?: to, to, flight.value) + Offset(0f, (1f - e) * h * 0.35f)
        EyeCursor(
            shownMood,
            Modifier
                .size(CURSOR_SIZE)
                .offset { IntOffset((tip.x - sizePx * EYE_CURSOR_TIP).roundToInt(), (tip.y - sizePx * EYE_CURSOR_TIP).roundToInt()) }
                .graphicsLayer {
                    val s = 0.55f + 0.45f * e
                    scaleX = s
                    scaleY = s
                    alpha = e.coerceIn(0f, 1f)
                },
            look = look,
            press = press.value,
            glow = true,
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
        val words = when {
            say != null -> say.typed
            greeting -> tr("Let's go!", "가볼게요!")
            labelFresh -> cursor?.label.orEmpty()
            else -> ""
        }
        val visible = showLabel && words.isNotBlank()
        val fade by animateFloatAsState(if (visible) 1f else 0f, tween(160), label = "pill")
        if (fade <= 0.01f) {
            androidx.compose.runtime.SideEffect { onBubble(null) }
            return@BoxWithConstraints
        }
        var pill by remember { mutableStateOf(IntSize.Zero) }
        val gap = with(density) { 6.dp.toPx() }
        // Level with the eyes, on whichever side has room.
        val eyesY = tip.y + sizePx * (10f / 28f - EYE_CURSOR_TIP) * 1.6f
        val rightX = tip.x + sizePx * (1f - EYE_CURSOR_TIP) + gap
        val onLeft = rightX + pill.width > w - gap
        val px = (if (onLeft) tip.x - sizePx * EYE_CURSOR_TIP - gap - pill.width else rightX).coerceIn(gap, (w - pill.width - gap).coerceAtLeast(gap))
        val py = (eyesY - pill.height / 2f).coerceIn(gap, (h - pill.height - gap).coerceAtLeast(gap))
        Box(
            Modifier
                .offset { IntOffset(px.roundToInt(), py.roundToInt()) }
                .onSizeChanged { pill = it }
                .alpha(fade)
                .graphicsLayer {
                    val s = 0.9f + 0.1f * fade
                    scaleX = s
                    scaleY = s
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (onLeft) 1f else 0f, 0.5f)
                },
        ) {
            CursorBubble(words, Modifier.widthIn(max = with(density) { (w * 0.62f).toDp() }), maxLines = if (phase == AgentPhase.WAITING_USER) 6 else 3)
        }
        val box = if (say != null && pill != IntSize.Zero) BubbleBox(px.roundToInt(), py.roundToInt(), pill.width, pill.height) else null
        androidx.compose.runtime.SideEffect { onBubble(box) }
    }
}

/** A gentle arc from [a] to [b]: the control point sits off the straight line, so moves swoop instead of slide. */
private fun curve(a: Offset, b: Offset, f: Float): Offset {
    val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
    val dx = b.x - a.x
    val dy = b.y - a.y
    val ctrl = mid + Offset(-dy * 0.25f, dx * 0.25f)
    val u = 1f - f
    return Offset(u * u * a.x + 2 * u * f * ctrl.x + f * f * b.x, u * u * a.y + 2 * u * f * ctrl.y + f * f * b.y)
}

private fun currentPos(from: Offset?, to: Offset, f: Float): Offset = if (from == null || f >= 1f) to else curve(from, to, f)
