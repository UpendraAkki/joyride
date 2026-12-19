package com.phoneuse.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.phoneuse.ui.theme.MascotClip
import com.phoneuse.ui.theme.hasClip
import com.phoneuse.ui.theme.rawIdOf
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.ui.theme.ToonInk
import com.phoneuse.ui.theme.ToonSun
import com.phoneuse.ui.theme.peekyPointer
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Where the agent's cursor points, in screen pixels, and the few words it carries ("Tap Search"). */
data class CursorState(val x: Int, val y: Int, val label: String)

/** How long the cursor takes to glide to its next target: long enough to follow, short enough not to slow a run. */
const val CURSOR_GLIDE_MS = 220

private const val LABEL_MS = 1100L

/** Size of the pointer clip on screen, and where its tip sits inside the 512 px Lottie canvas (mascot_tap.json). */
private val POINTER_SIZE = 116.dp
private const val TIP_IN_CLIP = 156f / 512f
private val FLY_SIZE = 176.dp

/**
 * The agent's hand on screen: DoThis bot's cursor character, animated by Gemini-made Lottie clips. When a run starts
 * the mascot flies in (mascot_flyin) at the first target and turns into the pointer; each tap plays mascot_tap (press,
 * ripple, rays, rebound) with its glow. Only the path between targets is eased in code. Drawn on the border layer,
 * which never takes touches and is hidden for screenshots, so the model never sees it. The window covers the whole
 * screen, so screen pixels are layout pixels.
 */
@Composable
fun AgentCursor(cursor: CursorState?, showLabel: Boolean = true) {
    if (cursor == null) return
    val target = Offset(cursor.x.toFloat(), cursor.y.toFloat())
    var from by remember { mutableStateOf<Offset?>(null) }
    var to by remember { mutableStateOf(target) }
    var first by remember { mutableStateOf(true) }
    var flying by remember { mutableStateOf(false) }
    val flight = remember { Animatable(1f) }
    val tap = remember { Animatable(0f) }
    val hasTap = hasClip(MascotClip.TAP)
    val hasFly = hasClip(MascotClip.FLY_IN)
    val tapComp by rememberLottieComposition(LottieCompositionSpec.RawRes(rawIdOf(MascotClip.TAP)))
    val flyComp by rememberLottieComposition(LottieCompositionSpec.RawRes(rawIdOf(MascotClip.FLY_IN)))
    val fly = remember { Animatable(0f) }
    LaunchedEffect(cursor.x, cursor.y) {
        if (first && hasFly) {
            // The entrance: the mascot whooshes in by the first target, then becomes the pointer.
            first = false
            from = null
            to = target
            flying = true
            fly.snapTo(0f)
            fly.animateTo(1f, tween(((flyComp?.duration ?: 1400f)).toInt(), easing = LinearEasing))
            flying = false
        } else {
            val start = if (first) null else currentPos(from, to, flight.value)
            first = false
            from = start
            to = target
            flight.snapTo(0f)
            flight.animateTo(1f, tween(CURSOR_GLIDE_MS, easing = FastOutSlowInEasing))
        }
        tap.snapTo(0f)
        tap.animateTo(1f, tween(((tapComp?.duration ?: 900f)).toInt(), easing = LinearEasing))
    }
    val density = LocalDensity.current
    if (flying) {
        val sizePx = with(density) { FLY_SIZE.toPx() }
        Box(Modifier.fillMaxSize()) {
            LottieAnimation(
                flyComp,
                { fly.value },
                Modifier
                    .size(FLY_SIZE)
                    .offset { IntOffset((to.x - sizePx / 2).roundToInt(), (to.y - sizePx * 0.62f).roundToInt()) },
            )
        }
    } else if (hasTap) {
        val sizePx = with(density) { POINTER_SIZE.toPx() }
        Box(Modifier.fillMaxSize()) {
            LottieAnimation(
                tapComp,
                { tap.value },
                Modifier
                    .size(POINTER_SIZE)
                    .offset {
                        val tip = curve(from ?: to, to, flight.value)
                        IntOffset((tip.x - sizePx * TIP_IN_CLIP).roundToInt(), (tip.y - sizePx * TIP_IN_CLIP).roundToInt())
                    },
            )
        }
    } else {
        // Until the pointer clip ships: the drawn pointer.
        Canvas(Modifier.fillMaxSize()) {
            val tip = curve(from ?: to, to, flight.value)
            peekyPointer(tip, 1.dp.toPx(), 1f - tap.value.coerceIn(0f, 1f))
        }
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
