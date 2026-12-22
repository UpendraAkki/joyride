package com.phoneuse.overlay

/**
 * A one-tap answer on the reply bar to the bot's follow-up question. Only a plain yes/no question gets one
 * ("Would you like the full ingredient list?"): a question that offers a choice ("this one or that one?") or
 * asks for something to be told gets none, and the person types. English questions only for now.
 */
internal object ReplyChips {
    /** Words that open a yes/no question. */
    private val YES_NO_START = setOf(
        "would", "do", "does", "did", "should", "shall", "can", "could", "will", "is", "are", "am", "was", "were",
        "want", "may", "might", "have", "has", "need", "ready",
    )
    private val CHOICE = Regex("""\bor\b""", RegexOption.IGNORE_CASE)
    private val SENTENCE_END = Regex("""(?<=[.!?])\s+""")

    /** "Yes" when [question]'s last sentence is a yes/no question, else null. */
    fun yes(question: String?): String? {
        val last = question?.trim()?.split(SENTENCE_END)?.lastOrNull()?.trim().orEmpty()
        if (!last.endsWith("?") || last.length > MAX_CHARS) return null
        val first = last.substringBefore(' ').trim('"', '\'', '“', '‘').lowercase()
        if (first !in YES_NO_START || CHOICE.containsMatchIn(last)) return null
        return "Yes"
    }

    private const val MAX_CHARS = 200
}
