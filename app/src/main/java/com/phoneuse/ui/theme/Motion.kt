package com.phoneuse.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.currentCoroutineContext

/**
 * The app's motion, after iOS: springs that settle quickly with almost no wobble, and short eased fades. Use these
 * instead of inline specs, so the cursor's card, its pages and the controls around it all move alike.
 *
 * The generic forms take a visibility threshold for non-Float values, e.g. `Motion.card(IntSize.VisibilityThreshold)`
 * for a size or `Motion.page(IntOffset.VisibilityThreshold)` for a slide.
 */
object Motion {
    const val CARD_DAMPING = 0.82f
    const val CARD_STIFFNESS = 380f
    const val PAGE_DAMPING = 0.86f
    const val PAGE_STIFFNESS = 520f
    const val SOFT_DAMPING = 0.9f
    const val SOFT_STIFFNESS = 260f
    const val FADE_MS = 180
    const val FADE_OUT_MS = 120

    /** UIKit's ease-out: a quick start that glides to rest. */
    val EaseOut = CubicBezierEasing(0.0f, 0.0f, 0.58f, 1.0f)

    /** A card appearing, resizing or springing back to rest. */
    fun <T> card(visibilityThreshold: T? = null): SpringSpec<T> = spring(CARD_DAMPING, CARD_STIFFNESS, visibilityThreshold)

    /** One message sliding in for another: a little quicker and firmer than [card]. */
    fun <T> page(visibilityThreshold: T? = null): SpringSpec<T> = spring(PAGE_DAMPING, PAGE_STIFFNESS, visibilityThreshold)

    /** Small things that come and go around a card (its arrows, its dots): gentle, no overshoot to speak of. */
    fun <T> soft(visibilityThreshold: T? = null): SpringSpec<T> = spring(SOFT_DAMPING, SOFT_STIFFNESS, visibilityThreshold)

    fun <T> fade(): TweenSpec<T> = tween(FADE_MS, easing = EaseOut)

    fun <T> fadeOut(): TweenSpec<T> = tween(FADE_OUT_MS, easing = EaseOut)

    val Card: SpringSpec<Float> = card()
    val Page: SpringSpec<Float> = page()
    val Soft: SpringSpec<Float> = soft()
}

/** Whether the person turned animations off in Android's settings. Anything that plays by itself then stays still. */
suspend fun motionOff(): Boolean = currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f
