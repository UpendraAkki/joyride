package com.phoneuse.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskEndTest {
    @Test fun aKoreanReplyToAnEnglishMessageIsCaught() {
        assertTrue(ReplyLanguage.slippedIntoKorean("set a timer for 5 minutes", "5분 타이머를 시작했어요"))
        // Mostly English with a Korean name in it is fine.
        assertFalse(ReplyLanguage.slippedIntoKorean("what's on my calendar", "You have lunch with 김민수 at 1 pm and a call at 4."))
        // The user wrote Korean, or too little to tell.
        assertFalse(ReplyLanguage.slippedIntoKorean("5분 타이머", "5분 타이머를 시작했어요"))
        assertFalse(ReplyLanguage.slippedIntoKorean("ok", "알겠어요, 시작할게요"))
        assertFalse(ReplyLanguage.slippedIntoKorean("👍", "좋아요"))
        // Other languages are left alone: only a slip into Korean is caught.
        assertFalse(ReplyLanguage.slippedIntoKorean("pon un temporizador", "Tu temporizador está en marcha."))
    }

    @Test fun aGenericOfferIsNoFollowUp() {
        assertEquals("Want directions to Mondo Pizza?", FollowUp.clean("  Want directions\n to Mondo Pizza? "))
        assertEquals("Should I set it for tomorrow too?", FollowUp.clean("Should I set it for tomorrow too?"))
        assertNull(FollowUp.clean(""))
        // The model wrote quote marks for "no question" (seen on the phone: the card showed "" and a reply bar).
        assertNull(FollowUp.clean("\"\""))
        assertNull(FollowUp.clean("''"))
        assertNull(FollowUp.clean(" - "))
        assertNull(FollowUp.clean("None"))
        assertNull(FollowUp.clean("null"))
        assertNull(FollowUp.clean("N/A"))
        assertEquals("Want me to open the cheapest one?", FollowUp.clean("\"Want me to open the cheapest one?\""))
        assertNull(FollowUp.clean("Anything else?"))
        assertNull(FollowUp.clean("Is there anything else I can help you with?"))
        assertNull(FollowUp.clean("Let me know if you need more help."))
        assertNull(FollowUp.clean("Need any more help?"))
        assertNull(FollowUp.clean("How else can I help?"))
        assertNull(FollowUp.clean("더 필요한 거 있으세요?"))
    }

    @Test fun theEndChoiceNeedsConfidence() {
        fun reply(choice: String, confidence: Double) =
            PilotReply(mapOf(EndQuestion.NAME to PilotAnswer(choice, confidence)), 10, 1)
        assertEquals(EndChoice.ASK, EndQuestion.choice(reply("ask", 0.9)))
        assertEquals(EndChoice.BACK, EndQuestion.choice(reply("back", 0.6)))
        assertEquals(EndChoice.STAY, EndQuestion.choice(reply("stay", 0.8)))
        assertNull(EndQuestion.choice(reply("stay", 0.5)))
        assertNull(EndQuestion.choice(reply("somewhere", 0.99)))
        assertNull(EndQuestion.choice(null))
    }

    @Test fun askIsOfferedOnlyWithAQuestion() {
        assertEquals(setOf("ask", "back", "stay"), EndQuestion.questions(hasFollowUp = true).getValue(EndQuestion.NAME).options.keys)
        assertEquals(setOf("back", "stay"), EndQuestion.questions(hasFollowUp = false).getValue(EndQuestion.NAME).options.keys)
    }
}
