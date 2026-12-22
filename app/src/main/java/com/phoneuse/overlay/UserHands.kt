package com.phoneuse.overlay

import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The person can use the phone while the agent runs. Their touches go straight to the app; the overlay only notices
 * them (an outside touch on the dock window). The agent's next gesture then waits until their hands have been off the
 * screen for [IDLE_MS], and carries on from whatever screen they left, so the two never fight over a tap.
 */
object UserHands {
    private const val IDLE_MS = 2_500L
    private const val POLL_MS = 250L

    @Volatile
    private var lastTouch = 0L

    private val _waiting = MutableStateFlow(false)

    /** True while the agent holds back because the person is using the phone. */
    val waiting: StateFlow<Boolean> = _waiting

    /** A touch by the person (not one of the agent's own gestures). */
    fun touched() {
        lastTouch = SystemClock.uptimeMillis()
    }

    private fun busy() = SystemClock.uptimeMillis() - lastTouch < IDLE_MS

    /** The person touched the screen in the last [ms]. */
    fun touchedWithin(ms: Long): Boolean = SystemClock.uptimeMillis() - lastTouch < ms

    /** Suspends while the person is using the screen. */
    suspend fun awaitIdle() {
        if (!busy()) return
        _waiting.value = true
        try {
            while (busy()) delay(POLL_MS)
        } finally {
            _waiting.value = false
        }
    }
}
