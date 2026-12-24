package com.phoneuse.agent

/**
 * A confirmation the user said no to. It is the user's answer for the rest of the run: the loop runs nothing but
 * finish after it (until the user writes again), so the same thing is never done another way, on the screen or by
 * the decision model.
 */
internal object UserDeclined {
    /** Added to the declined step's result, so the next call is the finish. */
    const val NOTE = "The user said no. Do nothing more in this run: call finish now, saying briefly what was done and that you stopped there."

    /** Instead of [NOTE] when they answered with words of their own ("to Anna instead"): those lead from here. */
    const val CHANGED = "The user said no to this and wrote what they want instead. Their message comes next: do what it says."

    /** For any call but finish after the user said no. */
    const val NOT_RUN = "NOT RUN: the user said no to a confirmation in this run, so nothing more is done. " +
        "Call finish now, saying briefly what was done and that you stopped there."

    /**
     * Whether [output] carries the user's no. Only the result lines count, never the screen below them
     * ("Flight status: CANCELLED" on a page is not the user's answer).
     */
    fun inOutput(output: String): Boolean {
        val head = output.substringBefore(SCREEN)
        return head.startsWith("CANCELLED by user") || head.startsWith("DECLINED by user") || head.contains(": CANCELLED by user")
    }

    /** [output] with [NOTE] (or [CHANGED], when their own words are waiting) after its result lines, before the screen. */
    fun withNote(output: String, changed: Boolean = false): String {
        val note = if (changed) CHANGED else NOTE
        val i = output.indexOf(SCREEN)
        return if (i < 0) "$output\n$note" else output.substring(0, i) + "\n" + note + output.substring(i)
    }

    private const val SCREEN = "\n\n# Screen"
}
