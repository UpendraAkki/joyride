package com.phoneuse.app

import com.phoneuse.i18n.tr
import com.phoneuse.risk.RiskCategory
import com.phoneuse.ui.chat.confirmCopy
import kotlinx.coroutines.CancellationException

/**
 * Says what a card asks, for someone who has answers read aloud: who can't read the answer can't read the question
 * either, and would say yes to words they never saw.
 */
object AskAloud {
    /** Speaks if the person wants it and the moment allows it; set by AgentRunner. Null (in tests): nothing is said. */
    @Volatile var say: (suspend (String) -> Unit)? = null

    /** An approval: the question, then the message or what would change. */
    fun words(category: RiskCategory, summary: String): String {
        val copy = confirmCopy(category, summary)
        return short(copy.question + "\n" + copy.details.joinToString("\n"))
    }

    /** A question and the answers to pick from. */
    fun words(question: String, options: List<String>): String = short(question + "\n" + options.joinToString(", "))

    /** Waits for [answer] to the card that asks [words], which are being said meanwhile; the answer ends the speaking. */
    suspend fun during(words: String, answer: suspend () -> String): String {
        val say = say ?: return answer()
        try {
            say(words)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A phone without a voice, or settings that can't be read: the card is on the screen all the same.
        }
        return try {
            answer()
        } finally {
            ReadAloud.stop()
        }
    }

    private const val MAX = 600

    private fun short(text: String): String {
        val t = text.trim()
        if (t.length <= MAX) return t
        val cut = t.lastIndexOf(' ', MAX).takeIf { it > MAX / 2 } ?: MAX
        return t.substring(0, cut) + "… " + tr("The rest is on the screen.", "나머지는 화면에 있어요.")
    }
}
