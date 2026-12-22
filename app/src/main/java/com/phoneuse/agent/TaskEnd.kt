package com.phoneuse.agent

/** What the screen does once a task is done, as the decision model chose it. The app's settings and rules apply it. */
enum class EndChoice {
    /** Keep the cursor on screen with the follow-up question and a reply bar, until the user answers or closes it. */
    ASK,

    /** Go back to the DoThis bot chat. */
    BACK,

    /** Leave the user in the app they are in; the cursor shows the reply for a moment, then goes. */
    STAY,
}

/**
 * The decision model's question at the end of a task. It goes in the same free decision request as the finish review
 * when there is one, so it never adds a call of the main model.
 */
internal object EndQuestion {
    const val NAME = "end"

    /** Below this the app's own rule decides (see app/EndOfTask). */
    const val CONFIDENCE = 0.60

    /** Without a follow-up question there is nothing to ask, so only back and stay are offered. */
    fun questions(hasFollowUp: Boolean): Map<String, PilotQuestion> = mapOf(
        NAME to PilotQuestion(
            "The assistant is done; its reply shows on a small card over the phone screen. What should happen next?",
            buildMap {
                if (hasFollowUp) {
                    put(
                        "ask",
                        "Keep the card on screen with the assistant's follow-up question: there is something the user " +
                            "should answer, decide, change or do next with the assistant",
                    )
                }
                put(
                    "back",
                    "Go back to the assistant's chat: nothing on this screen matters to the user now, they do not need " +
                        "to stay here to act",
                )
                put(
                    "stay",
                    "Leave the user on this screen: they will likely use, watch, read or act on it now",
                )
            },
        ),
    )

    fun choice(reply: PilotReply?): EndChoice? {
        val a = reply?.answers?.get(NAME) ?: return null
        if (a.confidence < CONFIDENCE) return null
        return when (a.choice) {
            "ask" -> EndChoice.ASK
            "back" -> EndChoice.BACK
            "stay" -> EndChoice.STAY
            else -> null
        }
    }
}

/**
 * finish's follow-up question as the user will see it. The model offers one with nearly every reply (finish requires
 * the field) and the decision model chooses whether the card asks it. A generic offer ("Anything else?", "Let me know
 * if you need more help") invites nothing a chat does not already, so it is dropped: only a real next step is asked.
 */
internal object FollowUp {
    const val MAX_CHARS = 200

    fun clean(text: String?): String? {
        val q = text?.replace(Regex("\\s+"), " ")?.trim()?.trim(*QUOTES)?.trim()?.take(MAX_CHARS)?.ifBlank { null } ?: return null
        // No question at all: quote marks or dashes only (the model wrote `""` for none), or a word for none.
        if (q.count { it.isLetter() } < MIN_LETTERS || NONE.matches(q.lowercase())) return null
        return q.takeUnless { FILLER.containsMatchIn(it.lowercase()) }
    }

    private const val MIN_LETTERS = 2
    private val QUOTES = charArrayOf('"', '\'', '`', '\u201C', '\u201D', '\u2018', '\u2019')
    private val NONE = Regex("""(?:none|null|nil|n/?a|nothing|empty|no follow[- ]?up)[.!]?""")

    private val FILLER = Regex(
        """\banything else\b|^anything more\b|^let me know if|^how (?:else )?can i (?:help|assist)""" +
            """|^(?:do you )?need (?:any )?(?:more |further |other )?help\b|^(?:can|may|could|shall) i help (?:you )?with anything""" +
            """|더 (?:도와|필요)|다른 (?:도움|건)""",
    )
}

/**
 * A reply that slipped into Korean although the user wrote in another language: tool results, app text and old
 * notes can pull a light model into Korean. Code catches it, so it costs a call only when it happens.
 */
internal object ReplyLanguage {
    const val NOTE = "Not finished: your reply is in Korean, but the user wrote in another language. Write the same " +
        "reply again in the language of the user's latest message."

    private fun hangul(c: Char) = c in '\uAC00'..'\uD7A3' || c in '\u1100'..'\u11FF' || c in '\u3130'..'\u318F'

    /**
     * True when [userWords] has a few letters, none of them Korean, and most letters of [reply] are Korean. A word or
     * two too short to tell the language by ("ok", an emoji) never counts.
     */
    fun slippedIntoKorean(userWords: String, reply: String): Boolean {
        if (userWords.count { it.isLetter() } < MIN_USER_LETTERS || userWords.any(::hangul)) return false
        val letters = reply.filter { it.isLetter() }
        if (letters.length < MIN_LETTERS) return false
        return letters.count(::hangul) * 2 > letters.length
    }

    private const val MIN_LETTERS = 4
    private const val MIN_USER_LETTERS = 3
}
