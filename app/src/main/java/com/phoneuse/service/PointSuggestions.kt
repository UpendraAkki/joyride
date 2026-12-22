package com.phoneuse.service

import com.phoneuse.agent.PilotQuestion
import com.phoneuse.i18n.tr

/** What is under the point cursor, as far as the suggestions need it. [words]: its text or description, if any. */
internal data class PointTarget(val words: String?, val tappable: Boolean, val editable: Boolean, val picture: Boolean)

/**
 * One suggestion under the point bar: [label] on the chip; a tap asks [prompt] about the pointed thing, or, when [act],
 * hands [prompt] to the agent to do ([DO_IT] works out what to do first).
 */
internal data class Suggestion(val key: String, val label: String, val prompt: String, val act: Boolean = false)

/**
 * The few things worth asking about what the cursor points at. The code proposes them from the kind of thing it is;
 * the free decision model, where there is one, picks the most useful for this screen and answer. At most [MAX] show:
 * enough to help, never a menu.
 */
internal object PointSuggestions {
    const val MAX = 2
    const val DO_IT = "do_it"
    /** Below this the decision model's pick is no better than the code's own order. */
    const val PICK_CONFIDENCE = 0.35
    const val QUESTION = "best"

    fun candidates(t: PointTarget, answered: Boolean): List<Suggestion> {
        val words = t.words?.trim()?.replace(Regex("\\s+"), " ")?.take(60)?.takeIf { it.isNotEmpty() }
        val out = mutableListOf<Suggestion>()
        when {
            t.editable -> out += Suggestion("write", tr("What should I write here?", "여기에 뭐라고 쓰면 돼요?"), "What should I write in this field?")
            t.picture || words == null -> out += Suggestion("what", tr("What is this?", "이게 뭐예요?"), "What is this?")
            t.tappable -> out += Suggestion("tap_effect", tr("What does this do?", "이건 뭘 해요?"), "What happens if I tap this?")
            else -> out += Suggestion("meaning", tr("Explain this simply", "쉽게 설명해 줘"), "Explain this simply.")
        }
        if (t.tappable && words != null && !t.editable) {
            out += Suggestion("tap", tr("Tap it for me", "대신 눌러 줘"), "Tap “$words”.", act = true)
        }
        if (answered) out += Suggestion("more", tr("Tell me more", "더 알려 줘"), "Tell me more about this.")
        out += Suggestion("screen", tr("Sum up this screen", "이 화면 요약해 줘"), "Sum up what's on this screen in a few sentences.")
        out += Suggestion(DO_IT, tr("Do it for me", "대신 해 줘"), "", act = true)
        return out
    }

    /**
     * The chips to show: the decision model's [picked] key first (when sure enough), then the code's best one of the
     * other kind (an action after a question, a question after an action), so the two offer different things.
     */
    fun choose(candidates: List<Suggestion>, picked: String?, confidence: Double): List<Suggestion> {
        if (candidates.isEmpty()) return emptyList()
        val first = candidates.firstOrNull { it.key == picked && confidence >= PICK_CONFIDENCE } ?: candidates.first()
        // "Do it for me" is only a fallback second chip: it costs a call to work out what to do.
        val second = candidates.firstOrNull { it != first && it.act != first.act && it.key != DO_IT }
            ?: candidates.firstOrNull { it != first && it.key != DO_IT }
        return listOfNotNull(first, second).take(MAX)
    }

    /** What the decision model reads: the pointed thing, the last answer (if any) and the screen's text. */
    fun input(pointing: String, lastAnswer: String?, screen: String): String = buildString {
        append("A person is pointing at something on their phone screen with a cursor, to ask about it or get help with it.\n\n")
        append("Pointing at: ").append(pointing.take(300)).append("\n\n")
        lastAnswer?.takeIf { it.isNotBlank() }?.let { append("The assistant just told them:\n").append(it.take(800)).append("\n\n") }
        append("The screen's text:\n").append(screen.take(6_000))
    }

    fun question(candidates: List<Suggestion>): Map<String, PilotQuestion> = mapOf(
        QUESTION to PilotQuestion(
            "Which one suggestion would help this person most as their next tap, given what they point at and what " +
                "they were just told? Prefer the one they would most likely want; avoid repeating what was already answered.",
            candidates.associate { s ->
                s.key to when {
                    s.key == DO_IT -> "Do whatever the pointed thing or the talk so far calls for, on the phone"
                    s.act -> "Do it for them: ${s.prompt}"
                    else -> "Ask: ${s.prompt}"
                }
            },
        ),
    )
}
