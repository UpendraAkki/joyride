package com.phoneuse.overlay

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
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
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Where the agent's cursor points, in screen pixels, and the few words it carries ("Tap Search"). */
data class CursorState(val x: Int, val y: Int, val label: String)

/** How long the cursor takes to glide to its next target: long enough to follow, short enough not to slow a run. */
const val CURSOR_GLIDE_MS = 170

private const val LABEL_MS = 1100L

private val CursorFill = Color(0xFFE4572E)
private val CursorEdge = Color(0xFFFFFFFF)
private val ChipBg = Color(0xF21A1C20)
private val ChipText = Color(0xFFFFFFFF)

/**
 * The agent's hand on screen: a pointer that glides from one target to the next, with a small chip saying what it
 * is doing there. Drawn on the border layer, which never takes touches and is hidden for screenshots, so the model
 * never sees it. The window covers the whole screen from (0, 0), so screen pixels are canvas pixels.
 */
@Composable
fun AgentCursor(cursor: CursorState?, showLabel: Boolean = true) {
    if (cursor == null) return
    val pos = remember { Animatable(Offset(cursor.x.toFloat(), cursor.y.toFloat()), Offset.VectorConverter) }
    LaunchedEffect(cursor.x, cursor.y) {
        pos.animateTo(Offset(cursor.x.toFloat(), cursor.y.toFloat()), tween(CURSOR_GLIDE_MS, easing = FastOutSlowInEasing))
    }
    Canvas(Modifier.fillMaxSize()) {
        val tip = pos.value
        val u = 1.dp.toPx()
        // A classic pointer with its tip exactly on the target.
        val arrow = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(tip.x + 5f * u, tip.y + 24f * u)
            lineTo(tip.x + 10.5f * u, tip.y + 17f * u)
            lineTo(tip.x + 20f * u, tip.y + 16f * u)
            close()
        }
        drawPath(arrow, Color(0x55000000), style = Stroke(6f * u, join = StrokeJoin.Round))
        drawPath(arrow, CursorFill)
        drawPath(arrow, CursorEdge, style = Stroke(2.2f * u, join = StrokeJoin.Round))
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
                    val tip = pos.value
                    val gap = 22.dp.roundToPx()
                    // Beside the pointer, on whichever side has room; never off the screen.
                    val onLeft = tip.x > constraints.maxWidth * 0.55f
                    val x = if (onLeft) tip.x.roundToInt() - chip.width - gap / 2 else tip.x.roundToInt() + gap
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
            color = ChipText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(ChipBg)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}
