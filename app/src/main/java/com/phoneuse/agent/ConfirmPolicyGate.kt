package com.phoneuse.agent

import com.phoneuse.risk.RiskCategory

/**
 * Settings "Confirmations": how much the agent asks before it acts, like Claude's permission modes. The code decides
 * with [ConfirmPolicy]; the models only say what a step does. Whatever the mode, the agent never types a password, PIN,
 * card or ID number (it hands those to the user) and never operates an app that hides its screen.
 */
enum class ConfirmMode {
    /** The default: asks for payments, installs and security, and for a send or delete the user's own words do not cover. */
    AUTO,

    /** Asks before anything that sends, deletes, pays or changes, even when the user asked for it. */
    STRICT,

    /** Asks only for payments, installs and security; everything else goes without a card. */
    FULL_ACCESS,
}

/**
 * What the code knows about one confirmation. Every fact comes from deterministic checks of the user's own words and
 * the screen (see ToolExecutor), never from a model's say-so alone, except where [tainted] says so.
 */
data class ConfirmFacts(
    /**
     * The user's own request in this run covers exactly this: the recipient and the text of a send, the item of a
     * delete, the call, alarm, timer or contact. Never in a routine or card-started run, nor for the helper's call.
     */
    val userAsked: Boolean = false,
    /** A delete that cannot be undone (permanent delete, empty trash, uninstall, reset), or whose scope is unknown. */
    val permanent: Boolean = false,
    /** A delete of many items, everything, or more than the user named. */
    val bulk: Boolean = false,
    /**
     * [userAsked] rests on the model's claim alone (a connector's user_authorized) and text the user did not write
     * entered the run or its history, so that text could have made the claim.
     */
    val tainted: Boolean = false,
    /** A routine's saved "send without confirming" message, exactly as saved (see [FixedSend]): approved ahead of time. */
    val preApproved: Boolean = false,
)

/**
 * Whether a confirmation card shows, by [ConfirmMode]:
 *
 * | category | STRICT | AUTO                                                        | FULL_ACCESS |
 * |----------|--------|-------------------------------------------------------------|-------------|
 * | MONEY    | asks   | asks                                                        | asks        |
 * | SECURITY | asks   | asks                                                        | asks        |
 * | SEND     | asks   | asks unless userAsked and not tainted                       | no card     |
 * | DELETE   | asks   | asks unless userAsked, not permanent, not bulk, not tainted | no card     |
 * | CHANGE   | asks   | no card                                                     | no card     |
 *
 * A [ConfirmFacts.preApproved] SEND (a routine's own saved message) never asks, in any mode.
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
                RiskCategory.SEND -> !facts.userAsked || facts.tainted
                RiskCategory.DELETE -> !facts.userAsked || facts.tainted || facts.permanent || facts.bulk
                else -> false
            }
        }
    }
}

/**
 * [inner], asking only when [ConfirmPolicy] says so for the run's [mode] (read at each confirmation). A tool reaches
 * this gate after its own "the user asked for exactly this" check failed (or was switched off by the mode), so the
 * gate assumes nothing was asked for, except for a connector call that claimed user_authorized ([forClaim]): that
 * claim is the model's word alone, so it counts only while [tainted] is false, and as a connector delete's scope is
 * unknown it is read the cautious way (permanent, bulk).
 */
class ConfirmPolicyGate(
    private val inner: UserGate,
    private val mode: () -> ConfirmMode,
    private val claimed: Boolean = false,
    /** Text the user did not write entered the run or its history, or the user did not write the request. */
    private val tainted: () -> Boolean = { true },
) : UserGate {
    /** This gate for one call: [userAuthorized] is whether that call claimed user_authorized. */
    fun forClaim(userAuthorized: Boolean): ConfirmPolicyGate =
        if (userAuthorized == claimed) this else ConfirmPolicyGate(inner, mode, userAuthorized, tainted)

    override suspend fun confirm(category: RiskCategory, summary: String): Boolean =
        if (ConfirmPolicy.asks(category, mode(), facts())) inner.confirm(category, summary) else true

    private fun facts() = ConfirmFacts(userAsked = claimed, tainted = claimed && tainted(), permanent = true, bulk = true)

    override suspend fun ask(question: String, options: List<String>): String = inner.ask(question, options)

    override suspend fun handToUser(reason: String) = inner.handToUser(reason)
}
