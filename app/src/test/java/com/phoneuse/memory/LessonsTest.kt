package com.phoneuse.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonsTest {
    private val widget = Lesson(1, "launcher", "scroll the tasks widget", "It scrolled the page, not the widget.", 1)
    private val telugu = Lesson(2, null, "ఇన్‌స్టాగ్రామ్ రీల్స్ స్క్రోల్ చేయి", "Kept repeating", 2)
    private val milk = Lesson(3, "shop", "order milk from the shop", "Wrong size", 3)
    private val all = listOf(widget, telugu, milk)

    @Test fun aRequestLikeItGetsTheLessonAndOthersDoNot() {
        assertEquals(listOf(widget), Lessons.like("please scroll my tasks widget down", all))
        assertEquals(listOf(telugu), Lessons.like("ఇన్‌స్టాగ్రామ్ రీల్స్ స్క్రోల్ చేయి", all))
        assertEquals(emptyList<Lesson>(), Lessons.like("play a song", all))
        assertEquals(emptyList<Lesson>(), Lessons.like("", all))
    }

    @Test fun theSameAppGetsItOnce() {
        assertEquals(listOf(milk), Lessons.inApp("shop", all, emptyList()))
        assertEquals(emptyList<Lesson>(), Lessons.inApp("shop", all, listOf(milk)))
    }

    @Test fun theNoteSaysWhatWentWrong() {
        assertNull(Lessons.note(emptyList()))
        assertTrue(Lessons.note(listOf(milk))!!.endsWith("- Asked: order milk from the shop · Wrong: Wrong size"))
        assertNull(Lessons.clean("  \n "))
    }

    @Test fun whatDidNothingIsKeptBesideWhatWorked() {
        assertEquals("Tap: A → Tap: B (did nothing here: Tap: C)", AppTips.steps(listOf("Tap: A", "Tap: B"), setOf("Tap: C")))
        val long = AppTips.steps(List(100) { "Tap: button $it" }, List(30) { "Tap: other $it" })
        assertTrue("${long.length}", long.length <= AppTipStore.MAX_STEPS && long.endsWith(")"))
    }

    @Test fun aWayThePersonLikedComesFirst() {
        val old = AppTip(1, "a", "play music", "x", 1, liked = true)
        val new = AppTip(2, "a", "play music", "y", 2)
        assertEquals(listOf(old, new), AppTips.rank("play music", listOf(new, old), 2))
    }
}
