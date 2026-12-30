package com.phoneuse.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagePickTest {
    private fun pick(chosen: List<String> = emptyList(), likely: Set<String> = setOf("en")) =
        LanguagePick("en", chosen, likely).apply { from(0) }

    @Test fun theLanguageItBeganInIsSettledAtOnce() {
        val p = pick()
        assertFalse(p.due(8_000))
        assertTrue(p.due(20_000))
        assertNull(p.hear("1.0 en=0.8 cy=0.1", 20_000))
        assertTrue(p.sure && p.shows)
        assertFalse(p.due(200_000))
    }

    @Test fun aNewLanguageNeedsEnoughSpeechAndThenIsFollowed() {
        val p = pick()
        assertNull(p.hear("1.0 te=0.6 kn=0.3 en=0.001", 20_000))
        assertFalse(p.shows)
        assertEquals("te", p.hear("2.0 te=0.6 kn=0.3 en=0.001", 36_000))
        assertEquals("te", p.language)
    }

    @Test fun relatedLanguagesShareTheScoreAndTheLikeliestIsTaken() {
        assertEquals("te", pick().end("2.4 te=0.3 kn=0.25 ta=0.2 hi=0.15 en=0.05"))
    }

    @Test fun whereThePhoneIsDecidesBetweenGuesses() {
        val heard = "2.4 es=0.35 te=0.2 kn=0.15 pt=0.05 en=0.03"
        assertEquals("es", LanguagePick("en", emptyList(), setOf("en")).end(heard))
        assertEquals("te", LanguagePick("en", emptyList(), setOf("en"), setOf("hi", "te", "kn")).end(heard))
    }

    @Test fun aShortPhraseIsCaughtWhenItIsClear() {
        assertEquals("te", pick().end("1.2 te=0.6 kn=0.3 en=0.01"))
        assertNull(pick().end("1.2 te=0.4 kn=0.3 en=0.05"))
    }

    @Test fun oneOfTheirOwnIsFollowedSooner() {
        assertEquals("te", pick(likely = setOf("en", "te")).hear("1.0 te=0.8 kn=0.15 en=0.01", 20_000))
    }

    @Test fun anAccentDoesNotMakeItHindi() {
        val p = pick()
        assertNull(p.hear("3.0 hi=0.6 en=0.3", 50_000))
        assertNull(p.end("3.0 hi=0.6 en=0.3"))
        assertEquals("en", p.language)
    }

    @Test fun onlyChosenLanguagesCount() {
        val p = pick(chosen = listOf("en", "te"), likely = setOf("en", "te"))
        assertEquals("te", p.hear("1.2 kn=0.5 te=0.4 en=0.01", 20_000))
    }

    @Test fun somethingShortIsToldApartAtTheEnd() {
        val p = pick(likely = setOf("en", "hi"))
        assertEquals("hi", p.end("0.7 hi=0.6 en=0.2"))
        assertFalse(p.sure)
        assertNull(pick().end(null))
    }

    @Test fun wordsShowEvenWhenItNeverGetsClear() {
        val p = pick()
        var at = 0
        repeat(7) { at += 40_000; p.hear("2.0 en=0.1 de=0.4 nl=0.3", at) }
        assertTrue(p.shows)
        assertFalse(p.sure)
    }

    @Test fun theLikelierOfTheirsIsHeardWhileItGoesOnAsking() {
        val p = pick(likely = setOf("en", "te"))
        assertNull(p.hear("0.7 te=0.6 en=0.1", 10_000))
        assertEquals("te", p.hear("1.2 te=0.5 en=0.1", 18_000))
        assertTrue(p.shows)
        assertFalse(p.sure)
        assertEquals("en", p.hear("1.7 te=0.02 en=0.8", 26_000))
        assertTrue(p.sure)
        // Not to one whose voice would have to be downloaded first.
        assertNull(LanguagePick("en", emptyList(), setOf("en", "te")) { false }.hear("1.2 te=0.5 en=0.1", 18_000))
    }

    @Test fun wordsShowAsSoonAsTheLanguageLooksRight() {
        val p = pick(likely = setOf("en", "te"))
        assertNull(p.hear("0.6 en=0.3 te=0.1", 10_000))
        assertTrue(p.shows)
        assertFalse(p.sure)
        // It turns out to be Telugu after all.
        assertEquals("te", p.hear("1.1 te=0.8 en=0.01", 18_000))
        val other = pick()
        other.hear("0.6 te=0.6 en=0.01", 10_000)
        assertFalse(other.shows)
    }
}
