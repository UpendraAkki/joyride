package com.phoneuse.ui.chat

import com.phoneuse.i18n.Lang
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAndModelCopyTest {
    private val saved = Lang.korean

    @After
    fun restore() {
        Lang.korean = saved
    }

    @Test
    fun theHomesTasksFitTheirCard() {
        // A card on a 360dp phone has 200dp for its words: the label may take two lines, the note two.
        for (korean in listOf(false, true)) {
            Lang.korean = korean
            for (task in DEMOS + SUGGESTIONS) {
                assertTrue(task.label, task.label.length <= 30)
                assertTrue(task.note, task.note.isNotEmpty() && task.note.length <= 48)
                assertTrue(task.prompt, task.prompt.isNotBlank())
            }
        }
    }

    @Test
    fun theHomesTasksFollowTheLanguage() {
        Lang.korean = false
        assertEquals("Why is my phone slow?", DEMOS[0].label)
        Lang.korean = true
        assertEquals("폰이 왜 느릴까?", DEMOS[0].label)
    }

    @Test
    fun modelSettingsUseTheREADMETerms() {
        Lang.korean = true
        assertEquals("빠른 모드", FAST_MODE_LABEL)
        assertEquals("추론 강도", REASONING_EFFORT_LABEL)
        Lang.korean = false
        assertEquals("Fast mode", FAST_MODE_LABEL)
        assertEquals("Reasoning effort", REASONING_EFFORT_LABEL)
    }
}
