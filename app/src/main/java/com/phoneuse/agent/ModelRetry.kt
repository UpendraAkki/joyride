package com.phoneuse.agent

import com.phoneuse.i18n.tr
import com.phoneuse.model.ModelException
import com.phoneuse.model.ModelFailure
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * When and how long to retry a failed model call; shared by the main loop and the delegate helper.
 *
 * - A network error (no status) is retried [NETWORK_RETRIES] times, but only once when the stream had already sent
 *   output (a long turn that broke midway would run, and bill, all over again).
 * - A 429 or 5xx is retried [RATE_RETRIES] times with exponential backoff and jitter, waiting at least what the server
 *   asked for (Retry-After or a rate-limit reset header), never more than [MAX_WAIT_MS] at a time.
 * - A usage cap (the subscription is exhausted for hours, or Gemini's free quota for the day), our server's task
 *   limits, any other 4xx, a context overflow and a response the model ended early are never retried: the same
 *   request cannot succeed now.
 */
internal object ModelRetry {
    const val NETWORK_RETRIES = 2
    // Free tiers limit requests and tokens per minute: a long task must be able to wait a limit out (about two
    // minutes in all) instead of ending halfway.
    const val RATE_RETRIES = 8
    const val BASE_MS = 1000L
    const val MAX_WAIT_MS = 65_000L

    fun usageLimit(e: ModelException): Boolean {
        if (e.code in USAGE_CODES) return true
        val m = e.message.orEmpty()
        return e.status == 429 && (USAGE_CODES.any { m.contains(it) } || m.contains("usage limit", ignoreCase = true))
    }

    fun contextOverflow(e: ModelException): Boolean =
        e.code == "context_length_exceeded" || e.message.orEmpty().contains("context_length_exceeded") ||
            e.message.orEmpty().contains("maximum context length", ignoreCase = true) ||
            e.message.orEmpty().contains("exceeds the context window", ignoreCase = true)

    /** Whether attempt number [attempt] (0 = the first retry) may go after [e]. */
    fun shouldRetry(e: ModelException, attempt: Int): Boolean {
        // Our server's task limits are 402 and 429 too, but the same request cannot pass a minute later.
        if (!e.retryable || usageLimit(e) || contextOverflow(e) || e.code in HOSTED_FINAL) return false
        val status = e.status
        return when {
            status == null -> attempt < (if (e.afterOutput) 1 else NETWORK_RETRIES)
            status == 429 || status >= 500 -> attempt < RATE_RETRIES
            else -> false
        }
    }

    /** The wait before retry [attempt]: 1 s, 2 s, 4 s, ... plus up to 50% jitter, at least Retry-After, capped. */
    fun delayMs(e: ModelException, attempt: Int, random: Random = Random.Default): Long {
        val backoff = BASE_MS shl attempt.coerceAtMost(5)
        val jittered = backoff + (backoff * 0.5 * random.nextDouble()).toLong()
        return maxOf(jittered, e.retryAfterMs ?: 0L).coerceAtMost(MAX_WAIT_MS)
    }

    /** Calls [block], retrying as above; [onRetry] runs before each wait. Throws the last [ModelException]. */
    suspend fun <T> call(onRetry: () -> Unit = {}, random: Random = Random.Default, block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: ModelException) {
                if (!shouldRetry(e, attempt)) throw e
                onRetry()
                delay(delayMs(e, attempt, random))
                attempt++
            }
        }
    }

    /** What the user is told when a model call finally failed with [e]. */
    fun message(e: ModelException): String = when {
        // Already said in full by the plan route (planFailure), and it must not promise a reset or a quick retry.
        e.code == ModelException.PLAN_USAGE_LIMIT -> e.message.orEmpty()
        // Before the 429 below: on our server a task too long is a 429 too, and waiting does not help.
        e.code == ModelException.HOSTED_TASK_TOO_LONG -> tr(
            "This task got too long, so it stopped. Start it again in a new message.",
            "작업이 너무 길어져서 멈췄어요. 새 메시지로 다시 시작해 주세요.",
        )
        // They bought Plus: it runs on their own Gemini key, which is not pasted yet.
        e.code == ModelException.HOSTED_BYOK -> tr(
            "Plus runs on your own free Gemini key, and I'll help you get it.",
            "플러스는 내 무료 Gemini 키로 실행돼요. 받는 건 제가 도와드릴게요.",
        )
        e.code == ModelException.HOSTED_SETUP_LIMIT -> tr(
            "I can't open that page for you again. Go to aistudio.google.com/apikey, copy your key, and paste it in Settings > Your AI.",
            "그 페이지를 다시 대신 열 수 없어요. aistudio.google.com/apikey에서 키를 복사해 설정 > 내 AI에 붙여 넣어 주세요.",
        )
        e.code == ModelException.HOSTED_TRIAL_OVER -> tr(
            "Your free tasks are used up. With your own free key from Google I can keep going, and I'll help you get it.",
            "무료 작업을 다 썼어요. Google에서 받는 내 무료 키를 넣으면 계속할 수 있고, 받는 건 제가 도와드릴게요.",
        )
        e.code == ModelException.HOSTED_LIMIT -> tr(
            "You've used all of this month's tasks. Until they start over, your own free key from Google keeps me going, and I'll help you get it.",
            "이번 달 작업을 모두 썼어요. 새로 시작할 때까지는 Google에서 받는 내 무료 키로 계속할 수 있고, 받는 건 제가 도와드릴게요.",
        )
        // The key's own limit (Gemini's free tier per day, or an OpenAI key's quota): once on sale, Pro keeps going on our AI.
        e.code == ModelException.QUOTA && com.phoneuse.app.HostedPlan.sales.value != true -> tr(
            "Your key reached its usage limit. Try again after it resets.",
            "내 키가 사용 한도에 도달했어요. 한도가 초기화된 뒤 다시 해 주세요.",
        )
        e.code == ModelException.QUOTA -> tr(
            "Your key reached its usage limit. Try again after it resets, or keep going now on our AI with Pro (Settings > Plan).",
            "내 키가 사용 한도에 도달했어요. 한도가 초기화된 뒤 다시 하거나, 지금 프로로 우리 AI에서 계속할 수 있어요 (설정 > 요금제).",
        )
        usageLimit(e) -> tr(
            "You've reached your model usage limit. Try again after it resets, or switch the model or sign-in in Settings.",
            "모델 사용 한도에 도달했어요. 한도가 초기화된 뒤 다시 시도하거나 설정에서 모델이나 로그인 방식을 바꿔 주세요.",
        )
        e.status == 429 -> tr("The model is busy (rate limited). Please try again in a moment.", "모델 요청이 너무 많아요(속도 제한). 잠시 후 다시 시도해 주세요.")
        contextOverflow(e) -> tr("This conversation got too long for the model. Please start a new chat.", "대화가 너무 길어져 모델이 처리할 수 없어요. 새 대화에서 다시 시도해 주세요.")
        e.failure == ModelFailure.NETWORK -> tr("Couldn't reach the model. Check your internet connection and try again.", "모델에 연결하지 못했어요. 인터넷 연결을 확인하고 다시 시도해 주세요.")
        e.failure == ModelFailure.STREAM_ENDED -> tr("The model's answer was cut off. Please try again.", "모델 응답이 중간에 끊겼어요. 다시 시도해 주세요.")
        e.failure == ModelFailure.STOPPED_EARLY -> {
            val why = e.code?.removePrefix("incomplete:")?.let { " ($it)" }.orEmpty()
            tr("The model stopped before finishing its answer$why. Please try again.", "모델이 답을 끝내기 전에 멈췄어요$why. 다시 시도해 주세요.")
        }
        e.failure == ModelFailure.BAD_RESPONSE -> tr("The model's answer couldn't be read. Please try again.", "모델 응답을 읽지 못했어요. 다시 시도해 주세요.")
        else -> tr("Model call failed: ${e.message}", "모델 호출 실패: ${e.message}")
    }

    private val USAGE_CODES = setOf("usage_limit_reached", "usage_not_included", ModelException.QUOTA)
    private val HOSTED_FINAL = setOf(
        ModelException.HOSTED_LIMIT, ModelException.HOSTED_BYOK, ModelException.HOSTED_TASK_TOO_LONG, ModelException.HOSTED_SETUP_LIMIT,
        ModelException.HOSTED_TRIAL_OVER,
    )
}
