package com.phoneuse.live

/**
 * What the person is saying to Live, across their pauses. The speech service ends a segment at every pause, so one
 * final text is often only part of what they mean: segments are joined until they have finished. Quiet after a
 * sentence that is complete means done; quiet after words that lead on ("um", "and", "because", "the") means more is
 * coming, so it waits longer, and after a while asks them to go on. Pure: times are passed in.
 */
class Utterance {
    private val parts = ArrayList<String>()
    private var lastAt = 0L
    private var prompted = false

    val isEmpty: Boolean get() = parts.isEmpty()

    /** Everything said so far, as one instruction, without the fillers. */
    val text: String get() = clean(parts.joinToString(" "))

    fun add(segment: String, now: Long) {
        val s = segment.trim()
        if (s.isEmpty()) return
        parts += s
        lastAt = now
        prompted = false
    }

    /** Whether the last words lead on: the person has more to say. */
    fun leadsOn(): Boolean = endsOpen(parts.joinToString(" "))

    /**
     * Whether they have finished: quiet for [DONE_MS] after a complete sentence, or for [HOLD_MS] after words that
     * lead on. Never while words are being heard ([speaking]).
     */
    fun done(now: Long, speaking: Boolean): Boolean {
        if (parts.isEmpty() || speaking) return false
        return now - lastAt >= if (leadsOn()) HOLD_MS else DONE_MS
    }

    /** True once per pause, when they stopped mid-sentence for [PROMPT_MS]: time to tell them to go on. */
    fun shouldPrompt(now: Long, speaking: Boolean): Boolean {
        if (parts.isEmpty() || speaking || prompted || !leadsOn() || now - lastAt < PROMPT_MS) return false
        prompted = true
        return true
    }

    /** The whole instruction, leaving this empty for the next. */
    fun take(): String = text.also { clear() }

    fun clear() {
        parts.clear()
        prompted = false
    }

    companion object {
        /** Quiet after a complete sentence that means they are done (the service has already waited a second). */
        const val DONE_MS = 1_200L

        /** Quiet mid-sentence after which the card says to go on. */
        const val PROMPT_MS = 2_500L

        /** Quiet mid-sentence after which what was said is taken anyway. */
        const val HOLD_MS = 8_000L

        private val FILLERS = setOf("um", "umm", "uh", "uhh", "uhm", "erm", "er", "hmm", "hm", "mm", "ah")

        /** Words a sentence rarely ends on: joining words, articles and the like. */
        private val LEADS_ON = setOf(
            "and", "but", "or", "because", "cause", "cuz", "then", "also", "plus", "the", "a", "an", "my", "your",
            "of", "to", "with", "if", "when", "which", "than", "whether",
        )
        private val LEADS_ON_PAIRS = setOf("and then", "i mean", "you know", "as well", "so that")

        private fun words(text: String): List<String> =
            text.lowercase().split(Regex("\\s+")).map { w -> w.trim { !it.isLetterOrDigit() && it != '\'' } }.filter { it.isNotEmpty() }

        /** [text] without filler words, spaces tidied. */
        fun clean(text: String): String = text.split(Regex("\\s+"))
            .filter { w -> w.isNotBlank() && w.lowercase().trim { !it.isLetterOrDigit() } !in FILLERS }
            .joinToString(" ")
            .trim()

        /** Whether [text] stops where more must follow: a filler, a joining word, or a trailing comma or dash. */
        fun endsOpen(text: String): Boolean {
            val t = text.trim()
            if (t.isEmpty()) return false
            if (t.endsWith(",") || t.endsWith("-") || t.endsWith("…") || t.endsWith("...")) return true
            val w = words(t)
            val last = w.lastOrNull() ?: return false
            if (last in FILLERS || last in LEADS_ON) return true
            return w.size >= 2 && "${w[w.size - 2]} $last" in LEADS_ON_PAIRS
        }
    }
}
