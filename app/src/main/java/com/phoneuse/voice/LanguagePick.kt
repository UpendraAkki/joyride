package com.phoneuse.voice

/**
 * Which language is being spoken in one dictation. The model that hears words takes exactly one language; another small
 * one ([SpeechEngine.languages]) says how much the speech so far sounds like each. This decides when that is enough to
 * go by. Someone's own languages ([likely]) need less than one they were never heard in: an accent sounds a little like
 * the speaker's other language, and a wrong switch costs more than a moment's wait.
 *
 * [start] is what the dictation begins with, [chosen] the only possible ones when the person named them. Plain JVM code.
 */
internal class LanguagePick(start: String, private val chosen: List<String>, private val likely: Set<String>) {
    /** What the dictation is heard as now. */
    var language = start
        private set

    /** The language is known, or it takes so long that the words show anyway. */
    var settled = false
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
        if (next == Int.MAX_VALUE) settled = true
        val (code, share, seconds) = best(heard) ?: return null
        val mine = code == language || code in likely
        if (share < (if (mine) SURE else SURE_OF_NEW) || !mine && seconds < NEW_SECONDS) return null
        sure = true
        settled = true
        return go(code)
    }

    /** All was said: a language to hear it in instead, or null. */
    fun end(heard: String?): String? {
        if (sure) return null
        val (code, share, seconds) = best(heard) ?: return null
        val mine = code == language || code in likely
        if (share < (if (mine) END else SURE_OF_NEW) || !mine && seconds < NEW_SECONDS) return null
        sure = share >= SURE
        return go(code)
    }

    private fun go(code: String): String? = if (code == language) null else code.also { language = it }

    private data class Best(val code: String, val share: Float, val seconds: Float)

    private fun best(heard: String?): Best? {
        val line = heard?.split(' ') ?: return null
        val seconds = line[0].toFloatOrNull() ?: return null
        val scores = mutableMapOf<String, Float>()
        for (entry in line.drop(1)) {
            val code = VoicePacks.packFor(entry.substringBefore('='))?.language ?: continue
            if (chosen.isNotEmpty() && code !in chosen) continue
            val weight = if (code == language || code in likely) OWN else 1f
            scores[code] = (scores[code] ?: 0f) + (entry.substringAfter('=').toFloatOrNull() ?: 0f) * weight
        }
        val all = scores.values.sum()
        val top = scores.maxByOrNull { it.value } ?: return null
        return if (all > 0f) Best(top.key, top.value / all, seconds) else null
    }

    companion object {
        /** When it asks, in samples after speech began and then after each try: about 1, 1.8, 3 and 5 seconds. */
        private val EVERY = intArrayOf(17_600, 12_800, 19_200, 32_000)

        /** How much more likely one of their own languages is than any other. */
        const val OWN = 5f
        const val SURE = 0.85f
        const val SURE_OF_NEW = 0.9f
        const val NEW_SECONDS = 1.5f
        const val END = 0.5f
    }
}
