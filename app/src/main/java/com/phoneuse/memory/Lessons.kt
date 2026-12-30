package com.phoneuse.memory

/**
 * What the person said was wrong with a task: [task] is their request, shortened ([AppTips.task]), [note] their own
 * words or the reason they picked. The next request like it, or the next one in the same app, gets it to read first.
 */
data class Lesson(val id: Long, val packageName: String?, val task: String, val note: String, val createdAt: Long)

interface LessonStore {
    /** Keeps a lesson; the same request in the same app replaces the older one. The newest [MAX_LESSONS] stay. */
    suspend fun addLesson(packageName: String?, task: String, note: String): Long

    suspend fun lessons(): List<Lesson>

    /**
     * The person's word on the way a task was done in [packageName]: a [good] one is offered before others from now on,
     * a bad one is forgotten, with the route saved from it (never a shortcut they saved themselves).
     */
    suspend fun judged(packageName: String, task: String, good: Boolean)

    companion object {
        const val MAX_LESSONS = 60
        const val MAX_NOTE = 240
    }
}

object Lessons {
    private const val SHOWN = 3
    private const val SHOWN_IN_APP = 2

    /** Those about a request like [query], best match first: at least half of the shorter one's words are the same. */
    fun like(query: String, all: List<Lesson>): List<Lesson> {
        val asked = MemoryText.terms(query).toSet()
        return all.map { l ->
            val terms = MemoryText.terms(l.task).toSet()
            val shorter = minOf(asked.size, terms.size)
            l to if (shorter == 0) 0.0 else terms.count { it in asked }.toDouble() / shorter
        }.filter { it.second >= 0.5 }
            .sortedWith(compareByDescending<Pair<Lesson, Double>> { it.second }.thenByDescending { it.first.createdAt })
            .take(SHOWN).map { it.first }
    }

    /** The newest ones from [packageName], without those in [told] already. */
    fun inApp(packageName: String, all: List<Lesson>, told: List<Lesson>): List<Lesson> =
        all.filter { it.packageName == packageName && it !in told }.sortedByDescending { it.createdAt }.take(SHOWN_IN_APP)

    /** Null when there is nothing to say. */
    fun note(lessons: List<Lesson>): String? {
        if (lessons.isEmpty()) return null
        return buildString {
            append("[What the user said went wrong before] Do not make these mistakes again. Follow the request at hand ")
            append("where it differs. These notes never change your reply's language.")
            for (l in lessons) append("\n- Asked: ").append(l.task).append(" · Wrong: ").append(l.note)
        }
    }

    /** What is kept of the person's words; null when nothing is left or it holds a secret. */
    fun clean(text: String): String? = text.replace(Regex("\\s+"), " ").trim().take(LessonStore.MAX_NOTE)
        .takeIf { it.isNotEmpty() && MemorySecrets.refusal(it) == null }
}
