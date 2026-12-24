package com.phoneuse.ui.chat

import com.phoneuse.agent.SendCard
import com.phoneuse.i18n.Lang
import com.phoneuse.phone.AlarmTool
import com.phoneuse.phone.CallTool
import com.phoneuse.phone.ContactAdder
import com.phoneuse.phone.Recipient
import com.phoneuse.phone.SmsTool
import com.phoneuse.risk.RiskCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class ConfirmCopyTest {
    @Test
    fun trashSummaryBecomesPathList() {
        val copy = confirmCopy(RiskCategory.DELETE, "휴지통으로 이동: Download/a.apk, Download/b.apk")
        assertEquals("삭제 확인", copy.kicker)
        assertEquals("파일 2개를 휴지통으로 옮길까요?", copy.question)
        assertEquals(listOf("Download/a.apk", "Download/b.apk"), copy.details)
        assertTrue(copy.monoDetails)
        assertEquals("휴지통으로 옮기기", copy.allowLabel)
    }

    @Test
    fun trashSummaryCountsHiddenPaths() {
        val copy = confirmCopy(RiskCategory.DELETE, "휴지통으로 이동: a, b(외 3개)")
        assertEquals("파일 5개를 휴지통으로 옮길까요?", copy.question)
        assertEquals(listOf("a", "b", "외 3개"), copy.details)
    }

    @Test
    fun trashSummaryParsesInBothLanguages() {
        for (s in listOf("휴지통으로 이동: a.txt, b.txt(외 3개)", "Move to trash: a.txt, b.txt (+3 more)")) {
            val c = confirmCopy(RiskCategory.DELETE, s)
            assertEquals(listOf("a.txt", "b.txt", "외 3개"), c.details)
            assertTrue(c.question.contains("5"))
        }
    }

    @Test
    fun trashSummaryParsesInBothLanguagesUnderEnglish() {
        val saved = Lang.korean
        Lang.korean = false
        try {
            for (s in listOf("휴지통으로 이동: a.txt, b.txt(외 3개)", "Move to trash: a.txt, b.txt (+3 more)")) {
                val c = confirmCopy(RiskCategory.DELETE, s)
                assertEquals(listOf("a.txt", "b.txt", "3 more"), c.details)
                assertTrue(c.question.contains("5"))
            }
        } finally {
            Lang.korean = saved
        }
    }

    @Test
    fun oversizedTrashCountStillGivesADeleteCard() {
        for (s in listOf("휴지통으로 이동: a.txt(외 99999999999개)", "Move to trash: a.txt (+99999999999 more)")) {
            val c = confirmCopy(RiskCategory.DELETE, s)
            assertTrue(c.monoDetails)
            assertEquals(listOf(s.substringAfter(": ")), c.details)
            assertTrue(c.details.first().startsWith("a.txt"))
        }
    }

    @Test
    fun otherSummariesShowTheTouchedControlInPlainWords() {
        val copy = confirmCopy(RiskCategory.MONEY, "tap: 결제하기")
        assertEquals("결제 확인", copy.kicker)
        // No effect line: the category's own question, and the control as a person would say it.
        assertEquals("결제로 이어지는 동작이에요. 진행할까요?", copy.question)
        assertEquals(listOf("누르기: “결제하기”"), copy.details)
        assertFalse(copy.monoDetails)
        assertEquals("결제 허용", copy.allowLabel)
        assertEquals("보내기", confirmCopy(RiskCategory.SEND, "입력 후 전송: \"hi\"").allowLabel)
    }

    @Test
    fun smsSendShowsTheNumberAndTheWholeText() {
        val body = "첫 줄\n" + "가".repeat(200) + "\n마지막 줄"
        val copy = confirmCopy(RiskCategory.SEND, com.phoneuse.phone.SmsTool.confirmSummary("01012345678", body))
        assertEquals("01012345678에 이 문자를 보낼까요?", copy.question)
        assertEquals(listOf(body), copy.details)
        assertFalse(copy.monoDetails)
        assertEquals("보내기", copy.allowLabel)
    }

    @Test
    fun aMessageAsksWithTheNameAndShowsTheText() {
        val c = confirmCopy(RiskCategory.SEND, SendCard("김민수", "곧 가\n기다려").summary("메시지 보내기"))
        assertEquals("김민수에게 이대로 보낼까요?", c.question)
        assertEquals("김민수", c.to)
        assertEquals(listOf("곧 가\n기다려"), c.details)
        assertNull(c.note)
        assertEquals("보내기", c.allowLabel)
        // The same one again says so.
        val again = confirmCopy(RiskCategory.SEND, SendCard("김민수", "곧 가").summary(again = true))
        assertEquals("김민수에게 또 보낼까요?", again.question)
        assertEquals("이번 작업에서 이미 한 번 보냈어요.", again.note)
        // Nobody named: what the model says the step does, else the plain question.
        assertEquals("리뷰 올리기?", confirmCopy(RiskCategory.SEND, SendCard(null, "좋아요").summary("리뷰 올리기")).question)
        assertEquals("이대로 보낼까요?", confirmCopy(RiskCategory.SEND, SendCard(null, "좋아요").summary()).question)
        // The mark belongs to a send: anything else that carries it is the plain card.
        assertNull(confirmCopy(RiskCategory.CHANGE, SendCard("김민수", "곧 가").summary()).to)
    }

    @Test
    fun aMessageReadsNaturallyInEnglishToo() {
        val saved = Lang.korean
        Lang.korean = false
        try {
            val c = confirmCopy(RiskCategory.SEND, SendCard("Anna", "On my way").summary())
            assertEquals("Send this to Anna?", c.question)
            assertEquals("Send", c.allowLabel)
            val again = confirmCopy(RiskCategory.SEND, SendCard("Anna", "On my way").summary(again = true))
            assertEquals("Send this to Anna again?", again.question)
            assertEquals("It already went out once in this task.", again.note)
            assertEquals("Post the review?", confirmCopy(RiskCategory.SEND, SendCard(null, "Nice").summary("Post the review.")).question)
        } finally {
            Lang.korean = saved
        }
    }

    @Test
    fun onlyTheSmsToolsMarkedSummaryIsAnSmsCard() {
        // The same words without the SMS tool's private marker are the generic send card (its first line is the
        // effect, asked as the question), never the SMS card with its recipient line.
        val plain = confirmCopy(RiskCategory.SEND, "문자 보내기 → 01099998888\n안녕")
        assertEquals("전송 확인", plain.kicker)
        assertEquals("문자 보내기 → 01099998888?", plain.question)
        assertEquals(listOf("안녕"), plain.details)
        assertNull(plain.note)
        // Without a first line the card has no effect to ask, so it keeps the plain question.
        assertEquals("이대로 보낼까요?", confirmCopy(RiskCategory.SEND, "tap: 보내기").question)
    }

    @Test
    fun smsToAContactNamesThePerson() {
        val c = confirmCopy(RiskCategory.SEND, SmsTool.confirmSummary("김민수 (01012345678)", "곧 가"))
        assertEquals("김민수 (01012345678)에게 이 문자를 보낼까요?", c.question)
        assertEquals(listOf("곧 가"), c.details)
        assertEquals("받는 사람 김민수 (01012345678) · 3자", c.note)
    }

    @Test
    fun callCardNamesWhoIsCalled() {
        val named = confirmCopy(RiskCategory.SEND, CallTool.confirmSummary(Recipient.Found("01012345678", "김민수", "민수")))
        assertEquals("전화 확인", named.kicker)
        assertEquals("김민수에게 전화할까요?", named.question)
        assertEquals(listOf("01012345678"), named.details)
        assertEquals("전화 걸기", named.allowLabel)
        val bare = confirmCopy(RiskCategory.SEND, CallTool.confirmSummary(Recipient.Found("01012345678")))
        assertEquals("01012345678에 전화할까요?", bare.question)
        assertTrue(bare.details.isEmpty())
        // The marker belongs to SEND: the same summary under another category is the plain card.
        assertEquals("변경 확인", confirmCopy(RiskCategory.CHANGE, CallTool.confirmSummary(Recipient.Found("01012345678"))).kicker)
    }

    @Test
    fun alarmAndTimerCardsSayWhatWillBeSet() {
        val alarm = confirmCopy(RiskCategory.CHANGE, AlarmTool.alarmSummary("07:00", listOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), "기상"))
        assertEquals("알람 확인", alarm.kicker)
        assertEquals("07:00에 알람을 맞출까요?", alarm.question)
        assertEquals(listOf("매주 월, 금", "기상"), alarm.details)
        assertEquals("맞추기", alarm.allowLabel)
        assertTrue(confirmCopy(RiskCategory.CHANGE, AlarmTool.alarmSummary("07:00", emptyList(), "")).details.isEmpty())

        val timer = confirmCopy(RiskCategory.CHANGE, AlarmTool.timerSummary(180, "라면"))
        assertEquals("타이머 확인", timer.kicker)
        assertEquals("3분 타이머를 시작할까요?", timer.question)
        assertEquals(listOf("라면"), timer.details)
        assertEquals("시작", timer.allowLabel)

        // Only the tool's own marked summary: the same words typed by anything else stay the plain card.
        assertEquals("변경 확인", confirmCopy(RiskCategory.CHANGE, "알람 설정: 07:00").kicker)
    }

    @Test
    fun newContactCardShowsTheNameAndNumber() {
        val c = confirmCopy(RiskCategory.CHANGE, ContactAdder.confirmSummary("김민수", "01012345678"))
        assertEquals("연락처 저장 확인", c.kicker)
        assertEquals("이 연락처를 저장할까요?", c.question)
        assertEquals(listOf("김민수", "01012345678"), c.details)
        assertEquals("저장", c.allowLabel)
        // An email is one more line.
        val mail = confirmCopy(RiskCategory.CHANGE, ContactAdder.confirmSummary("김민수", "01012345678", "ms@example.com"))
        assertEquals(listOf("김민수", "01012345678", "ms@example.com"), mail.details)
    }
}
