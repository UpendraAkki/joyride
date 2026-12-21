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

private enum class Plan(val product: String) { PRO(HostedPlan.PRODUCT_PRO), OWN_KEY(HostedPlan.PRODUCT_BYOK) }

/**
 * After the free tries: two plans, Joyride-dark. Pro runs on our AI with nothing to set up; Own key runs on the
 * person's free Gemini key for less. Both are Play subscriptions; the server checks each purchase with Google.
 * [onOwnKey] takes the person to paste their key once the Own key plan is bought.
 */
@Composable
fun PaywallScreen(onClose: () -> Unit, onOwnKey: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf(Plan.PRO) }
    var busy by remember { mutableStateOf(false) }
    val billing = remember { PlayBilling(context, scope) }
    // The Play connection ends with the paywall; owned plans are confirmed again on each app start (PlayBilling).
    DisposableEffect(billing) { onDispose { billing.close() } }
    LaunchedEffect(billing) { billing.loadProducts() }
    // Active now: the Own key plan needs the person's key next; Pro is ready to use.
    fun finished(outcome: PlayBilling.Outcome) {
        outcome.message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        outcome.product?.let { if (it == HostedPlan.PRODUCT_BYOK) onOwnKey() else onClose() }
    }
    val usage by HostedPlan.usage.collectAsState()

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
                if ((usage?.used ?: 0) >= HostedPlan.TRIAL_TASKS) tr("That was fun! Keep me?", "재밌었죠! 계속 함께할까요?")
                else tr("Let's keep going!", "계속 같이 해요!"),
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            tr("Your phone, done for you", "휴대폰 일, 대신 해 드려요"),
            color = Ink, fontSize = 25.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            tr("Taps, typing, scrolling, across any app. Cancel anytime in Google Play.", "어떤 앱이든 탭, 입력, 스크롤까지. Google Play에서 언제든 해지할 수 있어요."),
            color = Muted, fontSize = 15.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(22.dp))
        PlanCard(
            selected = plan == Plan.PRO, badge = tr("Easiest", "가장 간편"),
            title = tr("Pro", "프로"), price = "$19.99", was = null,
            lines = listOf(
                tr("Runs on our AI. Nothing to set up", "우리 AI로 실행, 설정할 것 없음"),
                tr("300 tasks a month", "한 달 300개 작업"),
                tr("Live voice, routines, shortcuts", "실시간 음성, 루틴, 바로 하기"),
            ),
        ) { plan = Plan.PRO }
        Spacer(Modifier.height(12.dp))
        PlanCard(
            selected = plan == Plan.OWN_KEY, badge = tr("32% off", "32% 할인"),
            title = tr("Own key", "내 키"), price = "$8.78", was = "$12.99",
            lines = listOf(
                tr("Use your free Gemini key from Google", "Google의 무료 Gemini 키 사용"),
                tr("Up to 10,000 actions a day, free from Google", "하루 최대 10,000번 동작 (Google 무료)"),
                tr("Everything in Pro", "프로의 모든 기능"),
            ),
        ) { plan = Plan.OWN_KEY }
        Spacer(Modifier.height(22.dp))
        val label = if (busy) tr("Opening Google Play…", "Google Play 여는 중…") else tr("Continue", "계속하기")
        Text(
            label,
            Modifier.fillMaxWidth().height(60.dp).clip(CircleShape).background(Color.White)
                .clickable(enabled = !busy, role = Role.Button) {
                    val activity = context as? Activity ?: return@clickable
                    busy = true
                    billing.buy(activity, plan.product) { outcome ->
                        busy = false
                        finished(outcome)
                    }
                }
                .padding(top = 18.dp),
            color = Color.Black, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(tr("Restore purchase", "구매 복원"), Modifier.clickable { billing.restore(::finished) }.padding(8.dp), color = Muted, fontSize = 13.sp)
            Text(tr("Not now", "나중에"), Modifier.clickable(onClick = onClose).padding(8.dp), color = Muted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun PlanCard(selected: Boolean, badge: String, title: String, price: String, was: String?, lines: List<String>, onClick: () -> Unit) {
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
                    Text(tr("/mo", "/월"), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 3.dp))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        lines.forEach { Text("✓  $it", color = Color(0xFFCFCFD4), fontSize = 14.sp, modifier = Modifier.padding(vertical = 2.dp)) }
    }
}
