package com.phoneuse.memory

/**
 * A flow that worked, kept to be replayed in one step (see docs/superpowers/specs/2026-12-08-app-routes-design.md).
 * [actions] is a JSON array of `batch` steps naming elements by label, with typed text as `{{n}}` slots ([slots] of
 * them); [task] is a short summary of what it does (never the user's message), [outline] its steps on one line.
 */
data class AppRoute(
    val id: Long,
    val task: String,
    val actions: String,
    val slots: Int,
    val outline: String,
    val uses: Int,
    val fails: Int,
    val createdAt: Long,
)

interface AppRouteStore {
    /**
     * Stores a route; one with the same task replaces the older one. At most [MAX_ROUTES] are kept: the ones saved
     * or last replayed longest ago go first.
     */
    suspend fun addRoute(task: String, actions: String, slots: Int, outline: String): Long

    /** The [n] routes that best match [query], by the terms they share; routes sharing none are left out. */
    suspend fun topRoutes(query: String, n: Int = 3): List<AppRoute>

    suspend fun route(id: Long): AppRoute?

    /** Records a replay: success resets the failures, a failure counts one, and [MAX_FAILS] in a row deletes it. */
    suspend fun routeResult(id: Long, ok: Boolean)

    companion object {
        const val MAX_ROUTES = 60
        const val MAX_FAILS = 2
        const val MAX_TASK = AppTipStore.MAX_TASK
        const val MAX_OUTLINE = 300
    }
}

object AppRoutes {
    /** Words that almost any request or route has, so sharing them says nothing about being the same task. */
    private val COMMON = setOf(
        "open", "opened", "opening", "app", "apps", "tap", "tapped", "scroll", "scrolled", "scrolling", "swipe", "type", "typed",
        "down", "up", "left", "right", "go", "went", "show", "find", "found", "text", "page", "screen", "button", "list", "phone",
        "my", "me", "you", "your", "for", "on", "at", "it", "this", "that", "with", "from", "into", "inside", "then", "only", "not",
        "please", "can", "do", "done", "all", "com", "www", "https", "열기", "열어줘", "눌러줘", "스크롤",
    )

    /** The tool names an outline is made of ("open_app Contacts → tap Search"): no words of the task. */
    private val TOOL = Regex("\\b(open_app|open_uri|long_press|type_text|press_key|tap|scroll|swipe)\\b")

    /**
     * Ranks [routes] for [query] by the telling words their task and outline share with it. Too few of them, left out:
     * on the phone "Open w3schools… and scroll down" was offered, and ran, a route through the contacts, which had
     * only "open_app" and "scroll" in common with it.
     */
    fun rank(query: String, routes: List<AppRoute>, n: Int): List<AppRoute> {
        val terms = MemoryText.terms(query) - COMMON
        return routes
            .map { r ->
                val words = MemoryText.terms(r.task + " " + r.outline.replace(TOOL, " ")) - COMMON
                val shared = terms.count { t -> words.any { it.startsWith(t) || t.startsWith(it) } }
                val own = (MemoryText.terms(r.task) - COMMON).size.coerceAtLeast(1)
                r to if (shared * 4 >= minOf(terms.size, own)) shared else 0
            }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<AppRoute, Int>> { it.second }.thenByDescending { it.first.createdAt }.thenByDescending { it.first.id })
            .take(n)
            .map { it.first }
    }

    /** The note added to the model input when routes match the request; null when none do. */
    fun note(routes: List<AppRoute>): String? {
        if (routes.isEmpty()) return null
        return buildString {
            append("[Saved routes] Flows that worked before. run_route replays one in a single step. Use one only when it does just what is asked now, in the same app; else ignore them. Give texts for its ")
            append("slots in order ({{1}} first). If it stops partway, carry on from the screen it returns.")
            for (r in routes) {
                append("\n- id ").append(r.id).append(": ").append(r.task)
                if (r.slots > 0) append(" (").append(r.slots).append(if (r.slots == 1) " text)" else " texts)")
                append(" · ").append(r.outline)
            }
        }
    }
}
