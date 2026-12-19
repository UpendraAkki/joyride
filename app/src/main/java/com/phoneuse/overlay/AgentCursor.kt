package com.phoneuse.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.ui.theme.ToonInk
import com.phoneuse.ui.theme.ToonLilac
import com.phoneuse.ui.theme.ToonOrange
import com.phoneuse.ui.theme.ToonPink
import com.phoneuse.ui.theme.ToonSun
import com.phoneuse.ui.theme.peekyPointer
import com.phoneuse.ui.theme.tapPop
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where the agent's cursor points, in screen pixels, and the few words it carries ("Tap Search"). */
data class CursorState(val x: Int, val y: Int, val label: String)

/** How long the cursor takes to glide to its next target: long enough to follow, short enough not to slow a run. */
const val CURSOR_GLIDE_MS = 220

/** The first entrance: the cursor flies in from below the screen. */
private const val FLY_IN_MS = 620

private const val LABEL_MS = 1100L

private val TRAIL = listOf(ToonSun, ToonOrange, ToonPink, ToonLilac)

/**
 * The agent's hand on screen: DoThis bot's cursor character. When a run starts it flies in from the bottom with
 * whoosh trails and a wobble, lands with a squash, and taps each target with a confetti pop. Later moves glide on
 * a gentle arc with a short trail. Drawn on the border layer, which never takes touches and is hidden for
 * screenshots, so the model never sees it. The window covers the whole screen, so screen pixels are canvas pixels.
 */
@Composable
fun AgentCursor(cursor: CursorState?, showLabel: Boolean = true) {
    if (cursor == null) return
    val target = Offset(cursor.x.toFloat(), cursor.y.toFloat())
    // The flight: from -> to along a curve, f running 0..1. The first one starts off screen.
    var from by remember { mutableStateOf<Offset?>(null) }
    var to by remember { mutableStateOf(target) }
    var first by remember { mutableStateOf(true) }
    val flight = remember { Animatable(1f) }
    val press = remember { Animatable(0f) }
    val pop = remember { Animatable(0f) }
    LaunchedEffect(cursor.x, cursor.y) {
        val start = if (first) null else currentPos(from, to, flight.value)
        from = start
        to = target
        val ms = if (first) FLY_IN_MS else CURSOR_GLIDE_MS
        first = false
        flight.snapTo(0f)
        flight.animateTo(1f, tween(ms, easing = FastOutSlowInEasing))
        // Land: squash and spring back, and pop where the tip touches.
        launch {
            pop.snapTo(0f)
            pop.animateTo(1f, tween(420, easing = LinearEasing))
        }
        press.snapTo(1f)
        press.animateTo(0f, spring(dampingRatio = 0.32f, stiffness = 420f))
    }
    Canvas(Modifier.fillMaxSize()) {
        val u = 1.dp.toPx()
        val f = flight.value
        val origin = from ?: Offset(size.width * 0.5f, size.height + 60f * u)
        val tip = curve(origin, to, f)
        val moving = f < 1f
        val dist = hypot(to.x - origin.x, to.y - origin.y)
        if (moving && dist > 24f * u) {
            // Whoosh: fading ghosts behind, and colored streaks along the path.
            for (i in 4 downTo 1) {
                val g = (f - i * 0.07f).coerceAtLeast(0f)
                val p = curve(origin, to, g)
                drawCircle(TRAIL[i - 1].copy(alpha = 0.22f * (1f - i / 5f) * (1f - f)), (10f - i) * u, p + Offset(6f * u, 10f * u))
            }
            for (k in 0 until 3) {
                val a = curve(origin, to, (f - 0.12f - k * 0.03f).coerceAtLeast(0f))
                val b = curve(origin, to, (f - 0.02f).coerceAtLeast(0f))
                val side = Offset((k - 1) * 7f * u, (k - 1) * 7f * u)
                drawLine(TRAIL[k + 1].copy(alpha = 0.55f * (1f - f)), a + side + Offset(14f * u, 18f * u), b + side + Offset(14f * u, 18f * u), 3.5f * u, StrokeCap.Round)
            }
        }
        tapPop(to, u, pop.value)
        // Wobble in flight: a jiggle that settles as it lands.
        val wobble = if (moving) sin(f * PI * 4).toFloat() * 14f * (1f - f) else 0f
        rotate(wobble, tip) { peekyPointer(tip, u, press.value) }
    }
    // The label says what is about to happen, then gets out of the way of the app.
    var labelFresh by remember { mutableStateOf(true) }
    LaunchedEffect(cursor) {
        labelFresh = true
        delay(LABEL_MS)
        labelFresh = false
    }
    if (cursor.label.isBlank() || !showLabel || !labelFresh) return
    Box(
        Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val chip = measurable.measure(Constraints(maxWidth = (constraints.maxWidth * 0.6f).roundToInt()))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val tip = curve(from ?: to, to, flight.value)
                    val gap = 30.dp.roundToPx()
                    // Beside the pointer, on whichever side has room; never off the screen.
                    val onLeft = tip.x > constraints.maxWidth * 0.55f
                    val x = if (onLeft) tip.x.roundToInt() - chip.width - gap / 3 else tip.x.roundToInt() + gap
                    val y = tip.y.roundToInt() + gap
                    chip.place(
                        x.coerceIn(0, (constraints.maxWidth - chip.width).coerceAtLeast(0)),
                        y.coerceIn(0, (constraints.maxHeight - chip.height).coerceAtLeast(0)),
                    )
                }
            },
    ) {
        Text(
            cursor.label,
            color = ToonInk,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(ToonSun)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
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
