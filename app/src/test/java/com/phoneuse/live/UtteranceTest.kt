package com.phoneuse.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UtteranceTest {
    @Test fun partsSaidAcrossPausesBecomeOneInstruction() {
        val u = Utterance()
        u.add("open YouTube and", 0)
        assertFalse(u.done(3_000, speaking = false))
        u.add("um play some lofi", 4_000)
        assertEquals("open YouTube and play some lofi", u.text)
        assertFalse(u.done(4_500, speaking = false))
        assertTrue(u.done(4_000 + Utterance.DONE_MS, speaking = false))
        assertEquals("open YouTube and play some lofi", u.take())
        assertTrue(u.isEmpty)
    }

    @Test fun aVoiceThatWaitedForTheEndIsNotWaitedForAgain() {
        val u = Utterance()
        u.add("open YouTube", 0, waited = true)
        assertFalse(u.done(100, speaking = false))
        assertTrue(u.done(Utterance.WAITED_MS, speaking = false))
        u.add("and", 200, waited = true)
        assertFalse(u.done(2_000, speaking = false))
    }

    @Test fun wordsThatLeadOnWaitLongerAndAskToGoOn() {
        val u = Utterance()
        u.add("find me a cheap flight because", 0)
        assertTrue(u.leadsOn())
        assertFalse(u.shouldPrompt(1_000, speaking = false))
        assertTrue(u.shouldPrompt(Utterance.PROMPT_MS, speaking = false))
        // Once per pause.
        assertFalse(u.shouldPrompt(Utterance.PROMPT_MS + 1_000, speaking = false))
        assertFalse(u.done(Utterance.HOLD_MS - 1, speaking = false))
        assertTrue(u.done(Utterance.HOLD_MS, speaking = false))
    }

    @Test fun nothingIsTakenWhileTheyAreStillSpeaking() {
        val u = Utterance()
        u.add("set a timer", 0)
        assertFalse(u.done(10_000, speaking = true))
        assertTrue(u.done(10_000, speaking = false))
    }

    @Test fun endsOpenKnowsFillersJoiningWordsAndCompleteSentences() {
        for (open in listOf("um", "call mom and", "turn on the", "send it to", "I mean", "uh,", "open maps, then")) {
            assertTrue(open, Utterance.endsOpen(open))
        }
        for (done in listOf("turn it on", "what time is it", "play some lofi", "look it up", "do that")) {
            assertFalse(done, Utterance.endsOpen(done))
        }
    }

    @Test fun fillersAreLeftOut() {
        assertEquals("open the camera", Utterance.clean("um open the uh camera"))
        assertEquals("", Utterance.clean("umm"))
    }
}
