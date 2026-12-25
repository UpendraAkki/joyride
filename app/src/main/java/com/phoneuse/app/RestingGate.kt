package com.phoneuse.app

import com.phoneuse.agent.UserGate
import com.phoneuse.risk.RiskCategory
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A run holds the screen on, and a question it asks may wait for hours. [rest] is told true when the screen may go
 * dark again: after [after] ms without an answer, or at once when the phone is handed to the person, whose own touches
 * keep it lit. It is told false when the answer is there and the run goes on.
 */
internal class RestingGate(private val inner: UserGate, private val after: Long = REST_AFTER_MS, private val rest: (Boolean) -> Unit) : UserGate {
    override suspend fun confirm(category: RiskCategory, summary: String): Boolean = waiting(after) { inner.confirm(category, summary) }

    override suspend fun ask(question: String, options: List<String>): String = waiting(after) { inner.ask(question, options) }

    override suspend fun handToUser(reason: String) = waiting(0L) { inner.handToUser(reason) }

    private suspend fun <T> waiting(after: Long, answer: suspend () -> T): T = coroutineScope {
        var resting = false
        val timer = launch {
            delay(after)
            resting = true
            rest(true)
        }
        try {
            answer()
        } finally {
            timer.cancel()
            if (resting) rest(false)
        }
    }

    private companion object {
        const val REST_AFTER_MS = 4 * 60_000L
    }
}
