package com.phoneuse.stats

import com.phoneuse.agent.UserGate
import com.phoneuse.risk.RiskCategory

/** Counts how often a task stops for the person, and whether they agree. Not what it was about, beyond the kind. */
internal class CountingGate(private val inner: UserGate) : UserGate {
    override suspend fun confirm(category: RiskCategory, summary: String): Boolean {
        val about = Fact.why(Why.of(category))
        Stats.count(Step.APPROVAL_SHOWN, about)
        return inner.confirm(category, summary).also { yes -> Stats.count(if (yes) Step.APPROVAL_YES else Step.APPROVAL_NO, about) }
    }

    override suspend fun ask(question: String, options: List<String>): String {
        Stats.count(Step.QUESTION_ASKED)
        return inner.ask(question, options)
    }

    override suspend fun handToUser(reason: String) {
        Stats.count(Step.HANDED_OVER)
        inner.handToUser(reason)
    }
}
