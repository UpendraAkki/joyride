package com.phoneuse.ui.paywall

import android.app.Activity
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.HostedPlan
import com.phoneuse.app.PlayBilling
import com.phoneuse.i18n.tr
import com.phoneuse.ui.theme.CursorBubble
import com.phoneuse.ui.theme.EyeCursor
import com.phoneuse.ui.theme.EyeMood

private val Bg = Color(0xFF101014)
private val Card = Color(0xFF1A1A1E)
private val Ink = Color(0xFFE6E6E6)
private val Muted = Color(0xFFA1A1A6)
private val Blue = Color(0xFF408BFF)

/** The three plans. Plus and Pro come monthly or yearly; Own it is Plus, paid once. */
private enum class Plan { PLUS, OWN_IT, PRO }

private fun product(plan: Plan, yearly: Boolean): String = when (plan) {
    Plan.PLUS -> if (yearly) HostedPlan.PRODUCT_PLUS_YEARLY else HostedPlan.PRODUCT_PLUS_MONTHLY
    Plan.OWN_IT -> HostedPlan.PRODUCT_OWN_IT
    Plan.PRO -> if (yearly) HostedPlan.PRODUCT_PRO_YEARLY else HostedPlan.PRODUCT_PRO
}

/** Shown until Play's own (local currency) prices load. */
private val FALLBACK_PRICES = mapOf(
    HostedPlan.PRODUCT_PLUS_MONTHLY to "$7.99",
    HostedPlan.PRODUCT_PLUS_YEARLY to "$59.99",
    HostedPlan.PRODUCT_OWN_IT to "$99",
    HostedPlan.PRODUCT_PRO to "$19.99",
    HostedPlan.PRODUCT_PRO_YEARLY to "$149.99",
)

/** Own it's later price, struck through while the founder price lasts. */
private const val OWN_IT_LATER = "$129"

/**
 * The plans, Joyride-dark. Live tasks on the person's own key are free and stay free; the plans sell what a key
 * can't do: shortcuts, routines, and (Pro) our AI with nothing to set up. It leads with the time the bot already
 * saved, or with why it opened (a fourth shortcut, a first routine). Each purchase goes to our server, which
 * checks it with Google. [onOwnKey] takes the person to their key once an own-key plan is bought without one.
 */
@Composable
fun PaywallScreen(onClose: () -> Unit, onOwnKey: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf(Plan.PLUS) }
    var yearly by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val billing = remember { PlayBilling(context, scope) }
    // The Play connection ends with the paywall; owned plans are confirmed again on each app start (PlayBilling).
    DisposableEffect(billing) { onDispose { billing.close() } }
    LaunchedEffect(billing) { billing.loadProducts() }
    val prices by billing.prices.collectAsState()
    fun price(id: String) = prices[id] ?: FALLBACK_PRICES[id].orEmpty()
    val saved by com.phoneuse.app.TimeSaved.seconds.collectAsState()
    LaunchedEffect(Unit) { com.phoneuse.app.TimeSaved.load(context) }
    val reason by HostedPlan.paywallReason.collectAsState()
    DisposableEffect(Unit) { onDispose { HostedPlan.paywallReason.value = null } }
    // Active now: an own-key plan needs the person's key next (if there is none yet); Pro is ready to use.
    fun finished(outcome: PlayBilling.Outcome) {
        outcome.message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        outcome.product?.let { if (it in HostedPlan.OWN_KEY_PRODUCTS) onOwnKey() else onClose() }
    }
    val usage by HostedPlan.usage.collectAsState()
    val savedLabel = saved?.let { com.phoneuse.app.TimeSaved.label(it) }

    Column(
        Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            Text("✕", Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClose).padding(12.dp), color = Muted, fontSize = 18.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            EyeCursor(EyeMood.HAPPY, Modifier.size(84.dp))
            Spacer(Modifier.width(6.dp))
            CursorBubble(
                when {
                    savedLabel != null -> tr("I've saved you $savedLabel so far!", "지금까지 $savedLabel 아껴 드렸어요!")
                    (usage?.used ?: 0) >= HostedPlan.TRIAL_TASKS -> tr("That was fun! Keep me?", "재밌었죠! 계속 함께할까요?")
                    else -> tr("Let's keep going!", "계속 같이 해요!")
                },
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            reason ?: tr("Keep it saving you time", "계속 시간을 아껴 드릴게요"),
            color = Ink, fontSize = 25.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            tr(
                "Tasks on your own free key stay free, always. Plans add what a key can't do.",
                "내 무료 키로 하는 작업은 언제나 무료예요. 요금제는 키로는 못 하는 것을 더해요.",
            ),
            color = Muted, fontSize = 15.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        PeriodSwitch(yearly) { yearly = it }
        Spacer(Modifier.height(14.dp))
        PlanCard(
            selected = plan == Plan.PLUS, badge = tr("Most popular", "가장 인기"),
            title = tr("Plus", "플러스"), price = price(product(Plan.PLUS, yearly)), was = null,
            per = if (yearly) tr("/yr", "/년") else tr("/mo", "/월"),
            lines = listOf(
                tr("Unlimited shortcuts: one sentence does a 20-tap task", "무제한 바로 하기: 한 문장으로 20번 탭할 일을"),
                tr("Routines that start on time, one tap after unlock", "정해진 때 시작하는 루틴, 잠금 해제 후 한 번 탭"),
                tr("On your own free Gemini key. We never charge for usage", "내 무료 Gemini 키로. 사용량에는 절대 요금 없음"),
            ),
        ) { plan = Plan.PLUS }
        Spacer(Modifier.height(12.dp))
        PlanCard(
            selected = plan == Plan.OWN_IT, badge = tr("Founder price", "창립 기념가"),
            title = tr("Own it", "평생 소장"), price = price(HostedPlan.PRODUCT_OWN_IT), was = OWN_IT_LATER.takeIf { HostedPlan.PRODUCT_OWN_IT !in prices },
            per = tr(" once", " 한 번"),
            lines = listOf(
                tr("Everything in Plus, for good", "플러스의 모든 것, 평생"),
                tr("Pay once. No subscription", "한 번 결제. 구독 없음"),
            ),
        ) { plan = Plan.OWN_IT }
        Spacer(Modifier.height(12.dp))
        PlanCard(
            selected = plan == Plan.PRO, badge = tr("No key needed", "키 필요 없음"),
            title = tr("Pro", "프로"), price = price(product(Plan.PRO, yearly)), was = null,
            per = if (yearly) tr("/yr", "/년") else tr("/mo", "/월"),
            lines = listOf(
                tr("Runs on our AI. Nothing to set up", "우리 AI로 실행, 설정할 것 없음"),
                tr("300 tasks a month", "한 달 300개 작업"),
                tr("Everything in Plus", "플러스의 모든 기능"),
            ),
        ) { plan = Plan.PRO }
        Spacer(Modifier.height(22.dp))
        val label = if (busy) tr("Opening Google Play…", "Google Play 여는 중…") else tr("Continue", "계속하기")
        Text(
            label,
            Modifier.fillMaxWidth().height(60.dp).clip(CircleShape).background(Color.White)
                .clickable(enabled = !busy, role = Role.Button) {
                    val activity = context as? Activity ?: return@clickable
                    busy = true
                    billing.buy(activity, product(plan, yearly)) { outcome ->
                        busy = false
                        finished(outcome)
                    }
                }
                .padding(top = 18.dp),
            color = Color.Black, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            tr(
                "Free forever: unlimited tasks on your own key and ${HostedPlan.FREE_SHORTCUTS} shortcuts. Cancel anytime in Google Play.",
                "평생 무료: 내 키로 무제한 작업, 바로 하기 ${HostedPlan.FREE_SHORTCUTS}개. Google Play에서 언제든 해지할 수 있어요.",
            ),
            color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(tr("Restore purchase", "구매 복원"), Modifier.clickable { billing.restore(::finished) }.padding(8.dp), color = Muted, fontSize = 13.sp)
            Text(tr("Not now", "나중에"), Modifier.clickable(onClick = onClose).padding(8.dp), color = Muted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(18.dp))
    }
}

/** Monthly or yearly for Plus and Pro; yearly says what it saves. */
@Composable
private fun PeriodSwitch(yearly: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.clip(CircleShape).background(Card).padding(4.dp)) {
        listOf(false to tr("Monthly", "월간"), true to tr("Yearly · save 37%", "연간 · 37% 절약")).forEach { (y, text) ->
            val on = y == yearly
            Text(
                text,
                Modifier.clip(CircleShape).background(if (on) Color(0xFF2A2A30) else Color.Transparent)
                    .clickable(role = Role.Tab) { onChange(y) }.padding(horizontal = 16.dp, vertical = 8.dp),
                color = if (on) Ink else Muted, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun PlanCard(selected: Boolean, badge: String, title: String, price: String, was: String?, per: String, lines: List<String>, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val edge by animateColorAsState(if (selected) Blue else Color(0x1FFFFFFF), label = "edge")
    val lift by animateFloatAsState(if (selected) 1f else 0.97f, spring(dampingRatio = 0.6f), label = "lift")
    Column(
        Modifier.fillMaxWidth().graphicsLayer { scaleX = lift; scaleY = lift }.clip(shape).background(Card)
            .border(if (selected) 2.dp else 1.dp, edge, shape).clickable(role = Role.RadioButton, onClick = onClick).padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(22.dp).clip(CircleShape).border(2.dp, if (selected) Blue else Muted, CircleShape).padding(4.dp)
                    .clip(CircleShape).background(if (selected) Blue else Color.Transparent),
            )
            Spacer(Modifier.width(10.dp))
            Text(title, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            Text(badge, Modifier.clip(CircleShape).background(Color(0x33408BFF)).padding(horizontal = 9.dp, vertical = 3.dp), color = Color(0xFF8FC0FF), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                if (was != null) Text(was, color = Muted, fontSize = 13.sp, textDecoration = TextDecoration.LineThrough)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(price, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text(per, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 3.dp))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        lines.forEach { Text("✓  $it", color = Color(0xFFCFCFD4), fontSize = 14.sp, modifier = Modifier.padding(vertical = 2.dp)) }
    }
}
