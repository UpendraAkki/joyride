package com.phoneuse.ui.usage

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.AppGraph
import com.phoneuse.app.AuthMode
import com.phoneuse.app.HostedPlan
import com.phoneuse.i18n.tr
import com.phoneuse.plans.Plans
import com.phoneuse.stats.Why
import com.phoneuse.ui.paywall.SkipKeyButton
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.pu
import com.phoneuse.usage.DailyQuota
import com.phoneuse.usage.UsageMeter
import com.phoneuse.usage.UsageWords
import java.time.ZoneId

/** What the usage bar shows now, kept current: it changes by itself after every task. Null until it is known. */
@Composable
fun rememberUsageMeter(): UsageMeter? {
    val settings = AppGraph.settings
    val mode by settings.authMode.collectAsState(null)
    val baseUrl by settings.compatibleBaseUrl.collectAsState(null)
    val server by HostedPlan.usage.collectAsState()
    val quotaUntil by DailyQuota.until.collectAsState()
    val version by AppGraph.usage.version.collectAsState()
    // A new day starts at nothing: looked at again each time the app comes to the front.
    val visible by AppGraph.uiVisible.collectAsState()
    val day = remember(visible, version) { java.time.LocalDate.now() }
    val today by produceState(-1, version, day) { value = AppGraph.usage.daily(1).last().total }
    // No AI at all: nothing is used, except by a new install, whose free tasks are all still there.
    val connected by produceState<Boolean?>(null, mode, baseUrl, version) { value = AppGraph.runner.resolveBackend() != null }
    val fresh by settings.noAiChosen.collectAsState(false)
    return remember(mode, baseUrl, server, quotaUntil, today, connected, fresh) {
        val url = baseUrl
        if (mode == null || url == null || today < 0 || connected == null) {
            null
        } else if (connected == false) {
            // Our server may already know this install: then what it has counted, not a new start.
            val known = server
            if (!fresh) null else if (known == null) UsageMeter.FIRST else UsageMeter.of(hosted = true, server = known, today = today, quotaUntil = 0L, now = System.currentTimeMillis())
        } else {
            val ownGoogleKey = mode == AuthMode.GEMINI
            UsageMeter.of(
                hosted = mode == AuthMode.COMPATIBLE && HostedPlan.isHosted(url),
                server = server,
                today = today,
                quotaUntil = if (ownGoogleKey) quotaUntil else 0L,
                now = System.currentTimeMillis(),
            )
        }
    }
}

@Composable
private fun UsageMeter.color(): Color = when {
    out -> pu.danger
    low -> pu.money
    else -> pu.accent
}

/** Draws what fills up from the side where reading starts: from the right in Arabic. */
internal fun DrawScope.fromTheStart(block: DrawScope.() -> Unit) = scale(if (layoutDirection == LayoutDirection.Rtl) -1f else 1f, 1f, block = block)

/** A few included tasks are drawn as separate pieces, so each one visibly counts; more than this is one long bar. */
private const val MAX_PIECES = 6

/**
 * The bar. It glides to its new length when a task ends; the length is read while drawing only, so nothing around it
 * is laid out again on the way.
 */
@Composable
fun UsageBar(meter: UsageMeter, modifier: Modifier = Modifier, height: Dp = 10.dp, track: Color = pu.lineSoft) {
    val target = meter.fraction ?: 0f
    val shown = remember { Animatable(0f) }
    LaunchedEffect(target) { shown.animateTo(target, Motion.Soft) }
    val color = animateColorAsState(meter.color(), tween(300), label = "usageColor")
    val pieces = meter.limit?.takeIf { it in 2..MAX_PIECES } ?: 1
    Box(
        modifier
            .height(height)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(target, 0f..1f) }
            .drawBehind {
                val gap = if (pieces > 1) size.height * 0.6f else 0f
                val w = (size.width - gap * (pieces - 1)) / pieces
                val round = CornerRadius(size.height / 2)
                fromTheStart {
                    for (i in 0 until pieces) {
                        val x = i * (w + gap)
                        drawRoundRect(track, Offset(x, 0f), Size(w, size.height), round)
                        val part = (shown.value * pieces - i).coerceIn(0f, 1f)
                        // A sliver would look like a scratch: the fill starts as a full dot.
                        if (part > 0.01f) drawRoundRect(color.value, Offset(x, 0f), Size((w * part).coerceAtLeast(size.height.coerceAtMost(w)), size.height), round)
                    }
                }
            },
    )
}

/** The home's small reminder of what is left; a tap opens Usage. */
@Composable
fun UsagePill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = pu
    val meter = rememberUsageMeter()
    AnimatedVisibility(meter != null, modifier, enter = fadeIn(Motion.fade()) + scaleIn(Motion.Card, 0.9f), exit = fadeOut(Motion.fadeOut())) {
        // Kept while it fades out.
        val shown = remember { arrayOfNulls<UsageMeter>(1) }
        meter?.let { shown[0] = it }
        val m = shown[0] ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(18.dp)
        val said = UsageWords.title(m)
        // 48dp to touch, 36dp to see.
        Box(
            Modifier
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .clickable(role = Role.Button, onClickLabel = tr("View usage", "사용량 보기"), onClick = onClick)
                .semantics(mergeDescendants = true) { contentDescription = said },
            contentAlignment = Alignment.Center,
        ) {
            Row(
                Modifier.height(36.dp).clip(shape).background(c.surface).border(1.dp, c.line, shape).padding(horizontal = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (m.fraction != null) {
                    UsageBar(m, Modifier.width(38.dp), height = 6.dp, track = c.line)
                    Spacer(Modifier.width(9.dp))
                }
                Text(UsageWords.pill(m), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (m.out) c.danger else c.text2, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** The whole answer to "how much have I used": the words, the bar, and what comes next. */
@Composable
fun UsageCard(meter: UsageMeter, modifier: Modifier = Modifier, onAddKey: (() -> Unit)? = null) {
    val c = pu
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.line, shape).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(UsageWords.title(meter), fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, color = c.text)
        if (meter.fraction != null) UsageBar(meter, Modifier.fillMaxWidth(), height = 12.dp)
        UsageWords.sub(meter, System.currentTimeMillis(), ZoneId.systemDefault())?.let {
            Text(it, fontSize = 14.sp, lineHeight = 20.sp, color = c.textSub)
        }
        if (onAddKey != null && meter.plan != UsageMeter.Plan.OWN_KEY && (meter.low || meter.out)) {
            PuButton(tr("Get my free key", "내 무료 키 받기"), onAddKey, Modifier.fillMaxWidth(), height = 52.dp, radius = 26.dp, fontSize = 16)
            SkipKeyButton()
        }
        // The key's free amount is used up for today: Pro goes on at once.
        val sales by HostedPlan.sales.collectAsState()
        if (sales == true && meter.plan == UsageMeter.Plan.OWN_KEY && meter.out) {
            PuButton(tr("Keep going with Pro", "프로로 계속하기"), { Plans.open(Why.DAY_USED_UP) }, Modifier.fillMaxWidth(), height = 52.dp, radius = 26.dp, fontSize = 16)
        }
    }
}
