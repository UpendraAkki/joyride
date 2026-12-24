package com.phoneuse.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate

// Joyride blues (the user chose them over yellow, 2026-12-20). Names kept from the earlier toon palette.
// Colours sampled from the chosen logo sheet: saturated and flat.
val ToonSun = Color(0xFF8BEFFF)
val ToonLilac = Color(0xFFB380F6)
val ToonSky = Color(0xFF4EADFF)
val ToonPink = Color(0xFFFC517D)
val ToonOrange = Color(0xFF37ABFF)
val ToonMint = Color(0xFF88F8C0)

private val POP_COLORS = listOf(ToonOrange, ToonPink, ToonLilac, ToonSky, ToonSun, ToonMint, ToonPink, ToonOrange)

/** The confetti pop where the cursor taps. [p] runs 0..1: the burst flies out and fades. */
fun DrawScope.tapPop(at: Offset, unit: Float, p: Float) {
    if (p <= 0f || p >= 1f) return
    val ease = 1f - (1f - p) * (1f - p)
    val alpha = 1f - p
    drawCircle(ToonOrange.copy(alpha = 0.7f * alpha), (8f + 18f * ease) * unit, at, style = Stroke(3f * unit))
    drawCircle(ToonPink.copy(alpha = 0.3f * alpha), 8f * unit * (1f - p * 0.5f), at)
    for (i in 0 until 8) {
        rotate(i * 45f, at) {
            val r0 = (12f + 14f * ease) * unit
            drawLine(POP_COLORS[i].copy(alpha = alpha), Offset(at.x, at.y - r0), Offset(at.x, at.y - r0 - 8f * unit * (1f - p * 0.6f)), 4f * unit, StrokeCap.Round)
        }
    }
}
