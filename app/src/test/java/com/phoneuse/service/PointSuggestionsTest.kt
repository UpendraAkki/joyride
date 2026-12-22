package com.phoneuse.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PointSuggestionsTest {
    private val button = PointTarget("Settings", tappable = true, editable = false, picture = false)

    @Test fun neverMoreThanTwoChips() {
        val all = PointSuggestions.candidates(button, answered = true)
        assertTrue(all.size > 2)
        assertEquals(2, PointSuggestions.choose(all, null, 0.0).size)
    }

    @Test fun aButtonOffersAQuestionAndTheTap() {
        val chips = PointSuggestions.choose(PointSuggestions.candidates(button, answered = false), null, 0.0)
        assertEquals(listOf("tap_effect", "tap"), chips.map { it.key })
        assertEquals("Tap “Settings”.", chips[1].prompt)
        assertTrue(chips[1].act)
    }

    @Test fun aPictureWithoutWordsAsksWhatItIs() {
        val pic = PointTarget(null, tappable = false, editable = false, picture = true)
        assertEquals("what", PointSuggestions.choose(PointSuggestions.candidates(pic, false), null, 0.0).first().key)
    }

    @Test fun aSurePickComesFirstAndTheOtherChipIsOfTheOtherKind() {
        val all = PointSuggestions.candidates(button, answered = true)
        val chips = PointSuggestions.choose(all, "tap", 0.9)
        assertEquals("tap", chips[0].key)
        assertTrue(!chips[1].act)
    }

    @Test fun anUnsurePickKeepsTheCodesOrder() {
        val all = PointSuggestions.candidates(button, answered = true)
        assertEquals("tap_effect", PointSuggestions.choose(all, "screen", 0.2).first().key)
    }

    @Test fun doItIsNeverTheSecondChip() {
        val text = PointTarget("A paragraph", tappable = false, editable = false, picture = false)
        val chips = PointSuggestions.choose(PointSuggestions.candidates(text, answered = false), null, 0.0)
        assertTrue(chips.none { it.key == PointSuggestions.DO_IT })
    }

    @Test fun everyCandidateIsAnOptionOfTheQuestion() {
        val all = PointSuggestions.candidates(button, answered = true)
        assertEquals(all.map { it.key }.toSet(), PointSuggestions.question(all).getValue(PointSuggestions.QUESTION).options.keys)
    }
}
