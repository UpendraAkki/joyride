package com.phoneuse.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import com.phoneuse.screen.Bounds
import kotlinx.coroutines.launch

/**
 * The thing the cursor's reply is about, outlined on the border layer: [bounds] in screen pixels; a new [id] for each
 * new one. [leaving]: the person scrolled, moved on or pointed elsewhere, so it animates away and then [FocusRing]'s
 * onGone drops it.
 */
data class FocusBox(val id: Long, val bounds: Bounds, val leaving: Boolean = false)

private val RingBlue = Color(0xFF347AFF)
private val RingGlow = Color(0xFF67B3FF)

/**
 * Draws [box]: the outline draws itself around the thing (about half a second) while it settles from a little larger,
 * with a soft glow and a faint tint inside; leaving, it fades and grows away. Everything animates in the draw phase
 * only (the path is built once per box), so it costs no recomposition or layout per frame, and nothing runs once it
 * has settled. The window covers the whole screen from (0, 0), so screen pixels are canvas pixels.
 */
@Composable
fun FocusRing(box: FocusBox?, onGone: (Long) -> Unit) {
    if (box == null) return
    key(box.id) { Ring(box, onGone) }
}

@Composable
private fun Ring(box: FocusBox, onGone: (Long) -> Unit) {
    val trace = remember { Animatable(0f) }
    val show = remember { Animatable(0f) }
    LaunchedEffect(box.leaving) {
        if (box.leaving) {
            show.animateTo(0f, tween(LEAVE_MS, easing = FastOutLinearInEasing))
            onGone(box.id)
        } else {
            launch { show.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 380f)) }
            trace.animateTo(1f, tween(TRACE_MS, easing = FastOutSlowInEasing))
        }
    }
    val b = box.bounds
    Spacer(
        Modifier.fillMaxSize().drawWithCache {
            val pad = 4.dp.toPx()
            // Kept on screen: around a full-width row the padding would push both sides past the edges.
            val edge = 3.dp.toPx()
            val left = (b.left - pad).coerceAtLeast(edge)
            val top = (b.top - pad).coerceAtLeast(edge)
            val w = ((b.right + pad).coerceAtMost(size.width - edge) - left).coerceAtLeast(1f)
            val h = ((b.bottom + pad).coerceAtMost(size.height - edge) - top).coerceAtLeast(1f)
            // Sized to the thing: a small button gets small corners, a card or a picture rounder ones.
            val radius = minOf(14.dp.toPx(), minOf(w, h) / 3f)
            val outline = Path().apply {
                addRoundRect(RoundRect(left, top, left + w, top + h, CornerRadius(radius)))
            }
            val measure = PathMeasure().apply { setPath(outline, false) }
            val length = measure.length
            val part = Path()
            val center = Offset(left + w / 2f, top + h / 2f)
            val line = 2.5.dp.toPx()
            val glow = 9.dp.toPx()
            onDrawBehind {
                val s = show.value.coerceIn(0f, 1.2f)
                if (s <= 0.001f) return@onDrawBehind
                val t = trace.value
                val alpha = s.coerceIn(0f, 1f)
                // Settles in from 6% larger; leaving, it grows the same 6% as it fades.
                scale(1.06f - 0.06f * s, pivot = center) {
                    drawRoundRect(RingBlue.copy(alpha = 0.07f * alpha), Offset(left, top), Size(w, h), CornerRadius(radius))
                    val path = if (t >= 1f) outline else part.also {
                        it.reset()
                        measure.getSegment(0f, length * t, it, true)
                    }
                    drawPath(path, RingGlow.copy(alpha = 0.22f * alpha), style = Stroke(glow, cap = StrokeCap.Round))
                    drawPath(path, RingBlue.copy(alpha = alpha), style = Stroke(line, cap = StrokeCap.Round))
                }
            }
        },
    )
}

private const val TRACE_MS = 520
private const val LEAVE_MS = 220
