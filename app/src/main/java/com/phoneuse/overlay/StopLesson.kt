package com.phoneuse.overlay

import android.content.Context
import com.phoneuse.i18n.tr

/**
 * The first two times the bot works on the phone, it begins by saying how to stop it: nobody looks for the power
 * button by themselves, and it is the one a shaking hand finds. Then never again.
 */
internal object StopLesson {
    private const val TIMES = 2

    val words: String
        get() = tr("Tap Stop whenever you like. The power button stops me too.", "언제든 중단을 누르세요. 전원 버튼을 눌러도 멈춰요.")

    /** Whether to say it now; counts as said. */
    fun take(context: Context): Boolean {
        val prefs = context.applicationContext.getSharedPreferences("stop_lesson", Context.MODE_PRIVATE)
        val said = prefs.getInt("said", 0)
        if (said >= TIMES) return false
        prefs.edit().putInt("said", said + 1).apply()
        return true
    }
}
