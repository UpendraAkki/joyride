package com.phoneuse.app

import android.content.Context
import com.phoneuse.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * How much of the person's own time the bot has saved: each finished task that worked the phone counts what doing
 * it by hand would roughly take. The plans say it when the free tasks are used up ("I've saved you about 14 minutes so far"),
 * so the ask is about value already proven, not usage. Kept in preferences; an estimate, never shown as exact.
 */
object TimeSaved {
    /** Finding the app, getting started, checking the result: the part of any task by hand that is not the steps. */
    const val BASE_SECONDS = 20

    /** One step by hand: finding the control, reaching it, waiting for the screen. */
    const val SECONDS_PER_STEP = 6

    /** Above this, a run's steps are not counted further (a long loop is not time saved). */
    const val MAX_STEPS = 60

    private val _seconds = MutableStateFlow<Long?>(null)

    /** Total seconds saved so far; null until first read. */
    val seconds: StateFlow<Long?> = _seconds.asStateFlow()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("time_saved", Context.MODE_PRIVATE)

    fun load(context: Context): Long = prefs(context).getLong("seconds", 0L).also { _seconds.value = it }

    /** The estimate for one finished task of [steps] phone steps. */
    fun estimate(steps: Int): Long = if (steps <= 0) 0 else BASE_SECONDS + SECONDS_PER_STEP.toLong() * minOf(steps, MAX_STEPS)

    /** Counts one finished task that worked the phone in [steps] steps. */
    fun add(context: Context, steps: Int) {
        val add = estimate(steps)
        if (add <= 0) return
        val p = prefs(context)
        synchronized(this) {
            val total = p.getLong("seconds", 0L) + add
            p.edit().putLong("seconds", total).apply()
            _seconds.value = total
        }
    }

    /** "14 minutes", "1 h 12 min", or null under a minute (too little to speak of). */
    fun label(seconds: Long): String? {
        val minutes = seconds / 60
        if (minutes < 1) return null
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0L -> if (m == 1L) tr("a minute", "1분") else tr("$m minutes", "${m}분")
            m == 0L -> if (h == 1L) tr("an hour", "1시간") else tr("$h hours", "${h}시간")
            else -> tr("$h h $m min", "${h}시간 ${m}분")
        }
    }
}
