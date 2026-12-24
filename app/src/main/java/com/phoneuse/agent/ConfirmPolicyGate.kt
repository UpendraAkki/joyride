package com.phoneuse.agent

import com.phoneuse.risk.RiskCategory

/**
 * Settings "Confirmations": how much the agent asks before it acts, like Claude's permission modes. The code decides
 * with [ConfirmPolicy]; the models only say what a step does. Whatever the mode, the agent never types a password, PIN,
 * card or ID number (it hands those to the user) and never operates an app that hides its screen.
 */
enum class ConfirmMode {
    /**
     * The default: asks for payments, installs, security and every message, once each, and for a delete the user's own
     * words do not cover.
     */
    AUTO,

    /** Asks before anything that sends, deletes, pays or changes, even when the user asked for it. */
    STRICT,

    /** Asks only for payments, installs and security; everything else goes without a card. */
    FULL_ACCESS,
}

/**
 * What the code knows about one confirmation. Every fact comes from deterministic checks of the user's own words and
 * the screen (see ToolExecutor), never from a model's say-so alone.
 */
data class ConfirmFacts(
    /**
     * The user's own request in this run covers exactly this: the item of a delete, the call, alarm, timer or contact.
     * Never in a routine or card-started run, nor for the helper's call.
     */
    val userAsked: Boolean = false,
    /**
     * Not a message to anyone: a phone call, which the user hears start and can hang up, or a line entered in a list or
     * a form ("milk" and Enter).
     */
    val noMessage: Boolean = false,
    /** A delete that cannot be undone (permanent delete, empty trash, uninstall, reset), or whose scope is unknown. */
    val permanent: Boolean = false,
    /** A delete of many items, everything, or more than the user named. */
    val bulk: Boolean = false,
    /** A routine's saved "send without confirming" message, exactly as saved (see [FixedSend]): approved ahead of time. */
    val preApproved: Boolean = false,
)

/**
 * Whether a confirmation card shows, by [ConfirmMode]:
 *
 * | category | STRICT | AUTO                                           | FULL_ACCESS |
 * |----------|--------|------------------------------------------------|-------------|
 * | MONEY    | asks   | asks                                           | asks        |
 * | SECURITY | asks   | asks                                           | asks        |
 * | SEND     | asks   | asks unless userAsked and noMessage            | no card     |
 * | DELETE   | asks   | asks unless userAsked, not permanent, not bulk | no card     |
 * | CHANGE   | asks   | no card                                        | no card     |
 *
 * A message goes to another person and cannot be taken back, and only the user can see that it has the right name on it:
 * so AUTO shows who gets it and every word of it once, however clearly it was asked for. A [ConfirmFacts.preApproved]
 * SEND (a routine's own saved message) never asks, in any mode.
 */
object ConfirmPolicy {
    /** Asked in every mode: paying and security (passwords, sign-in, installs, turning a protection off). */
    val ALWAYS: Set<RiskCategory> = setOf(RiskCategory.MONEY, RiskCategory.SECURITY)

    fun asks(category: RiskCategory, mode: ConfirmMode, facts: ConfirmFacts = ConfirmFacts()): Boolean {
        if (category in ALWAYS) return true
        if (category == RiskCategory.SEND && facts.preApproved) return false
        return when (mode) {
            ConfirmMode.STRICT -> true
            ConfirmMode.FULL_ACCESS -> false
            ConfirmMode.AUTO -> when (category) {
                RiskCategory.SEND -> !(facts.noMessage && facts.userAsked)
                RiskCategory.DELETE -> !facts.userAsked || facts.permanent || facts.bulk
                else -> false
            }
        }
    }
}

/**
 * [inner], asking only when [ConfirmPolicy] says so for the run's [mode] (read at each confirmation). A tool reaches
 * this gate after its own "the user asked for exactly this" check failed (or was switched off by the mode), so the
 * gate assumes nothing was asked for: a model's claim that it was counts for nothing here.
 */
class ConfirmPolicyGate(private val inner: UserGate, private val mode: () -> ConfirmMode) : UserGate {
    override suspend fun confirm(category: RiskCategory, summary: String): Boolean =
        if (ConfirmPolicy.asks(category, mode())) inner.confirm(category, summary) else true

    override suspend fun ask(question: String, options: List<String>): String = inner.ask(question, options)

    override suspend fun handToUser(reason: String) = inner.handToUser(reason)
}
