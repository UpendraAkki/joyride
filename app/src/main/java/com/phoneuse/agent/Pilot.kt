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

    /** True while [decide] sends a picture on: false makes callers leave it out, and the text must not mention one. */
    val takesImages: Boolean get() = false

    /** With a picture of the screen (JPEG) beside the text; a pilot that cannot take one answers from the text. */
    suspend fun decide(input: String, questions: Map<String, PilotQuestion>, image: ByteArray?): PilotReply =
        decide(input, questions)
}

data class PilotQuestion(val instructions: String, val options: Map<String, String>)

/** A step the pilot is sure enough about to take without asking the main model. */
data class PilotMove(val call: InputItem.FunctionCall, val confidence: Double)

/**
 * Turns a screen into pilot questions and its answers into one safe step. The pilot only ever taps a listed
 * element, scrolls on the way the run was scrolling, goes back or waits: typing, opening apps, answering and finishing stay with the main model,
 * and every step it takes still passes the same risk checks and confirmation cards as any other.
 */
internal object PilotMoves {
    const val NEXT = "next"
    const val STATE = "state"
    const val OTHER = "other"
    const val STUCK = "stuck"
    private const val SCROLL = "scroll_down"
    private const val SCROLL_UP = "scroll_up"
    private const val BACK = "back"
    private const val MAX_OPTIONS = 160
    /** How sure the pilot must be of the action, and that the screen is ready and the task still open. */
    const val ACT_CONFIDENCE = 0.80
    const val STATE_CONFIDENCE = 0.60
    const val LOADING_CONFIDENCE = 0.75
    /** How sure the step check must be that the run is going nowhere (see [stuck]); on the phone it said so at 0.68-0.82. */
    const val STUCK_CONFIDENCE = 0.60

    /**
     * Told once, when the step check found the run going nowhere twice in a row: on the phone the bot looked for a
     * recipe a page did not have for 30 more steps (page source, file search, the address typed three times, other
     * sites) and then answered from another site's recipe.
     */
    const val STUCK_NOTE = "Check: your last steps do not seem to be getting closer to what the user asked. If the " +
        "pages you have seen do not have it, stop searching: finish and tell the user what you found and where you " +
        "looked. If you are close, carry on."
    private const val LOADING_WAIT_MS = 900

    fun input(task: String, trail: List<String>, thought: String?, screen: CompressedScreen): String = buildString {
        append("An assistant is operating an Android phone for its user, one action at a time.\n\n")
        append("The user's request:\n").append(task.take(1500)).append("\n\n")
        if (trail.isNotEmpty()) {
            append("Actions taken so far, oldest first:\n")
            RepeatGuard.compact(trail, 10).forEach { append("- ").append(it.take(160)).append('\n') }
            append('\n')
        }
        thought?.takeIf { it.isNotBlank() }?.let { append("The assistant's latest note:\n").append(it.take(600)).append("\n\n") }
        append("The screen now (app ").append(screen.packageName ?: "unknown").append("), as a numbered list of its elements:\n")
        append(screen.text.take(12_000))
    }

    /**
     * [scrollingUp]: the run's last scroll on this app went up. The pilot then may only scroll on up, and otherwise
     * only down: offered down after the assistant had scrolled up to look for something, it scrolled straight back.
     * [counted]: the user named how many ("scroll 2 3 posts"). It cannot count, so it does not scroll at all then.
     */
    fun questions(screen: CompressedScreen, scrollingUp: Boolean = false, counted: Boolean = false): Map<String, PilotQuestion> {
        val options = LinkedHashMap<String, String>()
        for ((i, node) in screen.elements) {
            if (options.size >= MAX_OPTIONS) break
            // A disabled button does nothing when tapped: offering it only wastes a step.
            if (!node.clickable || node.editable || !node.enabled) continue
            val label = screen.labels[i]?.trim().orEmpty()
            if (label.isEmpty()) continue
            options["e$i"] = "Tap element [$i]: ${label.take(80)}"
        }
        if (counted) {
            // The main model scrolls and counts.
        } else if (scrollingUp) {
            if (screen.elements.values.any { it.scrollable && it.moreBefore && !it.horizontal }) {
                options[SCROLL_UP] = "Scroll up: what is needed is probably further up this screen"
            }
        } else if (screen.listContinues) {
            options[SCROLL] = "Scroll down: what is needed is probably further down this screen"
        }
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
                    STUCK to "The request is not getting closer: the last actions go in circles or keep searching, and what " +
                        "it asks for does not seem to be on the pages tried",
                ),
            ),
        )
    }

    /** The step check is sure the run is going nowhere. */
    fun stuck(reply: PilotReply?): Boolean =
        reply?.answers?.get(STATE)?.let { it.choice == STUCK && it.confidence >= STUCK_CONFIDENCE } == true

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
            key == SCROLL_UP -> call(n, "scroll", """{"direction":"up"}""")
            key == BACK -> call(n, "press_key", """{"key":"back"}""")
            key.startsWith("e") -> key.drop(1).toIntOrNull()?.let { call(n, "tap", """{"index":$it}""") }
            else -> null
        } ?: return null
        return PilotMove(call, next.confidence)
    }

    private fun call(n: Int, name: String, args: String) = InputItem.FunctionCall("pilot_$n", name, args)

    private val DIRECTION = Regex("\"direction\"\\s*:\\s*\"(\\w+)\"")

    /** True for a scroll up, false for one down, null for any other call (a sideways scroll included). */
    fun scrollsUp(call: InputItem.FunctionCall): Boolean? {
        if (call.name != "scroll") return null
        return when (DIRECTION.find(call.argumentsJson)?.groupValues?.get(1)) {
            "up" -> true
            "down" -> false
            else -> null
        }
    }
}

/** What the decision model made of a finish: sure it is complete, or sure a part is missing (and which kind). */
internal sealed interface FinishVerdict {
    data object Complete : FinishVerdict
    data class Incomplete(val note: String, val unsupported: Boolean = false) : FinishVerdict
}

/**
 * The finish check for light models, read by the decision model first. It costs one decision request (input only,
 * a few thousand tokens) and never adds a main-model call: when the decision model is sure the reply covers the
 * whole request, the check is skipped (one main-model call saved); when it is sure something is missing, the check
 * says what kind of thing, so the main model fixes that instead of repeating its finish.
 */
internal object FinishReview {
    const val NAME = "review"
    const val UNSUPPORTED = "unsupported"

    /** Added to a reply the review still found unsupported after sending it back once (no second main-model call). */
    const val UNCONFIRMED = "Note: I couldn't confirm all of this on the screen, so please double-check it."
    const val UNCONFIRMED_KO = "참고: 화면에서 다 확인하지 못했어요. 한 번 더 확인해 주세요."
    /**
     * How sure the decision model must be that all is done to skip the check, and that something is missing to name
     * it. "complete" as its leading answer is enough: on the phone, a check sent back on a merely unsure review
     * (0.5-0.8) got the same reply repeated every time, one main-model call for nothing.
     */
    const val COMPLETE_CONFIDENCE = 0.45
    const val MISSING_CONFIDENCE = 0.70

    fun input(
        task: String, trail: List<String>, answer: String, screen: CompressedScreen?, followUp: String? = null,
        picture: Boolean = false,
    ): String = buildString {
        append("An assistant operated an Android phone for its user and now wants to stop with the reply below.\n\n")
        append("The user's request:\n").append(task.take(1500)).append("\n\n")
        if (trail.isNotEmpty()) {
            append("Actions taken, oldest first:\n")
            RepeatGuard.compact(trail, 20).forEach { append("- ").append(it.take(160)).append('\n') }
            append('\n')
        }
        screen?.let {
            append("The screen now (app ").append(it.packageName ?: "unknown").append("):\n")
            append(it.text.take(8_000)).append("\n\n")
        }
        // The main model also reads screenshots: a web page, a map or a picture often has no text in the tree, so a fact
        // the reply read off one is missing here without having been made up.
        if (picture) {
            // Many apps' lists carry no text (a shop's product cards): the picture tells an empty page from a full one.
            append("A picture of the screen now comes with this text: check what the reply says about this screen ")
            append("against it. The assistant also looked at pictures of earlier screens, which are not here.\n\n")
        } else {
            append("The assistant also looked at screenshots, which this text leaves out: web pages, maps and pictures often ")
            append("show no text above. A fact missing from the screen text is not a sign it was made up when the actions ")
            append("opened the page, app or search where it would appear.\n\n")
        }
        append("The assistant's reply to the user:\n").append(answer.take(3_000))
        followUp?.let { append("\n\nThe assistant's follow-up question to the user:\n").append(it.take(300)) }
    }

    val questions: Map<String, PilotQuestion> = mapOf(
        NAME to PilotQuestion(
            "Judge the reply against the user's request, part by part. Is the request fully handled?",
            mapOf(
                "complete" to "Every part of the request was done on the phone or its answer was looked up there, and the " +
                    "reply gives every detail the user asked for",
                "missing_part" to "A part of the request was not done: an app not opened, a search not made, an item not " +
                    "checked, or a setting, schedule or condition not set",
                "missing_detail" to "The reply leaves out a detail the user asked for, such as a rating, price, time, date, " +
                    "name, title, count or link",
                UNSUPPORTED to "The reply states facts that nothing in this run could have shown: no app, page or search " +
                    "where they would appear was opened, the page it relies on shows no such results (empty, still " +
                    "loading, an error), or what it says about the page now on screen differs from it (other prices, " +
                    "numbers or names), so they were guessed, remembered or made up",
            ),
        ),
    )

    /** Null when the decision model is not sure either way (the reply then stands, see AgentLoop.finishCheckFor). */
    fun verdict(reply: PilotReply): FinishVerdict? {
        val a = reply.answers[NAME] ?: return null
        return when {
            a.choice == "complete" -> FinishVerdict.Complete.takeIf { a.confidence >= COMPLETE_CONFIDENCE }
            a.confidence >= MISSING_CONFIDENCE -> NOTES[a.choice]?.let { FinishVerdict.Incomplete(it, a.choice == UNSUPPORTED) }
            else -> null
        }
    }

    private val NOTES = mapOf(
        "missing_part" to "A quick review of your reply found a part of the request that was not done yet.",
        "missing_detail" to "A quick review of your reply found that it leaves out a detail the user asked for " +
            "(such as a rating, price, time or name).",
        "unsupported" to "A quick review of your reply found facts in it that no app, page or search opened in this run " +
            "showed. Say only what the screens showed; if the results never appeared, say so.",
    )
}
