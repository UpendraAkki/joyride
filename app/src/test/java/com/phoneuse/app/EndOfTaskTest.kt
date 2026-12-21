package com.phoneuse.app

import com.phoneuse.agent.EndChoice
import org.junit.Assert.assertEquals
import org.junit.Test

class EndOfTaskTest {
    private fun end(
        decided: EndChoice?,
        followUp: String? = null,
        source: Source = Source.APP,
        usedDevice: Boolean = true,
        outcome: RunOutcome = RunOutcome.FINISHED,
        stayInApp: Boolean = false,
        playing: Boolean = false,
    ) = EndOfTask.resolve(source, usedDevice, outcome, stayInApp, followUp, decided, playing)

    @Test fun theDecisionModelsChoiceIsApplied() {
        assertEquals(TaskEnd.Ask("Book it?"), end(EndChoice.ASK, "Book it?"))
        assertEquals(TaskEnd.Back, end(EndChoice.BACK))
        assertEquals(TaskEnd.Stay, end(EndChoice.STAY))
        // A question the model chose not to keep up stays in the chat's reply instead.
        assertEquals(TaskEnd.Back, end(EndChoice.BACK, "Book it?"))
    }

    @Test fun askWithoutAQuestionFallsBackToTheUsualRule() {
        assertEquals(TaskEnd.Back, end(EndChoice.ASK, followUp = "  "))
        assertEquals(TaskEnd.Stay, end(EndChoice.ASK, stayInApp = true))
    }

    @Test fun musicOrACallIsNeverLeftForTheChat() {
        assertEquals(TaskEnd.Stay, end(EndChoice.BACK, playing = true))
    }

    @Test fun withoutAChoiceTheAppDecides() {
        assertEquals(TaskEnd.Ask("Book it?"), end(null, " Book it? "))
        assertEquals(TaskEnd.Stay, end(null, stayInApp = true))
        assertEquals(TaskEnd.Back, end(null))
    }

    @Test fun failedStoppedRoutineAndSideButtonRunsKeepTodaysRule() {
        assertEquals(TaskEnd.Usual(true), end(EndChoice.STAY, outcome = RunOutcome.FAILED))
        assertEquals(TaskEnd.Usual(true), end(EndChoice.ASK, "Book it?", outcome = RunOutcome.CANCELLED))
        assertEquals(TaskEnd.Usual(false), end(EndChoice.ASK, "Book it?", source = Source.ROUTINE))
        assertEquals(TaskEnd.Usual(false), end(EndChoice.BACK, source = Source.ASSIST))
        // The chat was on screen at the end, or the run never left it.
        assertEquals(TaskEnd.Usual(false), end(EndChoice.ASK, "Book it?", usedDevice = false))
    }

    @Test fun aCardButtonRunIsCoveredLikeATypedOne() {
        assertEquals(TaskEnd.Stay, end(EndChoice.STAY, source = Source.CARD))
    }
}
