package com.phoneuse.app

import com.phoneuse.agent.UserGate
import com.phoneuse.risk.RiskCategory
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RestingGateTest {
    private val said = mutableListOf<Boolean>()

    private fun gate(answerAfter: Long, after: Long) = RestingGate(
        object : UserGate {
            override suspend fun confirm(category: RiskCategory, summary: String): Boolean {
                delay(answerAfter)
                return true
            }

            override suspend fun ask(question: String, options: List<String>): String {
                delay(answerAfter)
                return "yes"
            }

            override suspend fun handToUser(reason: String) = delay(answerAfter)
        },
        after,
    ) { said += it }

    @Test fun anAnswerInTimeKeepsTheScreenOn() = runBlocking {
        assertTrue(gate(answerAfter = 0, after = 60_000).confirm(RiskCategory.SEND, "Send?"))
        assertEquals(emptyList<Boolean>(), said)
    }

    @Test fun theScreenRestsWhileAQuestionWaitsAndIsHeldAgainAfterIt() = runBlocking {
        assertEquals("yes", gate(answerAfter = 200, after = 10).ask("Which one?", emptyList()))
        assertEquals(listOf(true, false), said)
    }

    @Test fun aPhoneInTheirHandsIsNotHeldOn() = runBlocking {
        gate(answerAfter = 100, after = 60_000).handToUser("Log in")
        assertEquals(listOf(true, false), said)
    }
}
