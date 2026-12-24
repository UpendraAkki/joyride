package com.phoneuse.app

import com.phoneuse.agent.SendCard
import com.phoneuse.risk.RiskCategory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sounds the app makes by itself: welcome the hundredth time, and never heard in a meeting, at night or in a call. */
class SoundMannersTest {
    private val phone = SoundManners.Phone()

    @Test fun typingIsHeardOnlyWhereThePhonesOwnKeysWouldClick() {
        assertTrue(SoundManners.mayTick(phone))
        for (p in listOf(phone.copy(quiet = true), phone.copy(inCall = true), phone.copy(playing = true), phone.copy(touchSounds = false))) {
            assertFalse("$p", SoundManners.mayTick(p))
        }
    }

    @Test fun anAnswerIsNotReadOutOnAQuietPhoneOrIntoACall() {
        assertTrue(SoundManners.mayRead(phone))
        assertTrue("music only goes quieter", SoundManners.mayRead(phone.copy(playing = true)))
        assertFalse(SoundManners.mayRead(phone.copy(quiet = true)))
        // Nobody else hears it, or it is how the person uses the phone at all.
        assertTrue(SoundManners.mayRead(phone.copy(quiet = true, earsOnly = true)))
        assertTrue(SoundManners.mayRead(phone.copy(quiet = true, screenReader = true)))
        assertFalse(SoundManners.mayRead(phone.copy(inCall = true, earsOnly = true, screenReader = true)))
    }

    @Test fun aScreenReaderAlreadySaysTheQuestion() {
        assertTrue(SoundManners.mayAsk(phone))
        assertFalse(SoundManners.mayAsk(phone.copy(screenReader = true)))
        assertFalse(SoundManners.mayAsk(phone.copy(quiet = true)))
    }

    @Test fun anApprovalIsSaidWithItsNameAndItsWords() {
        assertEquals("엄마에게 이대로 보낼까요?\n곧 가", AskAloud.words(RiskCategory.SEND, SendCard("엄마", "곧 가").summary()))
        assertEquals("어느 쪽으로 할까요?\n버스, 지하철", AskAloud.words("어느 쪽으로 할까요?", listOf("버스", "지하철")))
        assertEquals("몇 시에요?", AskAloud.words("몇 시에요?", emptyList()))
        val long = AskAloud.words(RiskCategory.SEND, SendCard("엄마", "아주 긴 글 ".repeat(300)).summary())
        assertTrue(long, long.length < 650 && long.endsWith("나머지는 화면에 있어요."))
    }

    @Test fun aCardIsSaidWhileItWaitsAndAFailureToSpeakChangesNothing() = runTest {
        val said = ArrayList<String>()
        try {
            AskAloud.say = { said += it }
            assertEquals("yes", AskAloud.during("Send this?") { "yes" })
            AskAloud.say = { error("no voice on this phone") }
            assertEquals("no", AskAloud.during("Send this?") { "no" })
        } finally {
            AskAloud.say = null
        }
        assertEquals("yes", AskAloud.during("Send this?") { "yes" })
        assertEquals(listOf("Send this?"), said)
    }
}
