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
