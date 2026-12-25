package com.phoneuse.stats

import com.phoneuse.agent.UserGate
import com.phoneuse.risk.RiskCategory

/** Counts how often a task stops for the person, and whether they agree. Not what it was about, beyond the kind. */
internal class CountingGate(private val inner: UserGate) : UserGate {
    override suspend fun confirm(category: RiskCategory, summary: String): Boolean {
        cards.incrementAndGet()
        val about = Fact.why(Why.of(category))
        Stats.count(Step.APPROVAL_SHOWN, about)
        return inner.confirm(category, summary).also { yes ->
            if (!yes) refusals.incrementAndGet()
            Stats.count(if (yes) Step.APPROVAL_YES else Step.APPROVAL_NO, about)
        }
    }

    override suspend fun ask(question: String, options: List<String>): String {
        cards.incrementAndGet()
        Stats.count(Step.QUESTION_ASKED)
        return inner.ask(question, options)
    }

    override suspend fun handToUser(reason: String) {
        cards.incrementAndGet()
        Stats.count(Step.HANDED_OVER)
        inner.handToUser(reason)
    }

    companion object {
        /** How often the person has said no to a step: a run during which this grew is never offered to be kept. */
        val refusals = java.util.concurrent.atomic.AtomicInteger()

        /** How often the person was asked anything. */
        val cards = java.util.concurrent.atomic.AtomicInteger()
    }
}
