package com.phoneuse.ui.chat

import com.phoneuse.app.AgentRunner
import com.phoneuse.app.RunOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepOfferTest {
    private fun run(outcome: RunOutcome, route: String?, refused: Boolean = false) = AgentRunner.RunResult("t", outcome, "Done.", 4, 20, route, refused)

    @Test fun aTaskBecomesARoutineThatWorksThePhoneWithItsOwnWords() {
        val draft = KeepOffer.draft("Text Sam that I'm on my way")
        assertEquals("Text Sam that I'm on my way", draft.prompt)
        assertTrue(draft.needsDevice)
    }

    @Test fun aShortcutIsOnlyOfferedForTheRunThatWroteThisReply() {
        assertEquals("open wifi", KeepOffer.shortcut(run(RunOutcome.FINISHED, "open wifi"), " Done. "))
        assertNull(KeepOffer.shortcut(run(RunOutcome.FINISHED, "open wifi"), "Another answer"))
        assertNull(KeepOffer.shortcut(run(RunOutcome.FINISHED, null), "Done."))
        assertNull(KeepOffer.shortcut(run(RunOutcome.FAILED, "open wifi"), "Done."))
        assertNull(KeepOffer.shortcut(null, "Done."))
        // The person said no to a step: neither a shortcut nor a routine is offered for it.
        assertNull(KeepOffer.shortcut(run(RunOutcome.FINISHED, "erase", refused = true), "Done."))
        assertTrue(!KeepOffer.fits(run(RunOutcome.FINISHED, null, refused = true), "Done."))
        assertTrue(KeepOffer.fits(run(RunOutcome.FINISHED, null), "Done."))
    }

    @Test fun theFirstPhoneRoutineIsFreeAndTheSecondIsNot() {
        assertTrue(com.phoneuse.app.HostedPlan.mayAddRoutine(have = 0, unlocked = false))
        assertTrue(!com.phoneuse.app.HostedPlan.mayAddRoutine(have = 1, unlocked = false))
        assertTrue(com.phoneuse.app.HostedPlan.mayAddRoutine(have = 5, unlocked = true))
    }
}
