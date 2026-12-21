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
        assertEquals("모델 사용 한도에 도달했어요. 한도가 초기화된 뒤 다시 시도하거나 설정에서 모델이나 로그인 방식을 바꿔 주세요.", ModelRetry.message(e))
    }

    @Test fun aStreamThatBrokeAfterOutputIsRetriedOnce() {
        val e = ModelException(null, "Network error: reset", afterOutput = true, failure = ModelFailure.NETWORK)
        assertTrue(ModelRetry.shouldRetry(e, 0))
        assertFalse(ModelRetry.shouldRetry(e, 1))
    }

    @Test fun ourServersCodesSayWhatToDo() {
        assertEquals("작업이 너무 길어져서 멈췄어요. 새 메시지로 다시 시작해 주세요.", ModelRetry.message(hosted(429, ModelException.HOSTED_TASK_TOO_LONG)))
        assertEquals("내 키 요금제는 내 Gemini 키로 실행돼요. 설정 > AI 모델에서 키를 붙여 넣어 주세요.", ModelRetry.message(hosted(402, ModelException.HOSTED_BYOK)))
        assertEquals("지금 요금제에 포함된 작업을 모두 썼어요. 계속하려면 설정의 요금제를 확인해 주세요.", ModelRetry.message(hosted(402, ModelException.HOSTED_LIMIT)))
    }

    @Test fun ourServersCodesInEnglish() {
        val before = Lang.korean
        Lang.korean = false
        try {
            assertEquals("This task got too long, so it stopped. Start it again in a new message.", ModelRetry.message(hosted(429, ModelException.HOSTED_TASK_TOO_LONG)))
            assertEquals("Your Own key plan runs on your own Gemini key. Paste it in Settings > AI model.", ModelRetry.message(hosted(402, ModelException.HOSTED_BYOK)))
        } finally {
            Lang.korean = before
        }
    }
}
