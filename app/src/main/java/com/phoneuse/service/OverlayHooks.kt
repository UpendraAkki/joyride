package com.phoneuse.service

/** Implemented by the overlay manager so gestures and screenshots are not blocked or polluted by it. */
interface OverlayHooks {
    suspend fun <T> passThrough(starts: List<Pair<Int, Int>>, block: suspend () -> T): T

    /** [all]: also what stays up through a step's screenshot (the cursor, the glow, Stop), for a picture the user is shown. */
    suspend fun <T> hiddenForCapture(all: Boolean = false, block: suspend () -> T): T

    /** Takes input focus away from the dock so keys and the IME go to the app underneath. */
    suspend fun releaseInputFocus()

    /** Shows where the agent touches: a ripple at ([x], [y]), a trail to ([x2], [y2]) for a swipe. Visual only. */
    fun showTouch(x: Int, y: Int, x2: Int? = null, y2: Int? = null, long: Boolean = false) = Unit

    /**
     * Moves the agent's on-screen cursor to ([x], [y]) with a short [label] of what it is about to do there, and
     * (when [wait]) returns once it has arrived, so the user sees where a touch lands before it lands. Visual only.
     */
    suspend fun pointAt(x: Int, y: Int, label: String, wait: Boolean = true) = Unit

    /** Moves the cursor along [stroke] at the finger's own pace, from now on, without waiting for it. Visual only. */
    fun follow(stroke: com.phoneuse.agent.TouchStroke, label: String) = Unit
}
