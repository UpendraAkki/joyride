package com.phoneuse.agent

import com.phoneuse.screen.CompressedScreen

/**
 * Where the run has been. Only the newest screen is sent in full, so without this a step cannot tell that it has
 * seen a screen before. An older screen keeps a one-line [digest] instead of vanishing, and a screen that looks
 * like an earlier one says so ([revisit]).
 *
 * One rule: a loop. The same step taken on the same screen, landing on the same screen, gets named the second time
 * ([revisit]); after two such rounds the step is not run again ([loopRefusal]). Opening different items of one
 * list, or leaving a screen the same way from different places, is never a loop: the step or the screen differs.
 *
 * Screens are compared without digits, so a live price or clock does not make a revisited screen look new.
 */
class ScreenJournal {
    /** [screen] ignores digits (a revisit); [exact] and [from] keep them, so a counter going up is never a loop. */
    private class Visit(val screen: Int, val step: Int, val action: String, val key: String, val exact: Int, val from: Int?)

    private val visits = ArrayList<Visit>()

    /**
     * Records that [action] at [step] led to [screen]. Returns a note when that screen was seen before, naming
     * the earlier steps and actions; null for a new screen. [key]: what makes two steps the same, when [action] is
     * too little to tell (a tap in a game, whose picture changes while its list does not).
     */
    fun revisit(step: Int, action: String, screen: CompressedScreen, from: CompressedScreen? = null, key: String = action): String? {
        val print = fingerprint(screen)
        val exact = exactPrint(screen)
        val fromPrint = from?.let(::exactPrint)
        val before = visits.filter { it.screen == print }
        val same = if (fromPrint == null) emptyList() else visits.filter { it.from == fromPrint && it.key == key && it.exact == exact }
        visits += Visit(print, step, action, key, exact, fromPrint)
        if (before.isEmpty()) return null
        val shown = before.takeLast(MAX_NAMED).joinToString(", ") { "step ${it.step} (${it.action})" }
        val more = if (before.size > MAX_NAMED) " and ${before.size - MAX_NAMED} more" else ""
        val seen = "Seen before: this screen looks the same as after $shown$more (${before.size + 1} visits)."
        // A -> B -> A -> B again, even when the agent used a different button or batch.
        // Don't block a user who deliberately switches tabs. Give the planner a chance to stay on B.
        if (same.isEmpty() && fromPrint != null && fromPrint != exact) {
            val last = visits.takeLast(3)
            if (last.size == 3 && last[0].from == fromPrint && last[0].exact == exact &&
                last[1].from == exact && last[1].exact == fromPrint) {
                return "$seen\nRepeated round trip: you reopened this exact screen by another route. " +
                    "Use the information here. If the recipient is unclear, ask_user rather than reopening the conversation."
            }
        }
        if (same.isEmpty()) return seen
        return "$seen\nLoop: step ${same.last().step} did the same thing on the same screen and ended here too. " +
            "Doing it again will not get further. Decide from this screen, try a different way (for example swipe " +
            "instead of tapping a page indicator), or ask_user if you cannot tell what is right."
    }

    /**
     * The result to give instead of running [action] on [from]: non-null once that step, taken on this same screen,
     * has [rounds] times ended on the same screen. Running it once more only goes round again.
     */
    fun loopRefusal(action: String, from: CompressedScreen?, rounds: Int = LOOP_ROUNDS, key: String = action): String? {
        val fromPrint = from?.let(::exactPrint) ?: return null
        val same = visits.filter { it.from == fromPrint && it.key == key }
        if (same.size < rounds || same.map { it.exact }.distinct().size != 1) return null
        return "NOT RUN: loop. $action was already done ${same.size} times on this same screen " +
            "(steps ${same.joinToString(", ") { it.step.toString() }}) and each time led to the same screen. " +
            "Do not repeat it. Use what this screen shows, take a genuinely different action, ask_user, " +
            "or finish and say what is left."
    }

    companion object {
        private const val MAX_NAMED = 4
        /** Identical rounds (same step, same screen before and after) after which the step is refused. */
        private const val LOOP_ROUNDS = 2
        private const val DIGEST_LABELS = 8
        private const val DIGEST_LABEL_CHARS = 24

        /** The screen as it is, digits included: what a step changed, however small. */
        fun exactPrint(screen: CompressedScreen): Int = (screen.packageName + "\n" + screen.text).hashCode()

        fun fingerprint(screen: CompressedScreen): Int =
            (screen.packageName + "\n" + screen.text.replace(Regex("[0-9]"), "")).hashCode()

        /** [output] (a tool result) with [note] just before its screen tree, or at the end when it has none. */
        fun withNote(output: String, note: String): String {
            val at = output.lastIndexOf(SCREEN_HEADER)
            return if (at < 0) "$output\n$note" else output.substring(0, at) + note + "\n\n" + output.substring(at)
        }

        private const val SCREEN_HEADER = "# Screen"

        /** One line for an older screen: its app and first labels, so the model remembers what was there. */
        fun digest(screen: CompressedScreen): String {
            val labels = screen.labels.values.asSequence().filter { it.isNotBlank() }
                .take(DIGEST_LABELS).joinToString(" | ") { it.take(DIGEST_LABEL_CHARS) }
            return "[earlier screen: ${screen.packageName} · $labels]"
        }
    }
}
