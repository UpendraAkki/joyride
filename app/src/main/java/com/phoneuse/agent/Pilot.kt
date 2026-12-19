package com.phoneuse.agent

import com.phoneuse.model.InputItem
import com.phoneuse.screen.CompressedScreen

/** One answer of the pilot: the option it chose and how sure it is (0..1). */
data class PilotAnswer(val choice: String, val confidence: Double)

/** All answers of one request, and what the request cost. */
data class PilotReply(val answers: Map<String, PilotAnswer>, val inputTokens: Int, val millis: Long)

/**
 * A very cheap decision model: it reads [input] once and answers every question in [questions] (question name to
 * its instructions and options) in the same request, with no written output.
 */
fun interface Pilot {
    suspend fun decide(input: String, questions: Map<String, PilotQuestion>): PilotReply
}

data class PilotQuestion(val instructions: String, val options: Map<String, String>)

/** A step the pilot is sure enough about to take without asking the main model. */
data class PilotMove(val call: InputItem.FunctionCall, val confidence: Double)

/**
 * Turns a screen into pilot questions and its answers into one safe step. The pilot only ever taps a listed
 * element, scrolls down, goes back or waits: typing, opening apps, answering and finishing stay with the main model,
 * and every step it takes still passes the same risk checks and confirmation cards as any other.
 */
internal object PilotMoves {
    const val NEXT = "next"
    const val STATE = "state"
    const val OTHER = "other"
    private const val SCROLL = "scroll_down"
    private const val BACK = "back"
    private const val MAX_OPTIONS = 160
    /** How sure the pilot must be of the action, and that the screen is ready and the task still open. */
    const val ACT_CONFIDENCE = 0.80
    const val STATE_CONFIDENCE = 0.60
    const val LOADING_CONFIDENCE = 0.75
    private const val LOADING_WAIT_MS = 900

    fun input(task: String, trail: List<String>, thought: String?, screen: CompressedScreen): String = buildString {
        append("An assistant is operating an Android phone for its user, one action at a time.\n\n")
        append("The user's request:\n").append(task.take(1500)).append("\n\n")
        if (trail.isNotEmpty()) {
            append("Actions taken so far, oldest first:\n")
            trail.takeLast(10).forEach { append("- ").append(it.take(160)).append('\n') }
            append('\n')
        }
        thought?.takeIf { it.isNotBlank() }?.let { append("The assistant's latest note:\n").append(it.take(600)).append("\n\n") }
        append("The screen now (app ").append(screen.packageName ?: "unknown").append("), as a numbered list of its elements:\n")
        append(screen.text.take(12_000))
    }

    fun questions(screen: CompressedScreen): Map<String, PilotQuestion> {
        val options = LinkedHashMap<String, String>()
        for ((i, node) in screen.elements) {
            if (options.size >= MAX_OPTIONS) break
            if (!node.clickable || node.editable) continue
            val label = screen.labels[i]?.trim().orEmpty()
            if (label.isEmpty()) continue
            options["e$i"] = "Tap element [$i]: ${label.take(80)}"
        }
        if (screen.listContinues) options[SCROLL] = "Scroll down: what is needed is probably further down this screen"
        options[BACK] = "Go back: this screen is a wrong turn, a pop-up or an advert in the way"
        options[OTHER] = "None of the above is clearly the right next action: text has to be typed, another app has to be " +
            "opened, the request is already fulfilled, the user has to decide, or it is unclear"
        return mapOf(
            NEXT to PilotQuestion(
                "Which single action should the assistant take on this screen now to move the user's request forward? " +
                    "Choose an action only when it is clearly the right next step.",
                options,
            ),
            STATE to PilotQuestion(
                "What is the state of the user's request on this screen?",
                mapOf(
                    "working" to "The request is still in progress and this screen is loaded and ready for the next action",
                    "loading" to "The screen is still loading: a spinner, a blank page, placeholders or a splash screen",
                    "finished" to "Everything the request asked for is done, or the information it asked for is visible now",
                    "blocked" to "A sign-in, a payment, a permission, a captcha or the user's own choice is needed before going on",
                ),
            ),
        )
    }

    /** The step to take, or null when the main model should decide this one. */
    fun move(reply: PilotReply, n: Int): PilotMove? {
        val state = reply.answers[STATE] ?: return null
        val next = reply.answers[NEXT] ?: return null
        if (state.choice == "loading" && state.confidence >= LOADING_CONFIDENCE) {
            return PilotMove(call(n, "wait", """{"ms":$LOADING_WAIT_MS}"""), state.confidence)
        }
        if (state.choice != "working" || state.confidence < STATE_CONFIDENCE) return null
        if (next.confidence < ACT_CONFIDENCE) return null
        val key = next.choice
        val call = when {
            key == SCROLL -> call(n, "scroll", """{"direction":"down"}""")
            key == BACK -> call(n, "press_key", """{"key":"back"}""")
            key.startsWith("e") -> key.drop(1).toIntOrNull()?.let { call(n, "tap", """{"index":$it}""") }
            else -> null
        } ?: return null
        return PilotMove(call, next.confidence)
    }

    private fun call(n: Int, name: String, args: String) = InputItem.FunctionCall("pilot_$n", name, args)
}
