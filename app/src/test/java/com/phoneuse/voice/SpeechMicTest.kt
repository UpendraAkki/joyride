package com.phoneuse.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechMicTest {
    @Test fun whatWasSaidBetweenTwoSentencesIsHeardOnceAndInOrder() {
        val kept = KeptSound(most = 3)
        for (i in 1..5) kept.add(shortArrayOf(i.toShort()))
        assertEquals(listOf(3, 4, 5), kept.take().map { it[0].toInt() })
        assertTrue(kept.take().isEmpty())
    }

    @Test fun oneStraySoundIsNotAnotherLanguage() {
        val stray = StrayLanguage()
        assertFalse(stray.believe("pa", 0))
        assertFalse(stray.believe("ru", 1_000))
        assertTrue(stray.believe("ru", 5_000))
        // Their own language in between, or a long time, starts it over.
        assertFalse(stray.believe("pa", 6_000))
        stray.forget()
        assertFalse(stray.believe("pa", 7_000))
        assertFalse(stray.believe("pa", 8_000 + StrayLanguage.SOON_MS))
    }

    @Test fun oneFailureDoesNotGiveTheDownloadedVoiceUp() {
        val tries = LocalTries()
        assertTrue(tries.failed(0))
        assertTrue(tries.may(0))
        tries.worked()
        assertTrue(tries.failed(1_000))
        assertTrue(tries.failed(1_100))
        assertFalse(tries.failed(1_200))
        assertFalse(tries.may(1_300))
        // Not for good: it comes back by itself.
        assertTrue(tries.may(1_200 + LocalTries.AWAY_MS))
    }
}
