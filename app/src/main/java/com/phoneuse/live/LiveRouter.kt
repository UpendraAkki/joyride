package com.phoneuse.live

/**
 * What a sentence heard in Live mode means. Pure, so it is testable. Only a whole phrase counts as a command:
 * "stop" stops the run, but "stop the music" is an instruction like any other.
 */
object LiveRouter {
    sealed interface Heard {
        /** Stop the running task. */
        data object Stop : Heard

        /** Turn Live mode off. */
        data object Off : Heard

        /** A task, an instruction for the running task, or an answer to its question. */
        data class Say(val text: String) : Heard
    }

    private val STOP = setOf("stop", "stop it", "stop now", "stop that", "cancel", "cancel that", "cancel it", "pause", "wait stop")
    // "shop listening" is how the recognizer has heard "stop listening" on a real phone.
    private val OFF = setOf("stop listening", "shop listening", "stop listing", "stop the listening", "live off", "turn off live", "turn live off", "goodbye", "that's all", "thats all")

    private val YES = setOf("yes", "yeah", "yep", "go", "go ahead", "start", "do it", "yes do it", "ok", "okay", "sure", "yes please", "start it")
    private val NO = setOf("no", "nope", "never mind", "nevermind", "not that", "no thanks", "forget it")

    private fun key(spoken: String): String =
        spoken.trim().lowercase().filter { it.isLetterOrDigit() || it == ' ' || it == '\'' }.trim().replace(Regex("\\s+"), " ")

    /** The answer to "Start this?": true, false, or null when [spoken] is something else. */
    fun yesNo(spoken: String): Boolean? = when (key(spoken)) {
        in YES -> true
        in NO, in STOP -> false
        else -> null
    }

    /**
     * Whether [spoken] is worth acting on: the recognizer was reasonably sure ([confidence], when it says), and
     * it is more than a stray word. Background talk and half-heard words fail one of the two.
     */
    fun clear(spoken: String, confidence: Float?): Boolean {
        if (confidence != null && confidence > 0f && confidence < MIN_CONFIDENCE) return false
        return key(spoken).split(' ').count { it.isNotEmpty() } >= MIN_WORDS
    }

    const val MIN_CONFIDENCE = 0.55f
    const val MIN_WORDS = 2

    fun route(spoken: String): Heard? {
        val text = spoken.trim()
        if (text.isEmpty()) return null
        val key = text.lowercase().filter { it.isLetterOrDigit() || it == ' ' || it == '\'' }.trim().replace(Regex("\\s+"), " ")
        return when (key) {
            in OFF -> Heard.Off
            in STOP -> Heard.Stop
            else -> Heard.Say(text)
        }
    }

    /** The part of an answer worth saying out loud: its first sentences, not a whole table. */
    fun spokenAnswer(answer: String, max: Int = 260): String {
        val first = answer.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("|") && !it.startsWith("#") }
            .joinToString(" ").trim()
        if (first.length <= max) return first
        val cut = first.take(max)
        val end = cut.lastIndexOfAny(charArrayOf('.', '!', '?'))
        return if (end > max / 3) cut.take(end + 1) else "$cut…"
    }
}
