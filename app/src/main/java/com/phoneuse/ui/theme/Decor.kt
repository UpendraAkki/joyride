package com.phoneuse.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.res.imageResource
import com.phoneuse.R

/**
 * The home's backdrop: Gemini-drawn doodles (cursors, sparkles, clouds, swoosh trails; moons at night) tiled
 * seamlessly behind the content. Faint, so text on top stays easy to read; the tile is a few KB.
 */
@Composable
fun Modifier.doodleBackdrop(): Modifier {
    val dark = pu.dark
    val tile: ImageBitmap = ImageBitmap.imageResource(if (dark) R.drawable.doodle_dark else R.drawable.doodle_light)
    val brush = remember(tile) { ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated)) }
    val alpha = if (dark) 0.32f else 0.9f
    return drawBehind { drawRect(brush, alpha = alpha) }
}
