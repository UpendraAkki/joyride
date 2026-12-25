package com.phoneuse.usage

import android.content.Context
import com.phoneuse.app.HostedPlan
import com.phoneuse.i18n.Lang
import com.phoneuse.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How much has been used, as the usage bar shows it. Only real limits are shown: the free tasks and Pro's month come
 * from our server. On the person's own key there is no limit from us, so the bar only appears once the provider itself
 * has said that the day's free amount is used up. Pure, so its numbers and words are unit tested.
 */
data class UsageMeter(
    val plan: Plan,
    val used: Int,
    /** How many are included; null when nothing from us limits it. */
    val limit: Int? = null,
    /** When it starts over (epoch ms); null when it never does, or isn't known. */
    val resetsAt: Long? = null,
    /** Nothing is left (until [resetsAt], if it starts over). */
    val out: Boolean = false,
) {
    /** [PACK]: tasks on our AI that were bought as a pack; they never start over, and never end with time. */
    enum class Plan { FREE_TASKS, PACK, PRO, OWN_KEY }

    /** How full the bar is, 0..1; null when there is no limit to draw it against. */
    val fraction: Float?
        get() = when {
            out -> 1f
            limit == null || limit <= 0 -> null
            else -> (used.toFloat() / limit).coerceIn(0f, 1f)
        }

    val left: Int? get() = limit?.let { (it - used).coerceAtLeast(0) }

    /** Nearly out: worth a warmer colour before the last one is gone. */
    val low: Boolean get() = !out && limit != null && (if (plan == Plan.FREE_TASKS) left == 1 else used >= limit * 0.9f)

    companion object {
        /** Before the first task: all the free ones are still there. */
        val FIRST = UsageMeter(Plan.FREE_TASKS, used = 0, limit = HostedPlan.TRIAL_TASKS)

        /**
         * What to show now. [hosted]: tasks run on our AI, whose count is [server]'s (null until it is known: no bar
         * rather than a guess). Otherwise [today] requests went out on the person's own key, and [quotaUntil] is when
         * the provider's used-up daily amount starts over (past or 0: not used up).
         */
        fun of(hosted: Boolean, server: HostedPlan.Usage?, today: Int, quotaUntil: Long, now: Long): UsageMeter? {
            if (!hosted) {
                val out = quotaUntil > now
                return UsageMeter(Plan.OWN_KEY, today, resetsAt = quotaUntil.takeIf { out }, out = out)
            }
            if (server == null || server.limit <= 0) return null
            return UsageMeter(
                plan = when {
                    server.plan == "pro" -> Plan.PRO
                    server.packTasks > 0 -> Plan.PACK
                    server.plan == "trial" -> Plan.FREE_TASKS
                    else -> Plan.PRO
                },
                used = server.used.coerceIn(0, server.limit),
                limit = server.limit,
                resetsAt = server.resetsAt,
                out = server.used >= server.limit,
            )
        }
    }
}

/** The words around the usage bar. */
object UsageWords {
    fun title(m: UsageMeter): String = when (m.plan) {
        UsageMeter.Plan.FREE_TASKS ->
            if (m.out) tr("All ${m.limit} free tasks used", "무료 작업 ${m.limit}개를 다 썼어요")
            else tr("${m.used} of ${m.limit} free tasks used", "무료 작업 ${m.limit}개 중 ${m.used}개 사용")
        UsageMeter.Plan.PACK ->
            if (m.out) tr("All your tasks are used", "작업을 다 썼어요")
            else tr("${m.left} of your tasks left", "작업 ${m.left}개 남았어요")
        UsageMeter.Plan.PRO ->
            if (m.out) tr("All ${m.limit} tasks used this month", "이번 달 작업 ${m.limit}개를 다 썼어요")
            else tr("${m.used} of ${m.limit} tasks this month", "이번 달 작업 ${m.limit}개 중 ${m.used}개 사용")
        UsageMeter.Plan.OWN_KEY -> when {
            m.out -> tr("Google's free amount for today is used up", "오늘 Google 무료 사용량을 다 썼어요")
            m.used == 1 -> tr("1 request today", "오늘 요청 1개")
            else -> tr("${m.used} requests today", "오늘 요청 ${m.used}개")
        }
    }

    /** The line under the bar: what comes next, or when it starts over. */
    fun sub(m: UsageMeter, now: Long, zone: ZoneId): String? = when (m.plan) {
        UsageMeter.Plan.FREE_TASKS ->
            if (m.out) tr("Add your own free key and I keep going.", "내 무료 키를 넣으면 계속할 수 있어요.")
            else tr("After these, your own free key keeps me going.", "그다음은 내 무료 키로 계속할 수 있어요.")
        UsageMeter.Plan.PACK ->
            if (m.out) tr("Get more tasks, or add your own free key and I keep going.", "작업을 더 받거나, 내 무료 키를 넣으면 계속할 수 있어요.")
            else tr("They wait for you: there is no end date.", "기한 없이 그대로 남아 있어요.")
        UsageMeter.Plan.PRO -> m.resetsAt?.let {
            if (m.out) tr("Starts over on ${day(it, zone)}. Until then your own free key keeps me going.", "${day(it, zone)}에 새로 시작해요. 그때까지는 내 무료 키로 계속할 수 있어요.")
            else tr("Starts over on ${day(it, zone)}", "${day(it, zone)}에 새로 시작해요")
        }
        UsageMeter.Plan.OWN_KEY ->
            if (m.out && m.resetsAt != null) startsOver(m.resetsAt, now, zone)
            else tr("You're using your own AI, so there's no limit from us.", "내 AI를 쓰고 있어서 저희 쪽 제한은 없어요.")
    }

    /** The few words of the home's small pill. */
    fun pill(m: UsageMeter): String = when (m.plan) {
        UsageMeter.Plan.FREE_TASKS -> tr("${m.left} free left", "무료 ${m.left}개 남음")
        UsageMeter.Plan.PACK, UsageMeter.Plan.PRO -> tr("${m.left} left", "${m.left}개 남음")
        UsageMeter.Plan.OWN_KEY -> if (m.out) tr("Used up today", "오늘 다 씀") else tr("${m.used} today", "오늘 ${m.used}개")
    }

    private fun startsOver(at: Long, now: Long, zone: ZoneId): String {
        val then = Instant.ofEpochMilli(at).atZone(zone)
        val time = then.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH))
        return if (then.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()) {
            tr("It starts over today at $time.", "오늘 ${time}에 새로 시작해요.")
        } else {
            tr("It starts over tomorrow at $time.", "내일 ${time}에 새로 시작해요.")
        }
    }

    private fun day(at: Long, zone: ZoneId): String {
        val then = Instant.ofEpochMilli(at).atZone(zone)
        return if (Lang.korean) then.format(DateTimeFormatter.ofPattern("M월 d일", Locale.KOREAN)) else then.format(DateTimeFormatter.ofPattern(if (Lang.arabic) "d MMMM" else "MMMM d", if (Lang.arabic) Locale.forLanguageTag("ar") else Locale.ENGLISH))
    }
}

/**
 * When Google's free daily amount on the person's own key starts over, once Google has said it is used up. Kept, so
 * the bar is still right after a restart.
 */
object DailyQuota {
    /** Google's daily amounts start over at midnight Pacific time. */
    private val PACIFIC: ZoneId = ZoneId.of("America/Los_Angeles")
    private const val PREFS = "daily_quota"
    private const val UNTIL = "until"

    private val _until = MutableStateFlow(0L)
    val until: StateFlow<Long> = _until.asStateFlow()

    internal fun nextReset(now: Long): Long =
        Instant.ofEpochMilli(now).atZone(PACIFIC).toLocalDate().plusDays(1).atStartOfDay(PACIFIC).toInstant().toEpochMilli()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile
    private var app: Context? = null

    /** Another Google key was saved: it has a day of its own. */
    fun newKey() = app?.let(::available) ?: Unit

    fun load(context: Context) {
        app = context.applicationContext
        _until.value = prefs(context).getLong(UNTIL, 0L)
    }

    /** Google refused a request because the day's free amount is used up. */
    fun usedUp(context: Context, now: Long = System.currentTimeMillis()) = set(context, nextReset(now))

    /** A request went through again (a new day, another key or a paid one). */
    fun available(context: Context) {
        if (_until.value != 0L) set(context, 0L)
    }

    private fun set(context: Context, until: Long) {
        _until.value = until
        prefs(context).edit().putLong(UNTIL, until).apply()
    }
}
