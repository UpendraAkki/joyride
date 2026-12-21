package com.phoneuse.app

import com.phoneuse.agent.EndChoice

/** How the end of a run leaves the screen. */
sealed interface TaskEnd {
    /** Back to the chat right away. */
    data object Back : TaskEnd

    /** The phone stays in the app; the cursor shows the reply for its reading time, then goes. */
    data object Stay : TaskEnd

    /** The cursor stays with [question] and a reply bar until the user answers or closes it. */
    data class Ask(val question: String) : TaskEnd

    /** Today's rule, for runs the choice does not cover: back to the chat, or the last line for a moment. */
    data class Usual(val returnToChat: Boolean) : TaskEnd
}

/**
 * Applies the decision model's choice (ask, back or stay) at the end of a run, with the app's rules on top. The model
 * only chooses; this code decides what is allowed.
 */
object EndOfTask {
    fun resolve(
        source: Source,
        usedDevice: Boolean,
        outcome: RunOutcome,
        stayInApp: Boolean,
        followUp: String?,
        decided: EndChoice?,
        playingOrInCall: Boolean,
    ): TaskEnd {
        val usualReturn = ReturnPolicy.shouldReturn(source, usedDevice, stayInApp, outcome)
        // Failed or stopped runs, routines, side-button runs and runs that never left the chat keep today's rule.
        if (outcome != RunOutcome.FINISHED || !usedDevice || (source != Source.APP && source != Source.CARD)) {
            return TaskEnd.Usual(usualReturn)
        }
        val question = followUp?.trim()?.takeIf { it.isNotEmpty() }
        // No choice from the decision model (off, not sure, or not available): a question keeps the cursor up,
        // finish's stay_in_app (as the loop honoured it) stays, anything else goes back.
        val choice = decided ?: when {
            question != null -> EndChoice.ASK
            !usualReturn -> EndChoice.STAY
            else -> EndChoice.BACK
        }
        return when (choice) {
            EndChoice.ASK -> when {
                question != null -> TaskEnd.Ask(question)
                usualReturn -> TaskEnd.Back
                else -> TaskEnd.Stay
            }
            // Music, a video or a call is never left behind for the chat.
            EndChoice.BACK -> if (playingOrInCall) TaskEnd.Stay else TaskEnd.Back
            EndChoice.STAY -> TaskEnd.Stay
        }
    }

    /** The longest the reply stays up on its own in the app before the cursor goes. */
    const val STAY_MAX_MS = 12_000L
}
