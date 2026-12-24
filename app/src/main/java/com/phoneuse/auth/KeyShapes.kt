package com.phoneuse.auth

/**
 * What API keys look like, in one place: a key taken from the clipboard and a key hidden from the model are found by the
 * same rule, so a new format can never be accepted by one and shown by the other.
 */
object KeyShapes {
    /** Google AI Studio's keys: "AQ." and a long tail since May 2026 ("auth keys"), "AIza" and 35 more before that. */
    private const val GOOGLE = """AIza[0-9A-Za-z_\-]{35}|\bAQ\.[0-9A-Za-z_\-]{20,}(?:\.[0-9A-Za-z_\-]+)*"""

    /** OpenAI's and Anthropic's (sk-…), and xAI's. */
    private const val OTHERS = """\bsk-[A-Za-z0-9_\-]{20,}|\bxai-[A-Za-z0-9_\-]{20,}"""

    private val google = Regex(GOOGLE)
    private val any = Regex("$GOOGLE|$OTHERS")

    /** The Gemini key in [text] (what was copied may have words or spaces around it), or null. */
    fun geminiKey(text: String): String? = google.find(text)?.value

    /** True when [text] holds something that looks like an API key. */
    fun hasKey(text: String): Boolean = any.containsMatchIn(text)

    /** [text] with every key in it replaced by [mark]. */
    fun hide(text: String, mark: String): String = any.replace(text, mark)

    /** A key as it may be shown: enough of both ends to recognise it, never the middle. */
    fun masked(key: String): String = if (key.length < 16) "••••" else key.take(6) + "•".repeat(12) + key.takeLast(4)
}
