package com.phoneuse.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp

/**
 * A sheet of glass on the app's sky: a clear tint with light along its top edge. A plain tint, never a live blur, so a
 * list of them scrolls as fast as plain boxes. Clips to [shape]. Only for what lies on the sky; what covers other
 * content (sheets, dialogs, menus) stays solid ([PuColors.surface]).
 */
@Composable
fun Modifier.pane(shape: Shape): Modifier {
    val c = pu
    return this.clip(shape).drawWithCache {
        val edge = 1.dp.toPx()
        val outline = shape.createOutline(size, layoutDirection, this)
        val rim = shape.createOutline(Size((size.width - edge).coerceAtLeast(0f), (size.height - edge).coerceAtLeast(0f)), layoutDirection, this)
        val fill = Brush.linearGradient(listOf(c.paneTop, c.paneBottom), Offset(size.width * 0.37f, 0f), Offset(size.width * 0.63f, size.height))
        val light = Brush.verticalGradient(listOf(c.paneRim, c.paneEdge), endY = minOf(size.height, 56.dp.toPx()))
        onDrawWithContent {
            drawOutline(outline, fill)
            drawContent()
            translate(edge / 2, edge / 2) { drawOutline(rim, light, style = Stroke(edge)) }
        }
    }
}
