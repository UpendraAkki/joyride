package com.phoneuse.agent

import com.phoneuse.model.InputItem
import com.phoneuse.screen.CompressedScreen
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

/** How often a request says to do something: "scroll 2 3 posts" is 2 to 3, "like 5 reels" is 5. */
internal data class AskedCount(val from: Int, val to: Int) {
    override fun toString() = if (from == to) "$to" else "$from to $to"

    companion object {
        /** What is done over and over in a feed. */
        private val VERB = Regex("(scroll|swip|flick|skip|watch|tap|press|click).*|(స్క్రోల్|స్వైప్|లైక్|स्क्रोल|स्क्रॉल|स्वाइप|लाइक|스크롤|넘겨|넘기).*")

        /** "Like 5 reels", and not "something like 5 reels". */
        private val BEFORE_LIKE = setOf(null, "and", "then", "to", "please", "just")
        private val TIMES = setOf("times", "సార్లు", "బార్లు", "बार", "sarlu", "baar", "번")

        /** Between the verb and a number, these make it a number of something else: "scroll until you find 3 offers". */
        private val ELSE = setOf(
            "until", "till", "find", "for", "under", "below", "above", "over", "at", "top", "best", "first", "number", "no", "with", "than",
            "collect", "get", "show", "list", "compare", "pick", "which", "that", "where", "open", "search",
        )
        private val UNITS = setOf(
            "second", "seconds", "sec", "secs", "minute", "minutes", "min", "mins", "hour", "hours", "day", "days", "am", "pm",
            "percent", "rs", "rupees", "gb", "నిమిషాలు", "గంటలు", "मिनट", "घंटे", "분", "시간", "초",
        )

        /** How many words may lie between the verb and its number, on either side: many languages put the verb last. */
        private const val NEAR = 4

        private val WORDS: Map<String, Int> = listOf(
            "one two three four five six seven eight nine ten",
            "ఒకటి రెండు మూడు నాలుగు ఐదు ఆరు ఏడు ఎనిమిది తొమ్మిది పది",
            "एक दो तीन चार पांच छह सात आठ नौ दस",
            "ek do teen char paanch chhe saat aath nau das",
        ).flatMap { it.split(' ').mapIndexed { i, word -> word to i + 1 } }.toMap() + mapOf("couple" to 2, "पाँच" to 5)

        private val BETWEEN = setOf("or", "to", "లేదా", "या", "ya")

        // The vowel signs of the Indian scripts are marks, not letters.
        private val MARKS = setOf(CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK)

        /** Null when [request] names no count, or it is not clear that it does. A single one says nothing ("that one"). */
        fun of(request: String): AskedCount? {
            val words = request.lowercase().replace(Regex("(?<=\\p{Nd})[-–~,/](?=\\p{Nd})"), " ").split(Regex("\\s+"))
                .map { w -> w.trim { !it.isLetterOrDigit() && it.category !in MARKS } }.filter { it.isNotEmpty() }
            fun number(i: Int): Int? {
                val w = words.getOrNull(i) ?: return null
                // Also English: only "do teen" and "do baar" are Hindi.
                if (w == "do" && words.getOrNull(i + 1) !in setOf("teen", "baar")) return null
                return WORDS[w] ?: w.takeIf { it.length <= 3 && it.all(Char::isDigit) }?.toIntOrNull()
            }
            val verbs = words.indices.filter { VERB.matches(words[it]) || words[it] == "like" && words.getOrNull(it - 1) in BEFORE_LIKE }
            fun belongs(first: Int, last: Int) = verbs.any { v ->
                if (v < first) first - v <= NEAR && words.subList(v + 1, first).none { it in ELSE }
                else v > last && v - last <= NEAR && words.subList(last + 1, v).none { it in ELSE }
            }
            var i = 0
            while (i < words.size) {
                val low = number(i)
                if (low == null || low < 1) {
                    i++
                    continue
                }
                val next = if (words.getOrNull(i + 1) in BETWEEN) i + 2 else i + 1
                val high = number(next)?.takeIf { it > low }
                val last = if (high != null) next else i
                val after = words.getOrNull(last + 1)
                if ((high ?: low) >= 2 && (after in TIMES || after !in UNITS && belongs(i, last))) return AskedCount(low, high ?: low)
                i = last + 1
            }
            return null
        }
    }
}

/**
 * Keeps count of the steps done over and over, which the [ScreenJournal] cannot: in a feed every scroll shows something
 * new, so no screen ever comes back, and a model that reads one screen at a time loses count of how far it went.
 *
 * It says how many times the same steps ran in a row: from the number asked for on, else now and then ([note]). Far
 * past that number they are not run any more ([refusal]).
 */
internal class RepeatGuard(request: String) {
    // Each step with the screen it started on, as it was and without its digits: a repeat is only a circle when the
    // screens repeat too, so scrolling on to new content or liking post after post never is one.
    private val onScreen = ArrayList<String>()
    private val onAlike = ArrayList<String>()
    private var manyAsked = MANY.containsMatchIn(request)

    var asked: AskedCount? = AskedCount.of(request)
        private set
    private val done = ArrayList<String>()

    /** Rounds of the same steps on the same screens that are one too many: they get nowhere, unless that many were asked for. */
    val tooMany: Int get() = maxOf(3, (asked?.to ?: 0) + 2)

    /** The same for screens that differ in digits only: a clock, or the next of "all the alarms". */
    private val tooManyAlike: Int get() = asked?.let { it.to * TALL + 2 } ?: if (manyAsked) MANY_ROUNDS else 3

    fun acts(action: String, screen: CompressedScreen?) {
        onScreen += on(action, screen, ScreenJournal::exactPrint)
        onAlike += on(action, screen, ScreenJournal::fingerprint)
    }

    /** Doing [action] on [screen] would go round once too often. */
    fun circles(action: String, screen: CompressedScreen?): Boolean =
        rounds(onScreen + on(action, screen, ScreenJournal::exactPrint)) >= tooMany ||
            rounds(onAlike + on(action, screen, ScreenJournal::fingerprint)) >= tooManyAlike

    /** The last step closed the last round that is let through. */
    fun nearlyCircles(): Boolean = rounds(onScreen) == tooMany - 1 || rounds(onAlike) == tooManyAlike - 1

    private fun on(action: String, screen: CompressedScreen?, print: (CompressedScreen) -> Int) = "$action@${screen?.let(print) ?: 0}"

    /** The person added [instruction]: counting starts again, with its number if it names one. */
    fun instructed(instruction: String) {
        asked = AskedCount.of(instruction) ?: asked.takeIf { done.isEmpty() }
        done.clear()
        onScreen.clear()
        onAlike.clear()
        manyAsked = manyAsked || MANY.containsMatchIn(instruction)
    }

    fun did(action: String) {
        done += action
    }

    /** To read with the result of the last step; null when there is nothing to say. */
    fun note(): String? {
        val n = rounds(done)
        val count = asked
        if (count != null) {
            if (n < maxOf(count.from, 2)) return null
            return "# Count\nThe same steps have now been done $n times in a row. The user asked for $count. Check how many " +
                "really went by (a tall post can take more than one scroll). When that many did, stop and finish: do not go past it."
        }
        if (n < EVERY || n % EVERY != 0) return null
        return "# Count\nThe same steps have now been done $n times in a row. Go on only while they still bring what the user " +
            "asked for. If they named no amount, this is enough: finish and say what you did."
    }

    /** The result to give instead of doing [action] once more; null when it may run. */
    fun refusal(action: String): String? {
        val count = asked ?: return null
        val most = count.to * TALL + 2
        if (rounds(done + action) <= most) return null
        return "NOT RUN: enough. These steps ran $most times in a row and the user asked for $count. Finish now and say what you did."
    }

    companion object {
        /** Without a number asked for, a word about it this often. */
        const val EVERY = 6

        /** Rounds on screens that differ in digits only, for a request about many things. */
        const val MANY_ROUNDS = 10

        /** The request is about many things or says to repeat, so steps that look alike may be right. */
        private val MANY = Regex(
            "\\b(\\d+|two|three|four|five|ten) times\\b|\\b(repeat|again|each|every|all (the|of)|one by one|keep)\\b",
            RegexOption.IGNORE_CASE,
        )

        /** Screens one post may take. */
        const val TALL = 3

        private fun args(call: InputItem.FunctionCall): JsonObject? =
            runCatching { Json.parseToJsonElement(call.argumentsJson) as? JsonObject }.getOrNull()

        private fun JsonObject.number(key: String): Int? = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt()

        /** The step as the loop checks and the pilot read it: [description] with its way or its place, so up is not down. */
        fun nameOf(call: InputItem.FunctionCall, description: String): String {
            val args = args(call) ?: return description
            val detail = when (call.name) {
                "scroll" -> (args["direction"] as? JsonPrimitive)?.content
                "pinch" -> (args["zoom"] as? JsonPrimitive)?.content
                "swipe" -> way(args)
                "tap", "long_press" -> if (args.number("index") == null && args.number("x") != null) "${args.number("x")}, ${args.number("y")}" else null
                "touch_path" -> (args["strokes"] ?: args["shape"])?.toString()?.take(PATH_CHARS)
                else -> null
            } ?: return description
            return "$description ($detail)"
        }

        /** Which way a swipe's finger went, one of eight. */
        private fun way(args: JsonObject): String? {
            val dx = (args.number("x2") ?: return null) - (args.number("x1") ?: return null)
            val dy = (args.number("y2") ?: return null) - (args.number("y1") ?: return null)
            val across = if (dx < 0) "left" else "right"
            val along = if (dy < 0) "up" else "down"
            return when {
                abs(dx) > 2 * abs(dy) -> across
                abs(dy) > 2 * abs(dx) -> along
                else -> "$along $across"
            }
        }

        private const val PATH_CHARS = 80
        private val BY_EYE = setOf("tap", "long_press", "swipe", "pinch", "touch_path")

        /** Aimed at a point of the picture. What it does may show there only: a game's list of elements never changes. */
        fun byEye(call: InputItem.FunctionCall): Boolean = call.name in BY_EYE && args(call)?.number("index") == null

        /** The last [most] steps of [trail], a step done several times in a row on one line with how often. */
        fun compact(trail: List<String>, most: Int): List<String> {
            val lines = ArrayList<Pair<String, Int>>()
            for (step in trail) {
                val last = lines.lastOrNull()
                if (last?.first == step) lines[lines.size - 1] = step to last.second + 1 else lines += step to 1
            }
            return lines.takeLast(most).map { (step, n) -> if (n > 1) "$step — $n times in a row" else step }
        }

        /**
         * How many times the end of [trail] repeats one block of 1 to 4 steps back to back (1 when it does not).
         * [A, B, A, B, A, B] is 3 rounds of [A, B].
         */
        fun rounds(trail: List<String>): Int {
            var best = 1
            for (k in 1..4) {
                if (trail.size < 2 * k) break
                val block = trail.subList(trail.size - k, trail.size)
                var rounds = 1
                var end = trail.size - k
                while (end - k >= 0 && trail.subList(end - k, end) == block) { rounds++; end -= k }
                if (rounds > best) best = rounds
            }
            return best
        }
    }
}
