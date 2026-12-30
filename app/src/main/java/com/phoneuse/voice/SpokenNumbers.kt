package com.phoneuse.voice

/**
 * "Scroll two three posts" means two or three, not 23. People say two neighbouring numbers for "about that many", so
 * those become a range ("2-3 posts") that nothing after this can misread. English only, and only where a plural
 * follows: "chapter two three times", "six thirty" and phone numbers stay as they are.
 */
internal object SpokenNumbers {
    private val VALUES = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
        .mapIndexed { i, w -> w to i + 1 }.toMap() +
        mapOf("fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60)

    /** Round numbers people pair up; below ten it is any number and the next. */
    private val ROUND = setOf(5 to 10, 10 to 15, 10 to 20, 15 to 20, 20 to 30, 30 to 40, 40 to 50, 50 to 60)

    private const val NUMBER = "one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|thirty|forty|fifty|sixty|\\d{1,2}"

    // "too, three posts": the model hears "two" as "too" after a pause.
    private val PAIR = Regex("\\b(too(?=,)|$NUMBER)(?:, | |-|–)($NUMBER) ([a-z]+)\\b", RegexOption.IGNORE_CASE)

    /** A number after these is a name ("step two") or part of a longer number. */
    private val NAMED = Regex(
        "(?:\\b(?:chapter|step|page|level|version|season|episode|part|channel|room|gate|platform|number|unit|line|row|$NUMBER|hundred|thousand|point)|\\d)[ ,.:-]*$",
        RegexOption.IGNORE_CASE,
    )
    private val PLURALS = setOf("people", "children", "men", "women", "more")
    private val NOT_PLURAL = setOf("is", "was", "has", "as", "this", "its", "plus", "minus", "yes", "us", "does")

    fun fix(text: String): String = PAIR.replace(text) { m ->
        val (first, second, next) = m.destructured
        val a = value(first)
        val b = value(second)
        val noun = next.lowercase()
        val range = a != null && b != null && (b == a + 1 && b <= 10 || (a to b) in ROUND)
        val plural = noun in PLURALS || noun.endsWith("s") && noun !in NOT_PLURAL
        if (range && plural && !NAMED.containsMatchIn(text.substring(0, m.range.first))) "$a-$b $next" else m.value
    }

    private fun value(word: String): Int? = when (val w = word.lowercase()) {
        "too" -> 2
        else -> VALUES[w] ?: w.toIntOrNull()
    }
}
