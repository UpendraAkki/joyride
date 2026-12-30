package com.phoneuse.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The overlay's surface, drawn over any app: near-black, with a faint white outline. It has to read on white screens
 * and on black ones alike, so it carries both cues: a dark outer ring and a deep shadow that lift it off light
 * backgrounds, and the light line around it that sets it apart from dark ones.
 */
object Glass {
    /** The material's fill, lit from the top. */
    val Top = Color(0xF5191A1D)
    val Bottom = Color(0xF5101113)

    /** The outer ring: separates the surface from light backgrounds. */
    val Outline = Color(0x73000000)

    /** The inner rim, brighter at the top like light catching an edge: separates it from dark backgrounds. */
    val RimTop = Color(0x3DFFFFFF)
    val RimBottom = Color(0x1FFFFFFF)

    /** A tinted surface (the person's own words) keeps its colour, with a soft sheen across its top half. */
    val Sheen = Color(0x14FFFFFF)

    val ShadowAmbient = Color(0x80000000)
    val ShadowSpot = Color(0x99000000)
}

/**
 * Fills this element with [Glass] in [shape], or with [tint] when given, and draws its two-tone edge over the content.
 * Put it before any size animation in the chain so the surface follows the animated size.
 *
 * The shadow reaches about 13 dp below the element and 8 dp beside it. A window of its own has to leave that much
 * room, or the shadow is cut off in a straight line.
 */
fun Modifier.glass(shape: Shape, tint: Color? = null, elevation: Dp = 4.dp): Modifier = this
    .shadow(elevation, shape, clip = false, ambientColor = Glass.ShadowAmbient, spotColor = Glass.ShadowSpot)
    .drawWithCache {
        val edge = 1.dp.toPx()
        val outline = shape.createOutline(size, layoutDirection, this)
        val ring = shape.createOutline(Size(size.width - edge, size.height - edge), layoutDirection, this)
        val rim = shape.createOutline(Size(size.width - 3 * edge, size.height - 3 * edge), layoutDirection, this)
        val fill = tint?.let(::SolidColor) ?: Brush.verticalGradient(listOf(Glass.Top, Glass.Bottom))
        val sheen = Brush.verticalGradient(listOf(Glass.Sheen, Color.Transparent), endY = size.height / 2)
        val rimBrush = Brush.verticalGradient(listOf(Glass.RimTop, Glass.RimBottom))
        onDrawWithContent {
            drawOutline(outline, fill)
            if (tint != null) drawOutline(outline, sheen)
            drawContent()
            translate(edge / 2, edge / 2) { drawOutline(ring, Glass.Outline, style = Stroke(edge)) }
            translate(edge * 1.5f, edge * 1.5f) { drawOutline(rim, rimBrush, style = Stroke(edge)) }
        }
    }
