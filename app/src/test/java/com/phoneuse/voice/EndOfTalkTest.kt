package com.phoneuse.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndOfTalkTest {
    private fun hearing(quietMs: Int, spoke: Boolean = true, finished: Boolean = false) =
        Hearing((quietMs shl 2) or (if (spoke) 1 else 0) or (if (finished) 2 else 0))

    @Test fun reportsUnpack() {
        val h = hearing(1_250, spoke = true, finished = true)
        assertTrue(h.spoke && h.sentenceOver && !h.failed && h.quietMs == 1_250)
        assertTrue(Hearing(-1).failed)
    }

    @Test fun aScreenThatSendsByItselfWaitsLongerForAnOpenSentence() {
        val end = EndOfTalk(waitMs = 6_000, pauseMs = 0)
        assertFalse(end.over(hearing(500, finished = true), hasWords = true, heardMs = 3_000))
        assertTrue(end.over(hearing(800, finished = true), hasWords = true, heardMs = 3_000))
        // "Scroll Instagram…" and a breath: the rest is still coming.
        assertFalse(end.over(hearing(1_200), hasWords = true, heardMs = 3_000))
        assertTrue(end.over(hearing(1_600), hasWords = true, heardMs = 3_000))
    }

    @Test fun aVoiceThatNeverHearsTheEndWaitsLess() {
        val end = EndOfTalk(waitMs = 6_000, pauseMs = 0)
        assertFalse(end.over(hearing(900), hasWords = true, heardMs = 3_000, openMs = EndOfTalk.UNKNOWN_MS))
        assertTrue(end.over(hearing(1_100), hasWords = true, heardMs = 3_000, openMs = EndOfTalk.UNKNOWN_MS))
    }

    @Test fun aDraftWaitsThroughTheChosenPause() {
        val end = EndOfTalk(waitMs = 6_000, pauseMs = 6_000)
        assertFalse(end.over(hearing(5_900, finished = true), hasWords = true, heardMs = 20_000))
        assertTrue(end.over(hearing(6_000, finished = true), hasWords = true, heardMs = 20_000))
    }

    @Test fun silenceAndCoughsGetTheWholeWaitForFirstWords() {
        val end = EndOfTalk(waitMs = 6_000, pauseMs = 0)
        assertFalse(end.over(hearing(5_900, spoke = false), hasWords = false, heardMs = 5_900))
        assertTrue(end.over(hearing(6_000, spoke = false), hasWords = false, heardMs = 6_000))
        assertFalse(end.over(hearing(3_000), hasWords = false, heardMs = 4_000))
        assertTrue(end.over(hearing(3_000), hasWords = false, heardMs = 6_500))
        // Nobody holds the microphone for ever.
        assertTrue(end.over(hearing(0), hasWords = true, heardMs = DictationFlow.MAX_SESSION_MS))
    }
}
