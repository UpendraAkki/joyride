package com.phoneuse.agent

import com.phoneuse.model.InputItem
import com.phoneuse.risk.RiskCategory
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.TreeCompressor
import com.phoneuse.screen.UiNode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings "Confirmations": the policy table, its gate, and the decision model's say on steps the code is unsure of. */
class ConfirmPolicyTest {
    private val asked = ConfirmFacts(userAsked = true)

    // ---- the policy table ----------------------------------------------------------------------

    @Test fun moneyAndSecurityAskInEveryModeWhateverTheFacts() {
        val all = listOf(
            ConfirmFacts(), asked, ConfirmFacts(userAsked = true, preApproved = true),
            ConfirmFacts(userAsked = true, permanent = false, bulk = false, tainted = false),
        )
        for (mode in ConfirmMode.values()) for (cat in listOf(RiskCategory.MONEY, RiskCategory.SECURITY)) for (f in all) {
            assertTrue("$mode $cat $f", ConfirmPolicy.asks(cat, mode, f))
        }
    }

    @Test fun strictAsksForEverythingEvenWhenTheUserAsked() {
        for (cat in RiskCategory.values()) {
            assertTrue("$cat", ConfirmPolicy.asks(cat, ConfirmMode.STRICT, asked))
            assertTrue("$cat", ConfirmPolicy.asks(cat, ConfirmMode.STRICT))
        }
    }

    @Test fun fullAccessAsksOnlyForMoneyAndSecurity() {
        val tainted = ConfirmFacts(tainted = true, permanent = true, bulk = true)
        for (cat in listOf(RiskCategory.SEND, RiskCategory.DELETE, RiskCategory.CHANGE)) {
            assertFalse("$cat", ConfirmPolicy.asks(cat, ConfirmMode.FULL_ACCESS))
            assertFalse("$cat", ConfirmPolicy.asks(cat, ConfirmMode.FULL_ACCESS, tainted))
        }
    }

    @Test fun autoTable() {
        val auto = ConfirmMode.AUTO
        // SEND: only what the user's own words cover, on an untainted claim.
        assertTrue(ConfirmPolicy.asks(RiskCategory.SEND, auto))
        assertFalse(ConfirmPolicy.asks(RiskCategory.SEND, auto, asked))
        assertTrue(ConfirmPolicy.asks(RiskCategory.SEND, auto, asked.copy(tainted = true)))
        // DELETE: asked for, one item, recoverable and untainted; anything else asks.
        assertTrue(ConfirmPolicy.asks(RiskCategory.DELETE, auto))
        assertFalse(ConfirmPolicy.asks(RiskCategory.DELETE, auto, asked))
        assertTrue(ConfirmPolicy.asks(RiskCategory.DELETE, auto, asked.copy(permanent = true)))
        assertTrue(ConfirmPolicy.asks(RiskCategory.DELETE, auto, asked.copy(bulk = true)))
        assertTrue(ConfirmPolicy.asks(RiskCategory.DELETE, auto, asked.copy(tainted = true)))
        // CHANGE never asks.
        assertFalse(ConfirmPolicy.asks(RiskCategory.CHANGE, auto))
        assertFalse(ConfirmPolicy.asks(RiskCategory.CHANGE, auto, ConfirmFacts(tainted = true)))
    }

    @Test fun aRoutinesSavedMessageNeverAsksButOnlyForASend() {
        val saved = ConfirmFacts(preApproved = true)
        for (mode in ConfirmMode.values()) {
            assertFalse("$mode", ConfirmPolicy.asks(RiskCategory.SEND, mode, saved))
            assertTrue("$mode", ConfirmPolicy.asks(RiskCategory.MONEY, mode, saved))
        }
        assertTrue(ConfirmPolicy.asks(RiskCategory.DELETE, ConfirmMode.STRICT, saved))
    }

    // ---- the gate ------------------------------------------------------------------------------

    @Test fun theGateAsksAsTheModeSaysAndReadsTheModeEachTime() = runTest {
        val inner = FakeUserGate()
        var mode = ConfirmMode.AUTO
        val gate = ConfirmPolicyGate(inner, { mode })
        assertTrue(gate.confirm(RiskCategory.CHANGE, "c"))
        assertTrue(inner.confirms.isEmpty())
        // Nothing claimed: a send and a delete ask in AUTO.
        inner.confirmResult = false
        assertFalse(gate.confirm(RiskCategory.SEND, "s"))
        assertFalse(gate.confirm(RiskCategory.DELETE, "d"))
        mode = ConfirmMode.FULL_ACCESS
        assertTrue(gate.confirm(RiskCategory.SEND, "s"))
        assertFalse(gate.confirm(RiskCategory.MONEY, "m"))
        mode = ConfirmMode.STRICT
        assertFalse(gate.confirm(RiskCategory.CHANGE, "c"))
        assertEquals(
            listOf(RiskCategory.SEND, RiskCategory.DELETE, RiskCategory.MONEY, RiskCategory.CHANGE),
            inner.confirms.map { it.first },
        )
        // Questions and hand-offs pass straight through.
        inner.askResult = "yes"
        assertEquals("yes", gate.ask("q", listOf("yes", "no")))
        gate.handToUser("password")
        assertEquals(listOf("password"), inner.handoffs)
    }

    @Test fun aClaimSkipsASendOnlyOnACleanRunAndNeverADelete() = runTest {
        val inner = FakeUserGate().apply { confirmResult = false }
        var tainted = false
        val gate = ConfirmPolicyGate(inner, { ConfirmMode.AUTO }, tainted = { tainted })
        assertTrue(gate.forClaim(true).confirm(RiskCategory.SEND, "s"))
        assertTrue(inner.confirms.isEmpty())
        // A connector delete's scope is unknown: it asks even when claimed.
        assertFalse(gate.forClaim(true).confirm(RiskCategory.DELETE, "d"))
        // Unclaimed, or claimed after third-party text: asks.
        assertFalse(gate.forClaim(false).confirm(RiskCategory.SEND, "s"))
        tainted = true
        assertFalse(gate.forClaim(true).confirm(RiskCategory.SEND, "s"))
        assertEquals(listOf(RiskCategory.DELETE, RiskCategory.SEND, RiskCategory.SEND), inner.confirms.map { it.first })
        // The same claim gives back the same gate.
        assertTrue(gate.forClaim(false) === gate)
    }

    // ---- the decision model's answer -----------------------------------------------------------

    private fun reply(choice: String, confidence: Double) =
        PilotReply(mapOf(RiskQuestion.NAME to PilotAnswer(choice, confidence)), 0, 0)

    @Test fun onlyAConfidentKnownAnswerCounts() {
        assertEquals(RiskJudge.Judgment(null, null), RiskQuestion.verdict(reply("nothing", 0.9)))
        assertEquals(RiskJudge.Judgment(RiskCategory.MONEY, null), RiskQuestion.verdict(reply("pay", 0.8)))
        assertEquals(RiskJudge.Judgment(RiskCategory.DELETE, null), RiskQuestion.verdict(reply("delete", 0.95)))
        assertNull(RiskQuestion.verdict(reply("nothing", 0.79)))
        assertNull(RiskQuestion.verdict(reply("teleport", 0.99)))
        assertNull(RiskQuestion.verdict(PilotReply(emptyMap(), 0, 0)))
        // A delete it names is never the one the user asked for.
        assertFalse(RiskQuestion.verdict(reply("delete", 0.95))!!.requested)
    }

    @Test fun theQuestionOffersEveryCategoryAndNothing() {
        val options = RiskQuestion.questions.getValue(RiskQuestion.NAME).options.keys
        assertEquals(setOf("pay", "security", "delete", "send", "change", "nothing"), options)
        val input = RiskQuestion.input("tap: Orders", "[1] Orders")
        assertTrue(input, "tap: Orders" in input && "[1] Orders" in input)
    }

    /** A decision model that is offline. */
    private object FailingPilot : Pilot {
        override suspend fun decide(input: String, questions: Map<String, PilotQuestion>): PilotReply = throw java.io.IOException("offline")
    }

    @Test fun aFailingDecisionModelIsNoAnswer() = runTest {
        assertNull(RiskQuestion.classifier(FailingPilot)("tap: Orders", "[1] Orders"))
    }

    // ---- through the executor ------------------------------------------------------------------

    private fun node(text: String, y: Int) = UiNode(
        windowId = 0, path = listOf(y), className = "android.widget.Button", text = text,
        contentDescription = null, hint = null, viewId = null,
        bounds = Bounds(100, y, 300, y + 60), clickable = true, editable = false,
    )

    private fun screen(vararg labels: String) = ScreenSnapshot("com.app", 1080, 2400, labels.mapIndexed { i, l -> node(l, 100 + i * 100) })

    private fun screenOf(s: ScreenSnapshot): CompressedScreen = TreeCompressor.compress(s)

    private fun tap(index: Int) = InputItem.FunctionCall("c1", "tap", """{"index":$index}""")

    /** A decision model that answers [choice] at [confidence] and counts its calls. */
    private class FakePilot(val choice: String, val confidence: Double) : Pilot {
        var calls = 0
        val inputs = mutableListOf<String>()
        override suspend fun decide(input: String, questions: Map<String, PilotQuestion>): PilotReply {
            calls++
            inputs += input
            assertTrue(RiskQuestion.NAME in questions)
            return PilotReply(mapOf(RiskQuestion.NAME to PilotAnswer(choice, confidence)), 0, 0)
        }
    }

    private class Run(val gate: FakeUserGate, val dev: FakeDeviceController, val ex: ToolExecutor)

    private fun run(s: ScreenSnapshot, pilot: Pilot?, inline: Boolean = true, mode: ConfirmMode = ConfirmMode.AUTO): Run {
        val dev = FakeDeviceController(listOf(s))
        val gate = FakeUserGate().apply { confirmResult = false }
        return Run(gate, dev, ToolExecutor(dev, gate, confirmMode = mode, inlineRisk = inline, riskClassifier = pilot?.let { RiskQuestion.classifier(it) }))
    }

    @Test fun aDecisionModelStepOnAWeakWordAsksTheClassifierAndFollowsAConfidentAnswer() = runTest {
        // "Orders" is a weak money word; the decision model is sure the tap only opens a list.
        val s = screen("Orders")
        val pilot = FakePilot("nothing", 0.92)
        val r = run(s, pilot)
        val out = r.ex.execute(tap(1), screenOf(s), fromPilot = true)
        assertTrue(out.output, out.output.startsWith("OK"))
        assertEquals(1, pilot.calls)
        assertTrue(pilot.inputs.single(), "Orders" in pilot.inputs.single())
        assertTrue(r.gate.confirms.isEmpty())
        assertTrue(r.dev.calls.any { it.startsWith("tap") })
    }

    @Test fun anUnsureOrFailedClassifierLeavesTheKeywordCard() = runTest {
        val s = screen("Orders")
        for (pilot in listOf(FakePilot("nothing", 0.6), FailingPilot)) {
            val r = run(s, pilot)
            assertEquals("CANCELLED by user", r.ex.execute(tap(1), screenOf(s), fromPilot = true).output)
            assertEquals(RiskCategory.MONEY, r.gate.confirms.single().first)
            assertTrue(r.dev.calls.none { it.startsWith("tap") })
        }
    }

    @Test fun aConfidentRiskAnswerKeepsOrRaisesTheCard() = runTest {
        // A weak delete word the decision model calls a payment: the card is the severer one.
        val s = screen("Remove")
        val r = run(s, FakePilot("pay", 0.9))
        assertEquals("CANCELLED by user", r.ex.execute(tap(1), screenOf(s), fromPilot = true).output)
        assertEquals(RiskCategory.MONEY, r.gate.confirms.single().first)
    }

    @Test fun theClassifierIsNotAskedWhenTheCodeIsSureOrAModelLabelledTheStep() = runTest {
        val pilot = FakePilot("nothing", 0.99)
        // A strong word: the keywords stand.
        val pay = screen("결제하기")
        val strong = run(pay, pilot)
        assertEquals("CANCELLED by user", strong.ex.execute(tap(1), screenOf(pay), fromPilot = true).output)
        assertEquals(RiskCategory.MONEY, strong.gate.confirms.single().first)
        // The acting model's own step carries its label (none here clears the weak word); no decision request.
        val orders = screen("Orders")
        val labelled = run(orders, pilot)
        assertTrue(labelled.ex.execute(tap(1), screenOf(orders)).output.startsWith("OK"))
        // AI safety check off: keywords alone.
        val off = run(orders, pilot, inline = false)
        assertEquals("CANCELLED by user", off.ex.execute(tap(1), screenOf(orders), fromPilot = true).output)
        // A harmless word matches nothing: nothing to ask.
        val plain = screen("Next")
        val none = run(plain, pilot)
        assertTrue(none.ex.execute(tap(1), screenOf(plain), fromPilot = true).output.startsWith("OK"))
        assertEquals(0, pilot.calls)
    }

    @Test fun theModeStillDecidesAfterTheClassifier() = runTest {
        // A weak delete word the decision model confirms is a delete: AUTO asks (nobody asked for it), FULL_ACCESS does not.
        val s = screen("Remove")
        val auto = run(s, FakePilot("delete", 0.9))
        assertEquals("CANCELLED by user", auto.ex.execute(tap(1), screenOf(s), fromPilot = true).output)
        assertEquals(RiskCategory.DELETE, auto.gate.confirms.single().first)
        val full = run(s, FakePilot("delete", 0.9), mode = ConfirmMode.FULL_ACCESS)
        assertTrue(full.ex.execute(tap(1), screenOf(s), fromPilot = true).output.startsWith("OK"))
        assertTrue(full.gate.confirms.isEmpty())
    }
}
