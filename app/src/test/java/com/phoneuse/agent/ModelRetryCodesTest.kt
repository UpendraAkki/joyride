package com.phoneuse.agent

import com.phoneuse.i18n.Lang
import com.phoneuse.model.ModelException
import com.phoneuse.model.ModelFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Failures that no wait can fix are not retried (each retry is a billed call), and each says what to do instead. */
class ModelRetryCodesTest {
    private fun hosted(status: Int, code: String) = ModelException(status, "server said $code", code = code)

    @Test fun ourServersTaskLimitsAreNeverRetried() {
        for (e in listOf(
            hosted(429, ModelException.HOSTED_TASK_TOO_LONG),
            hosted(402, ModelException.HOSTED_LIMIT),
            hosted(402, ModelException.HOSTED_BYOK),
            hosted(402, ModelException.HOSTED_SETUP_LIMIT),
            hosted(402, ModelException.HOSTED_TRIAL_OVER),
        )) {
            assertFalse(e.code, ModelRetry.shouldRetry(e, 0))
        }
    }

    @Test fun ourServersShortRateLimitIsStillWaitedOut() {
        assertTrue(ModelRetry.shouldRetry(ModelException(429, "rate_limited", retryAfterMs = 12_000, code = "rate_limited"), 0))
    }

    @Test fun geminisDailyQuotaIsAUsageLimit() {
        val e = ModelException(429, "You exceeded your current quota.", code = ModelException.QUOTA)
        assertTrue(ModelRetry.usageLimit(e))
        assertFalse(ModelRetry.shouldRetry(e, 0))
        // The key's own limit says it resets; Pro is named only while it can be bought.
        assertEquals("내 키가 사용 한도에 도달했어요. 한도가 초기화된 뒤 다시 해 주세요.", ModelRetry.message(e))
        com.phoneuse.app.HostedPlan.overrideSales(true)
        try {
            assertEquals("내 키가 사용 한도에 도달했어요. 한도가 초기화된 뒤 다시 하거나, 지금 프로로 우리 AI에서 계속할 수 있어요 (설정 > 요금제).", ModelRetry.message(e))
        } finally {
            com.phoneuse.app.HostedPlan.overrideSales(null)
        }
    }

    @Test fun aStreamThatBrokeAfterOutputIsRetriedOnce() {
        val e = ModelException(null, "Network error: reset", afterOutput = true, failure = ModelFailure.NETWORK)
        assertTrue(ModelRetry.shouldRetry(e, 0))
        assertFalse(ModelRetry.shouldRetry(e, 1))
    }

    @Test fun ourServersCodesSayWhatToDo() {
        assertEquals("작업이 너무 길어져서 멈췄어요. 새 메시지로 다시 시작해 주세요.", ModelRetry.message(hosted(429, ModelException.HOSTED_TASK_TOO_LONG)))
        assertEquals("플러스는 내 무료 Gemini 키로 실행돼요. 받는 건 제가 도와드릴게요.", ModelRetry.message(hosted(402, ModelException.HOSTED_BYOK)))
        assertEquals(
            "이번 달 작업을 모두 썼어요. 새로 시작할 때까지는 Google에서 받는 내 무료 키로 계속할 수 있고, 받는 건 제가 도와드릴게요.",
            ModelRetry.message(hosted(402, ModelException.HOSTED_LIMIT)),
        )
    }

    @Test fun ourServersCodesInEnglish() {
        val before = Lang.korean
        Lang.korean = false
        try {
            assertEquals("This task got too long, so it stopped. Start it again in a new message.", ModelRetry.message(hosted(429, ModelException.HOSTED_TASK_TOO_LONG)))
            // Out of free tries: the way on is the person's own free key, which the bot can fetch.
            assertEquals(
                "Your free tasks are used up. With your own free key from Google I can keep going, and I'll help you get it.",
                ModelRetry.message(hosted(402, ModelException.HOSTED_TRIAL_OVER)),
            )
            assertEquals("Plus runs on your own free Gemini key, and I'll help you get it.", ModelRetry.message(hosted(402, ModelException.HOSTED_BYOK)))
        } finally {
            Lang.korean = before
        }
    }
}
