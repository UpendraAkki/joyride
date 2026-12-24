package com.phoneuse.overlay

import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * The person can use the phone while the agent runs. Their touches go straight to the app; the overlay only notices
 * them (an outside touch on the dock window). The agent then does nothing until their hands have been off the screen
 * for [IDLE_MS], or they hand it back, and it looks again before it goes on: what it was about to touch may be gone
 * (see [turns]). So the two never fight over a tap, and one touch anywhere is enough to make it wait.
 */
object UserHands {
    /** Long enough to find Stop with an unsteady hand. */
    private const val IDLE_MS = 4_000L
    private const val POLL_MS = 200L

    /** "Wait" holds the task this long, unless they say or tap "carry on" first. */
    const val WAIT_MS = 30_000L

    /** Milliseconds since the phone started; tests set their own. */
    internal var clock: () -> Long = SystemClock::uptimeMillis

    @Volatile
    private var lastTouch = 0L

    @Volatile
    private var holdUntil = 0L

    private val _pauses = MutableStateFlow(0)

    /** Changes with every touch and every "wait", for the controls to answer at once. */
    val pauses: StateFlow<Int> = _pauses

    /** The person's touches on the app so far. A change means the screen may not be the one the agent last read. */
    @Volatile
    var turns = 0
        private set

    /** They said "wait", rather than touching the screen: they say or tap when it goes on. */
    @Volatile
    var asked = false
        private set

    /** A touch by the person (not one of the agent's own gestures); [onApp] false for one on the agent's own card. */
    fun touched(onApp: Boolean = true) {
        lastTouch = clock()
        if (onApp) turns++
        asked = false
        _pauses.update { it + 1 }
    }

    /** They need a moment without touching the app: they said "wait" ([show]), or are typing to the agent or pressing its Stop. */
    fun hold(ms: Long, show: Boolean = false) {
        holdUntil = maxOf(holdUntil, clock() + ms)
        if (show) {
            asked = true
            _pauses.update { it + 1 }
        }
    }

    /** What [hold] waited for is over; a "wait" they asked for goes on. */
    fun letGo() {
        if (!asked) holdUntil = 0L
    }

    /** They are done: the agent goes on now. */
    fun handBack() {
        lastTouch = 0L
        holdUntil = 0L
        asked = false
    }

    /** The person is using the phone, or asked the agent to wait. */
    fun busy(): Boolean = clock().let { it < holdUntil || lastTouch != 0L && it - lastTouch < IDLE_MS }

    /** The person touched the screen in the last [ms]. */
    fun touchedWithin(ms: Long): Boolean = lastTouch != 0L && clock() - lastTouch < ms

    /** Suspends while the person is using the screen; true when it had to. */
    suspend fun awaitIdle(): Boolean {
        if (!busy()) return false
        while (busy()) delay(POLL_MS)
        return true
    }
}
