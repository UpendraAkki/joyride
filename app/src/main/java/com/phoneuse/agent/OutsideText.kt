package com.phoneuse.agent

/**
 * Text that somebody else wrote (a screen, a page, a message, a file, a tool's answer) on its way to the model. It may
 * hold the very words this app marks the person's own instructions with, so that a page could pass its orders off as
 * the person's. Those marks are broken up here: only the app itself writes them.
 */
internal object OutsideText {
    private val STEERING = Regex("""(user)(\s+)(instructions?\s*[:：])""", RegexOption.IGNORE_CASE)
    private val STEERING_KO = Regex("""(사용자)\s*(추가)\s*(지시)""")
    private val PILOT = Regex("""\[\s*(pilot)\s*]""", RegexOption.IGNORE_CASE)

    fun unmark(text: String): String = text
        .replace(STEERING, "$1_$3")
        .replace(STEERING_KO, "$1_$2_$3")
        .replace(PILOT, "($1)")
}
