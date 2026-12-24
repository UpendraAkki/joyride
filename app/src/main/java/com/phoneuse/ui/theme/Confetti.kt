package com.phoneuse.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

private class Bit(val dx: Float, val dy: Float, val turn: Float, val flips: Float, val start: Float, val wide: Float, val tall: Float, val color: Color)

private const val BITS = 46
private const val FLIGHT_MS = 2100

private val BIT_COLORS = listOf(Color(0xFF347AFF), Color(0xFF8BEFFF), Color(0xFFB380F6), Color(0xFFFC517D), Color(0xFF3DDC97), Color(0xFFFFC24B))

private fun bits(seed: Int): List<Bit> {
    val r = Random(seed)
    return List(BITS) { i ->
        // Thrown up and out, evenly around, so no side stays empty.
        val angle = (PI * (0.08 + 0.84 * (i + r.nextDouble()) / BITS)).toFloat()
        val force = 0.38f + 0.52f * r.nextFloat()
        Bit(
            dx = -cos(angle) * force * 1.15f, dy = -sin(angle) * force,
            turn = 200f + 420f * r.nextFloat(), flips = 1.5f + 3f * r.nextFloat(), start = 360f * r.nextFloat(),
            wide = 6f + 4f * r.nextFloat(), tall = 9f + 6f * r.nextFloat(), color = BIT_COLORS[i % BIT_COLORS.size],
        )
    }
}

/**
 * One burst of confetti from the middle of its box: thrown out, slowed by the air, turning over as it falls, gone in
 * two seconds. A new [key] throws again. Only drawn: nothing is composed or measured while it flies.
 */
@Composable
fun Confetti(modifier: Modifier = Modifier, key: Any? = Unit) {
    val flight = remember(key) { Animatable(0f) }
    val thrown = remember(key) { bits(key.hashCode()) }
    LaunchedEffect(flight) { flight.animateTo(1f, tween(FLIGHT_MS, easing = LinearEasing)) }
    Canvas(modifier) {
        val t = flight.value
        if (t <= 0f || t >= 1f) return@Canvas
        val from = Offset(size.width / 2, size.height * 0.45f)
        val reach = size.minDimension
        val out = 1f - exp(-4.2f * t)
        val fall = 0.62f * reach * t * t
        val fade = ((1f - t) / 0.3f).coerceIn(0f, 1f)
        for (b in thrown) {
            val at = Offset(from.x + b.dx * out * reach, from.y + b.dy * out * reach + fall)
            // Turning over in the air: its width closes and opens again.
            val w = b.wide.dp.toPx() * abs(cos(t * b.flips * PI)).toFloat().coerceAtLeast(0.12f)
            val h = b.tall.dp.toPx()
            rotate(b.start + b.turn * t, at) {
                drawRoundRect(b.color.copy(alpha = fade), Offset(at.x - w / 2, at.y - h / 2), Size(w, h), CornerRadius(2.dp.toPx()))
            }
        }
    }
}
