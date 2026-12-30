package com.phoneuse.voice

/**
 * Which language is being spoken in one dictation. The model that hears words takes exactly one language; another small
 * one ([SpeechEngine.languages]) says how much the speech so far sounds like each. This decides when that is enough to
 * go by. The languages someone is known to speak ([likely]) are told apart by whichever is likelier. Any other has to
 * outweigh all of those together: related languages share the score, so Telugu heard for the first time looks like some
 * Telugu, some Kannada, some Tamil, and very little English.
 *
 * [start] is what the dictation begins with, [chosen] the only possible ones when the person named them, [around] those
 * spoken where the phone is: among related languages, the likelier guess. [here] says whether a language's voice is on the
 * phone. Plain JVM code.
 *
 * The numbers are from 40 recordings each of 14 languages and 100 of Indian English (native/speech/bench, the
 * "languages" job). Short commands are the hard part. After two seconds, a language they named is told from English in
 * nine of ten; one never heard before is found about two times in three.
 */
internal class LanguagePick(start: String, private val chosen: List<String>, likely: Set<String>, private val around: Set<String> = emptySet(), private val here: (String) -> Boolean = { true }) {
    private val own = likely + chosen + start

    /** What the dictation is heard as now. */
    var language = start
        private set

    /** The words so far are worth showing: they are in the likeliest language, though it may still turn out another. Or it takes so long that they show anyway. */
    var shows = false
        private set

    /** Known, and not just assumed. */
    var sure = false
        private set
    private var next = Int.MAX_VALUE
    private var tries = 0

    /** Speech began, [samples] into the recording. */
    fun from(samples: Int) {
        next = samples + EVERY[0]
    }

    /** Time to ask again. */
    fun due(samples: Int): Boolean = !sure && samples >= next

    /** Takes what was [heard] of the first [samples]; a language to go over to, or null to go on in this one. */
    fun hear(heard: String?, samples: Int): String? {
        tries++
        next = if (tries < EVERY.size) samples + EVERY[tries] else Int.MAX_VALUE
        if (next == Int.MAX_VALUE) shows = true
        return decide(heard, last = false)
    }

    /** All was said: a language to hear it in instead, or null. */
    fun end(heard: String?): String? = if (sure) null else decide(heard, last = true)

    private fun decide(heard: String?, last: Boolean): String? {
        val line = heard?.split(' ') ?: return null
        val seconds = line[0].toFloatOrNull() ?: return null
        val theirs = mutableMapOf<String, Float>()
        val others = mutableMapOf<VoicePacks.Voice, Float>()
        for (entry in line.drop(1)) {
            val voice = VoicePacks.packFor(entry.substringBefore('=')) ?: continue
            if (chosen.isNotEmpty() && voice.language !in chosen) continue
            val score = entry.substringAfter('=').toFloatOrNull() ?: continue
            // English spoken with an accent sounds a little like the speaker's first language.
            if (voice.language in own) theirs.merge(voice.language, if (voice.language == "en") score * ENGLISH else score, Float::plus)
            else others.merge(voice, score, Float::plus)
        }
        val known = theirs.values.sum() + 1e-4f
        val new = others.values.sum()
        if (new > known * if (last) NEW_AT_END else NEW) {
            // One word is easily taken for another language.
            if (if (last) seconds < NEW_SECONDS_AT_END && new < known * NEW_WHEN_SHORT else seconds < NEW_SECONDS) return null
            // One model hears a group of related languages, so it is the group that has to be clear.
            val guesses = others.mapValues { (voice, score) -> if (voice.language in around) score * AROUND else score }
            val group = guesses.entries.groupBy({ it.key.pack }, { it.value }).maxBy { it.value.sum() }
            if (group.value.sum() < guesses.values.sum() * GROUP) return null
            return go(guesses.filterKeys { it.pack == group.key }.maxBy { it.value }.key.language, true)
        }
        val (code, score) = theirs.maxByOrNull { it.value } ?: return null
        // The first half second alone is easily mistaken.
        val clear = score / known >= (if (seconds < EARLY_SECONDS) SURE_EARLY else SURE) && new <= known
        if (clear || last) return go(code, clear)
        // Not certain, but good enough to show, and to go over to another of theirs: it keeps asking.
        if (new > known * NEW_AT_END) return null
        if (code == language) shows = true
        if (code == language || seconds < EARLY_SECONDS || score / known < LEANS || !here(code)) return null
        shows = true
        language = code
        return code
    }

    private fun go(code: String, clear: Boolean): String? {
        sure = clear
        shows = true
        return if (code == language) null else code.also { language = it }
    }

    private companion object {
        /**
         * When it asks, in samples after speech began and then after each try: from about half a second on, twice a
         * second, and once more after five. Asking takes a middling phone 10 to 60 ms.
         */
        val EVERY = intArrayOf(9_600, 8_000, 8_000, 8_000, 8_000, 8_000, 32_000)
        const val EARLY_SECONDS = 1f
        const val SURE_EARLY = 0.97f
        const val LEANS = 0.7f
        const val ENGLISH = 2f
        const val SURE = 0.92f

        /** How many times likelier another language is than all of theirs, while they speak and when they are done. */
        const val NEW = 30f
        const val NEW_AT_END = 5f
        const val NEW_SECONDS = 2f
        const val NEW_SECONDS_AT_END = 1.5f
        const val NEW_WHEN_SHORT = 10f
        const val GROUP = 0.4f
        const val AROUND = 5f
    }
}
