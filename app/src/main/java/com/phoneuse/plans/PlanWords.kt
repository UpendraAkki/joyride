package com.phoneuse.plans

import com.phoneuse.app.HostedPlan
import com.phoneuse.i18n.Lang
import com.phoneuse.i18n.tr
import com.phoneuse.stats.Why
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The words around the plans. Apart from the screen, so that what is promised beside a price can be tested. */
object PlanWords {
    /** What the plan for good will cost once the founder price is over. */
    val LATER = Price(129_000_000, "USD")

    /**
     * The first lines, by what opened the plans. [saved]: the time the bot has saved so far ("14 minutes"), if any.
     * [packUsed]: what ran out was a pack they bought, not the free tasks.
     */
    fun opening(why: Why, saved: String?, packUsed: Boolean = false): Pair<String, String> = when (why) {
        Why.USED_UP -> tr("Let's keep going!", "계속 같이 해요!") to
            if (packUsed) {
                tr("Your tasks are used up. Choose how we go on.", "작업을 다 썼어요. 어떻게 계속할지 골라 주세요.")
            } else if (saved == null) {
                tr("Your free tasks are done. Choose how we go on.", "무료 작업을 다 했어요. 어떻게 계속할지 골라 주세요.")
            } else {
                tr("Your free tasks are done, and I've saved you about $saved so far. Choose how we go on.", "무료 작업을 다 했고, 지금까지 약 $saved 아꼈어요. 어떻게 계속할지 골라 주세요.")
            }
        Why.DAY_USED_UP -> tr("Keep going today", "오늘도 계속해요") to tr(
            "Google's free amount on your key is used up for today. With Pro I run on our own AI.",
            "내 키의 오늘 Google 무료 사용량을 다 썼어요. 프로는 우리 AI로 움직여요.",
        )
        Why.SHORTCUTS -> tr("Save as many as you like", "원하는 만큼 저장하세요") to tr(
            "You've saved ${HostedPlan.FREE_SHORTCUTS} shortcuts, as many as are free. They keep working either way.",
            "무료로 저장할 수 있는 바로 하기 ${HostedPlan.FREE_SHORTCUTS}개를 다 썼어요. 저장한 것은 그대로 쓸 수 있어요.",
        )
        Why.ROUTINES -> tr("Let me do it on time", "제때 제가 할게요") to tr(
            "Your first routine that works your phone is free. More come with a plan, and reminders stay free.",
            "폰을 조작하는 루틴은 첫 번째가 무료예요. 더 만들려면 요금제가 필요하고, 알림은 계속 무료예요.",
        )
        Why.NO_KEY -> tr("Skip the key", "키 없이 쓰기") to tr(
            "With Pro I run on our own AI, and there is nothing to set up.",
            "프로는 우리 AI로 움직여서 설정할 게 없어요.",
        )
        else -> tr("Do more with me", "더 많이 맡겨 보세요") to tr(
            "Tasks on your own free key stay free, always. A plan adds what a key can't do.",
            "내 무료 키로 하는 작업은 언제나 무료예요. 요금제는 키로 못 하는 것을 더해요.",
        )
    }

    /**
     * What each plan gives, in three short lines. [ownAi]: their tasks already run on an AI of their own. [pack]: what
     * is picked is that pack of tasks, which is no plan.
     */
    fun gives(pro: Boolean, ownAi: Boolean, pack: Product? = null): List<String> = if (pack != null && pro) {
        listOf(
            tr("I run on our own AI, right away", "우리 AI로 바로 움직여요"),
            tr("${pack.tasks} tasks, to use whenever you like", "작업 ${pack.tasks}개, 원할 때 쓰세요"),
            tr("No key to set up, and no end date", "키 설정도, 기한도 없어요"),
        )
    } else if (pro) {
        listOf(
            tr("I run on our own AI, right away", "우리 AI로 바로 움직여요"),
            tr("${HostedPlan.PRO_TASKS} tasks every month", "매달 작업 ${HostedPlan.PRO_TASKS}개"),
            tr("As many shortcuts and routines as you like", "바로 하기와 루틴을 원하는 만큼"),
        )
    } else {
        listOf(
            tr("As many shortcuts as you like: one sentence, and the task is done", "바로 하기를 원하는 만큼: 한 문장이면 작업이 끝나요"),
            tr("Routines that work your phone on time", "제때 폰을 조작하는 루틴"),
            if (ownAi) tr("On the AI you use now, with no limit from us", "지금 쓰는 AI로, 저희 쪽 제한 없이") else tr("On your own free Google key, with no limit from us", "내 무료 Google 키로, 저희 쪽 제한 없이"),
        )
    }

    fun every(p: Product): String = when (p.every) {
        Every.YEAR -> tr("Yearly", "1년마다")
        Every.MONTH -> tr("Monthly", "매달")
        Every.ONCE -> if (p.pack) p.planName else tr("Once, for good", "한 번에 평생")
    }

    /** The small line under a way to pay that isn't about its price. */
    fun aside(p: Product): String? = if (p.pack) tr("No subscription", "구독이 아니에요") else null

    /** The first line once something is bought. */
    fun started(p: Product): String = if (p.pack) tr("${p.tasks} tasks are yours!", "작업 ${p.tasks}개가 생겼어요!") else tr("${p.planName} is on!", "${p.planName}가 켜졌어요!")

    fun per(p: Product): String = when (p.every) {
        Every.YEAR -> tr("a year", "1년")
        Every.MONTH -> tr("a month", "한 달")
        Every.ONCE -> tr("once", "한 번")
    }

    /** Everything that is paid, beside the button that starts it. */
    fun terms(p: Product, price: Price): String {
        val amount = price.shown()
        return when (p.every) {
            Every.YEAR -> tr("$amount a year until you cancel, whenever you like.", "해지할 때까지 1년에 $amount. 언제든 해지할 수 있어요.")
            Every.MONTH -> tr("$amount a month until you cancel, whenever you like.", "해지할 때까지 한 달에 $amount. 언제든 해지할 수 있어요.")
            Every.ONCE -> tr("$amount once. No subscription, nothing more to pay.", "$amount 한 번만 내요. 구독이 아니에요.")
        }
    }

    /**
     * What becomes of the plan they have when they buy [next] on the web; null when there is nothing to say. Our server
     * ends its renewal, and what is paid stays theirs.
     */
    fun change(mine: Bought?, next: Product, zone: ZoneId = ZoneId.systemDefault()): String? {
        if (mine == null || next.pack || mine.product == next) return null
        val day = mine.at?.let { day(it, zone) }
        return when {
            mine.goesOn == Bought.GoesOn.FOR_GOOD && next.pro -> tr("Your Plus stays yours for good.", "플러스는 평생 그대로 내 거예요.")
            mine.goesOn == Bought.GoesOn.RENEWS && day != null -> tr(
                "The plan you have stays until $day and won't renew. The new one is paid today.",
                "지금 요금제는 ${day}까지 쓰고 갱신되지 않아요. 새 요금제는 오늘 결제돼요.",
            )
            else -> null
        }
    }

    /** A plan someone has, by name and how it is paid. */
    fun name(p: Product): String = if (p.every == Every.ONCE) p.planName else "${p.planName} · ${every(p)}"

    /** How a plan someone has goes on. */
    fun goesOn(b: Bought, zone: ZoneId = ZoneId.systemDefault()): String {
        val day = b.at?.let { day(it, zone) }
        return when {
            b.goesOn == Bought.GoesOn.FOR_GOOD -> tr("Yours for good", "평생 내 거예요")
            b.goesOn == Bought.GoesOn.UNPAID -> tr("The last payment didn't go through", "마지막 결제가 되지 않았어요")
            b.goesOn == Bought.GoesOn.ENDS && day != null -> tr("Ends on $day", "${day}에 끝나요")
            b.goesOn == Bought.GoesOn.ENDS -> tr("Ends soon", "곧 끝나요")
            day != null -> tr("Renews on $day", "${day}에 갱신돼요")
            else -> tr("Renews by itself", "자동으로 갱신돼요")
        }
    }

    private fun day(at: Long, zone: ZoneId): String {
        val locale = Locale.getDefault().takeIf { it.language == Lang.tag } ?: Locale.forLanguageTag(Lang.tag)
        return Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
    }
}
