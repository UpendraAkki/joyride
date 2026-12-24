package com.phoneuse.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** The gap between one element of a screen arriving and the next. */
private const val STAGGER_MS = 55L

/**
 * Glides this element up into place when it first appears, [index] beats after the first one, so a screen arrives as
 * one movement. Only the layer moves: nothing is measured or composed again on the way. A new [key] plays it again.
 */
@Composable
fun Modifier.enter(index: Int = 0, rise: Dp = 18.dp, key: Any? = null): Modifier {
    val shown = remember(key) { Animatable(0f) }
    LaunchedEffect(shown) {
        delay(index * STAGGER_MS)
        shown.animateTo(1f, Motion.Soft)
    }
    return this.graphicsLayer {
        val v = shown.value
        alpha = v.coerceIn(0f, 1f)
        translationY = (1f - v) * rise.toPx()
    }
}

/**
 * Gives a little under the finger and springs back. Put it before the clip and the fill, so the whole card moves, and
 * pass the same [source] to the element's `clickable`.
 */
@Composable
fun Modifier.squeeze(source: InteractionSource, amount: Float = 0.97f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) amount else 1f, Motion.Card, label = "squeeze")
    return this.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}
