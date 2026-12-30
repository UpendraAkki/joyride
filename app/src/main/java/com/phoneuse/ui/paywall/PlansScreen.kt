package com.phoneuse.ui.paywall

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color as AndroidColor
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import com.phoneuse.app.HostedPlan
import com.phoneuse.app.TimeSaved
import com.phoneuse.i18n.tr
import com.phoneuse.plans.Bought
import com.phoneuse.plans.Every
import com.phoneuse.plans.PlanWords
import com.phoneuse.plans.Plans
import com.phoneuse.plans.Price
import com.phoneuse.plans.Product
import com.phoneuse.ui.setup.Headline
import com.phoneuse.ui.setup.Sub
import com.phoneuse.ui.theme.skyBackdrop
import com.phoneuse.ui.theme.pane
import com.phoneuse.ui.theme.ActionInk
import com.phoneuse.ui.theme.AppFont
import com.phoneuse.ui.theme.BigButton
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.CodeFont
import com.phoneuse.ui.theme.EyeCursor
import com.phoneuse.ui.theme.EyeMood
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.MonoStyle
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.TextLink
import com.phoneuse.ui.theme.enter
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.theme.squeeze
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long the shop may take to name its prices before the page goes on without them. */
private const val PRICES_WAIT_MS = 4_000L

/**
 * The plans ([Plans]) over any screen of the app, its sheets and the first run included: a page that glides up, and down
 * again. One thing to pick and one button, with everything that is paid said right beside it.
 */
@Composable
fun PlansOverlay() {
    val state by Plans.state.collectAsState()
    val shown = remember { MutableTransitionState(false) }
    shown.targetState = state.open
    if (!shown.currentState && !shown.targetState) return
    // A window of its own starts with the phone's text size, not with the one set in the app.
    val textSize = LocalDensity.current
    Dialog(Plans::back, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        WholeScreen()
        CompositionLocalProvider(LocalDensity provides textSize) {
            AnimatedVisibility(
                shown,
                Modifier.fillMaxSize(),
                // Without a bounce: past its place, the page would show what is under it.
                enter = slideInVertically(spring(1f, 420f, IntOffset.VisibilityThreshold)) { it },
                exit = slideOutVertically(spring(1f, 520f, IntOffset.VisibilityThreshold)) { it },
                label = "plans",
            ) { Pages(state) }
        }
    }
}

/** The page's own window: up to the edges, without a shade or a motion of its own, and with bar icons that can be read. */
@Composable
@Suppress("DEPRECATION")
private fun WholeScreen() {
    val dark = pu.dark
    val view = LocalView.current
    DisposableEffect(view, dark) {
        (view.parent as? DialogWindowProvider)?.window?.apply {
            setDimAmount(0f)
            setWindowAnimations(-1)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            statusBarColor = AndroidColor.TRANSPARENT
            navigationBarColor = AndroidColor.TRANSPARENT
            isNavigationBarContrastEnforced = false
            val icons = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            insetsController?.setSystemBarsAppearance(if (dark) 0 else icons, icons)
        }
        onDispose { }
    }
}

@Composable
private fun Pages(state: Plans.State) {
    val ahead = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    Box(Modifier.fillMaxSize().skyBackdrop().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        AnimatedContent(
            state.page,
            Modifier.widthIn(max = 520.dp).fillMaxSize(),
            transitionSpec = {
                val way = if (targetState > initialState) ahead else -ahead
                val glide = Motion.page(IntOffset.VisibilityThreshold)
                (fadeIn(Motion.fade()) + slideInHorizontally(glide) { way * it / 5 }) togetherWith
                    (fadeOut(Motion.fadeOut()) + slideOutHorizontally(glide) { -way * it / 8 })
            },
            label = "planPages",
        ) { page ->
            when (page) {
                Plans.Page.CHOOSE -> ChoosePage(state)
                Plans.Page.MINE -> MinePage(state)
                Plans.Page.CODE -> CodePage(state)
                Plans.Page.PAY -> PayPage(state)
                Plans.Page.DONE -> DonePage(state)
            }
        }
    }
}

/**
 * A page: its words in the middle, scrolling where they don't fit, and what to tap always at the bottom, under the
 * thumb. The way out stays in sight at the top; [onBack] leads one page back instead. Where it is tight (a small phone,
 * large text) the [quiet] choices leave the bottom and come after the words, so that the words keep the room.
 */
@Composable
private fun Frame(
    onBack: (() -> Unit)? = null,
    buttons: @Composable ColumnScope.() -> Unit,
    quiet: (@Composable () -> Unit)? = null,
    words: @Composable ColumnScope.(tight: Boolean) -> Unit,
) {
    val c = pu
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tight = maxHeight / LocalDensity.current.fontScale < 600.dp
        Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(scroll).heightIn(min = maxHeight).padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    words(tight)
                    if (tight) quiet?.invoke()
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    // A fine line says that there is more above.
                    .drawBehind { if (scroll.canScrollForward) drawRect(c.line, size = Size(size.width, 1.dp.toPx())) }
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                buttons()
                if (!tight) quiet?.invoke()
            }
        }
        if (onBack != null) RoundIcon(PuIcons.Back, tr("Back", "뒤로"), onBack, Modifier.align(Alignment.TopStart))
        RoundIcon(PuIcons.Close, tr("Close", "닫기"), Plans::close, Modifier.align(Alignment.TopEnd))
    }
}

/** 48dp to touch, 34dp to see. */
@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier) {
    val c = pu
    Box(
        modifier.padding(6.dp).size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(c.segmentBg), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.text2, modifier = Modifier.size(18.dp))
        }
    }
}

/** What went wrong, above the button that was tapped; it makes room for itself. */
@Composable
private fun Note(note: String?) {
    val last = remember { arrayOf("") }
    note?.let { last[0] = it }
    AnimatedVisibility(
        note != null,
        enter = expandVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeIn(Motion.fade()),
        exit = shrinkVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeOut(Motion.fadeOut()),
    ) {
        Text(
            last[0], Modifier.fillMaxWidth().padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
            fontSize = 14.5.sp, lineHeight = 20.sp, color = pu.danger, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ChoosePage(state: Plans.State) {
    val c = pu
    val context = LocalContext.current
    // Not the context: that is the dialog's own, and the shops need the activity under it.
    val activity = LocalActivity.current
    val prices by Plans.shop.prices.collectAsState()
    val mine by HostedPlan.bought.collectAsState()
    var asked by rememberSaveable { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) {
        asked = false
        val loading = launch { runCatching { Plans.shop.load(context) } }
        withTimeoutOrNull(PRICES_WAIT_MS) { loading.join() }
        asked = true
    }
    // Google Play names every price itself. On the web the price list holds wherever the shop has no price of its own.
    fun price(p: Product): Price? = prices?.get(p) ?: p.listPrice.takeIf { !HostedPlan.IN_PLAY && (asked || prices != null) }
    val saved by TimeSaved.seconds.collectAsState()
    LaunchedEffect(Unit) { TimeSaved.load(context) }
    val usage by HostedPlan.usage.collectAsState()
    val (title, line) = PlanWords.opening(state.why, saved?.let(TimeSaved::label), packUsed = (usage?.packTasks ?: 0) > 0)
    val pick = state.pick
    // The pack of tasks, where it is sold. One that is picked stays on the page whatever is learnt meanwhile.
    val packs = pick.pack || remember(mine, prices, asked) { HostedPlan.sellsPack(context) }
    val cost = price(pick)
    // What goes on by itself isn't bought twice.
    val has = mine?.takeIf { it.holds }?.product

    Frame(
        buttons = {
            Note(state.note)
            BigButton(
                when {
                    pick == has -> tr("This is your plan", "지금 쓰는 요금제예요")
                    cost == null && asked -> tr("Try again", "다시 시도")
                    else -> tr("Get ${pick.planName}", "${pick.planName} 시작하기")
                },
                { if (cost == null) tries++ else activity?.let(Plans::buy) },
                enabled = pick != has && (cost != null || asked), loading = state.busy,
            )
            Text(
                when {
                    cost != null -> PlanWords.terms(pick, cost)
                    asked -> tr("Google Play doesn't show the plans right now.", "지금 Google Play에서 요금제를 볼 수 없어요.")
                    else -> " "
                },
                Modifier.padding(top = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
                fontSize = 13.5.sp, lineHeight = 18.sp, color = c.text2, textAlign = TextAlign.Center,
            )
        },
        quiet = {
            if (!HostedPlan.IN_PLAY && cost != null) {
                PlanWords.change(mine, pick)?.let { Text(it, Modifier.padding(top = 6.dp), fontSize = 13.5.sp, lineHeight = 18.sp, color = c.text2, textAlign = TextAlign.Center) }
            }
            Links {
                if (!state.ownAi && mine == null) TextLink(tr("Get my free key instead", "대신 내 무료 키 받기"), Plans::freeKey, color = c.accentText)
                if (mine == null) TextLink(tr("Bring my plan back", "내 요금제 되찾기"), { Plans.bringBack(context) })
            }
        },
    ) { tight ->
        EyeCursor(EyeMood.HAPPY, Modifier.size(if (tight) 48.dp else 76.dp))
        Spacer(Modifier.height(if (tight) 2.dp else 8.dp))
        Headline(title, Modifier.semantics { heading() }, center = true)
        // Where it is tight, the plans and what they cost come first.
        if (!tight) Sub(line, center = true)
        val at = animateFloatAsState(if (pick.pro) 0f else 1f, Motion.Page, label = "planTab")
        PlanTabs(pick.pro, at, state.ownAi, { Plans.pick(Product.like(pick, it, has)) }, Modifier.padding(top = if (tight) 14.dp else 18.dp))
        // Both plans lie here on top of each other, as high as the taller one: looking at the other one moves nothing
        // around it, and lays out nothing either.
        val ahead = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
        Box(Modifier.fillMaxWidth()) {
            for (pro in listOf(true, false)) {
                val seen = pro == pick.pro
                Column(Modifier.fillMaxWidth().beside(seen, if (pro) -ahead else ahead) { if (pro) at.value else 1f - at.value }) {
                    Column(Modifier.padding(start = 6.dp, end = 6.dp, top = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        PlanWords.gives(pro, state.ownAi, pick.takeIf { it.pack }).forEach { Given(it) }
                    }
                    val month = price(if (pro) Product.PRO_MONTHLY else Product.PLUS_MONTHLY)
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        // Whoever has Plus for good needs no other way to pay for it.
                        Product.offers(pro, has, packs).forEach { p -> Offer(p, price(p), month, picked = p == pick, mine = p == has, enabled = seen) { Plans.pick(p) } }
                    }
                }
            }
        }
    }
}

/**
 * One of two parts that share a place. [away] is 0 while it is the one [seen] and 1 while the other is: it goes to its
 * [side] and fades, and only then the other comes.
 */
private fun Modifier.beside(seen: Boolean, side: Int, away: () -> Float): Modifier = this
    .zIndex(if (seen) 1f else 0f)
    .graphicsLayer {
        val gone = away()
        alpha = (1f - 2f * gone).coerceIn(0f, 1f)
        translationX = side * gone * 32.dp.toPx()
    }
    .then(if (seen) Modifier else Modifier.clearAndSetSemantics { })

/** Quiet choices side by side, or under each other where they don't fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Links(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.Center) { content() }
}

/** The two plans side by side; the light behind the one looked at glides over, as [at] goes from 0 (Pro) to 1 (Plus). */
@Composable
private fun PlanTabs(pro: Boolean, at: State<Float>, ownAi: Boolean, onPick: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = pu
    Row(
        modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(22.dp))
            .background(c.segmentBg)
            .drawBehind {
                val edge = 4.dp.toPx()
                val room = size.width / 2 - edge
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width / 2 - at.value * room else edge + at.value * room
                drawRoundRect(c.segmentOn, Offset(x, edge), Size(room, size.height - 2 * edge), CornerRadius(18.dp.toPx()))
            }
            .selectableGroup(),
    ) {
        PlanTab(Product.PRO_YEARLY.planName, tr("Nothing to set up", "설정할 게 없어요"), pro, Modifier.weight(1f)) { onPick(true) }
        PlanTab(
            Product.PLUS_YEARLY.planName, if (ownAi) tr("With your own AI", "내 AI로") else tr("With your free key", "내 무료 키로"),
            !pro, Modifier.weight(1f),
        ) { onPick(false) }
    }
}

@Composable
private fun PlanTab(name: String, line: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = pu
    val ink by animateColorAsState(if (on) c.text else c.text2, Motion.fade(), label = "planTabInk")
    Column(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(24.dp))
            .selectable(on, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(name, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = ink, textAlign = TextAlign.Center)
        Text(line, fontSize = 13.sp, lineHeight = 17.sp, color = c.text2, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Given(text: String) {
    val c = pu
    Row {
        Icon(PuIcons.Check, null, tint = c.accent, modifier = Modifier.padding(top = 1.dp).size(19.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 21.sp, color = c.text)
    }
}

/** One way to pay. What is paid stands out; a year's part of a month is only a help beside it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Offer(p: Product, price: Price?, month: Price?, picked: Boolean, mine: Boolean, enabled: Boolean, onPick: () -> Unit) {
    val c = pu
    val shape = RoundedCornerShape(20.dp)
    val touch = remember { MutableInteractionSource() }
    val edge by animateColorAsState(if (picked) c.accent else c.line, Motion.fade(), label = "offerEdge")
    val fill by animateColorAsState(if (picked) c.accentSoft else c.surface, Motion.fade(), label = "offerFill")
    val badge = if (mine) tr("Yours", "내 요금제") else when (p.every) {
        Every.YEAR -> if (price != null && month != null) Price.saving(price, month)?.let { tr("Save $it%", "$it% 절약") } else null
        Every.ONCE -> if (p.pack) null else tr("Founder price", "첫 고객 가격")
        Every.MONTH -> null
    }
    val small = when {
        p.pack -> PlanWords.aside(p)
        p.every == Every.YEAR && price != null -> tr("${price.aMonth().shown()} a month", "한 달에 ${price.aMonth().shown()}")
        // Said only beside the price it is about.
        p.every == Every.ONCE && price == p.listPrice -> tr("Later ${PlanWords.LATER.shown()}", "나중에는 ${PlanWords.LATER.shown()}")
        else -> null
    }
    Row(
        Modifier
            .fillMaxWidth()
            .squeeze(touch, 0.985f)
            .clip(shape)
            .background(fill)
            .border(if (picked) 2.dp else 1.dp, edge, shape)
            .selectable(picked, touch, LocalIndication.current, enabled = enabled, role = Role.RadioButton, onClick = onPick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tick(picked)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(PlanWords.every(p), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = c.text)
                if (badge != null) {
                    Text(
                        badge, Modifier.clip(CircleShape).background(ActionInk).padding(horizontal = 9.dp, vertical = 2.dp),
                        fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1,
                    )
                }
            }
            if (small != null) Text(small, fontSize = 13.sp, lineHeight = 18.sp, color = c.text2)
        }
        Spacer(Modifier.width(10.dp))
        if (price == null) {
            Box(Modifier.size(56.dp, 16.dp).clip(CircleShape).background(c.line))
        } else {
            Column(horizontalAlignment = Alignment.End) {
                Text(price.shown(), style = MonoStyle, fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = c.text, maxLines = 1)
                Text(PlanWords.per(p), fontSize = 13.sp, lineHeight = 17.sp, color = c.text2, maxLines = 1)
            }
        }
    }
}

/** An empty ring that fills, with its tick, when it is the one. */
@Composable
private fun Tick(on: Boolean) {
    val c = pu
    val full = animateFloatAsState(if (on) 1f else 0f, Motion.Card, label = "tick")
    Box(
        Modifier.size(24.dp).drawBehind {
            val line = 2.dp.toPx()
            drawCircle(c.radioOff, size.minDimension / 2 - line / 2, style = Stroke(line))
            drawCircle(c.accent, size.minDimension / 2 * full.value.coerceAtLeast(0f), alpha = full.value.coerceIn(0f, 1f))
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            PuIcons.Check, null, tint = Color.White,
            modifier = Modifier.size(16.dp).graphicsLayer {
                scaleX = full.value
                scaleY = full.value
                alpha = full.value.coerceIn(0f, 1f)
            },
        )
    }
}

/** The plan someone has: how it goes on, its code, and where it is changed or cancelled. */
@Composable
private fun MinePage(state: Plans.State) {
    val c = pu
    val context = LocalContext.current
    val activity = LocalActivity.current
    val sales by HostedPlan.sales.collectAsState()
    val bought by HostedPlan.bought.collectAsState()
    // Kept while its page leaves, should the plan have ended meanwhile.
    val last = remember { arrayOfNulls<Bought>(1) }
    bought?.let { last[0] = it }
    val mine = last[0]
    LaunchedEffect(bought == null) { if (bought == null) if (sales == true) Plans.choose() else Plans.close() }
    if (mine == null) return
    val unpaid = mine.goesOn == Bought.GoesOn.UNPAID
    Frame(
        buttons = {
            Note(state.note)
            // The copy from Google Play can't open the web shop's page.
            if (if (mine.web) !HostedPlan.IN_PLAY else mine.goesOn != Bought.GoesOn.FOR_GOOD) {
                val label = when {
                    unpaid -> tr("Look at the payment", "결제 확인하기")
                    mine.goesOn == Bought.GoesOn.FOR_GOOD -> tr("See my receipt", "영수증 보기")
                    else -> tr("Change or cancel", "변경 또는 해지")
                }
                PuButton(
                    label, { activity?.let(Plans::manage) }, Modifier.fillMaxWidth(),
                    kind = if (unpaid) ButtonKind.PRIMARY else ButtonKind.OUTLINE, height = 54.dp, radius = 27.dp, loading = state.busy, fontSize = 16,
                )
            }
            if (sales == true) TextLink(tr("See all plans", "모든 요금제 보기"), Plans::choose, Modifier.padding(top = 2.dp))
        },
    ) {
        EyeCursor(if (unpaid) EyeMood.ASK else EyeMood.HAPPY, Modifier.size(92.dp))
        Spacer(Modifier.height(12.dp))
        Headline(PlanWords.name(mine.product), Modifier.semantics { heading() }, center = true)
        Text(
            PlanWords.goesOn(mine), Modifier.padding(top = 8.dp), fontSize = 16.sp, lineHeight = 22.sp,
            fontWeight = if (unpaid) FontWeight.Medium else FontWeight.Normal, color = if (unpaid) c.danger else c.textSub, textAlign = TextAlign.Center,
        )
        if (mine.goesOn == Bought.GoesOn.ENDS) Sub(tr("Until then everything stays as it is.", "그때까지는 모두 그대로예요."), center = true)
        if (mine.web && HostedPlan.IN_PLAY) {
            Sub(tr("You bought this plan on the web. The link in your receipt changes or cancels it.", "웹에서 산 요금제예요. 영수증의 링크에서 바꾸거나 해지할 수 있어요."), center = true)
        }
        mine.code?.let { code -> PlanCode(code) { copy(context, code) } }
    }
}

@Composable
private fun PlanCode(code: String, onCopy: () -> Unit) {
    val c = pu
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.padding(top = 24.dp).fillMaxWidth().pane(shape).padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Your plan's code", "내 요금제 코드"), fontSize = 13.sp, lineHeight = 18.sp, color = c.textSub)
                Text(code, fontFamily = CodeFont, fontSize = 14.5.sp, lineHeight = 20.sp, color = c.text)
            }
            IconBtn(PuIcons.Copy, tr("Copy", "복사"), onCopy, tint = c.accentText)
        }
        Text(
            tr("It brings the plan to your next phone.", "다음 폰에서도 이 코드로 요금제를 쓸 수 있어요."),
            Modifier.padding(top = 6.dp, end = 10.dp), fontSize = 13.5.sp, lineHeight = 19.sp, color = c.textSub,
        )
    }
}

private fun copy(context: Context, code: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    runCatching { clipboard.setPrimaryClip(ClipData.newPlainText(tr("Your plan's code", "내 요금제 코드"), code)) }
        .onSuccess { Toast.makeText(context, tr("Copied", "복사했어요"), Toast.LENGTH_SHORT).show() }
}

private fun pasted(context: Context): String = runCatching {
    context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
}.getOrNull().orEmpty()

/** A plan bought before, on the web: its code brings it to this phone. */
@Composable
private fun CodePage(state: Plans.State) {
    val c = pu
    val context = LocalContext.current
    val activity = LocalActivity.current
    var code by rememberSaveable { mutableStateOf("") }
    fun go() {
        if (code.isBlank()) code = Bought.codeIn(pasted(context)).orEmpty()
        if (code.isNotBlank()) Plans.restore(context, code)
        else Plans.say(tr("I found no code in what you copied. It starts with pay_ or sub_.", "복사한 내용에 코드가 없어요. pay_ 또는 sub_로 시작해요."))
    }
    Frame(
        onBack = Plans::back,
        buttons = {
            Note(state.note)
            // One button: it pastes while the box is empty, and then brings the plan back.
            BigButton(if (code.isBlank()) tr("Paste my code", "코드 붙여넣기") else tr("Bring it back", "되찾기"), ::go, loading = state.busy)
            if (HostedPlan.codePage != null && !HostedPlan.IN_PLAY) TextLink(tr("Find my code", "내 코드 찾기"), { activity?.let(Plans::findCode) }, Modifier.padding(top = 2.dp), color = c.accentText)
        },
    ) {
        EyeCursor(EyeMood.IDLE, Modifier.size(92.dp))
        Spacer(Modifier.height(12.dp))
        Headline(tr("Bring your plan back", "내 요금제 되찾기"), Modifier.semantics { heading() }, center = true)
        Sub(tr("Its code is in the receipt you got by mail. It starts with pay_ or sub_.", "메일로 받은 영수증에 코드가 있어요. pay_ 또는 sub_로 시작해요."), center = true)
        val shape = RoundedCornerShape(22.dp)
        Box(
            Modifier.padding(top = 24.dp).fillMaxWidth().height(64.dp).clip(shape).background(c.surface).border(1.dp, c.inputBorder, shape).padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (code.isEmpty()) Text(tr("Your plan's code", "내 요금제 코드"), fontSize = 16.sp, color = c.textSub, maxLines = 1)
            BasicTextField(
                value = code,
                onValueChange = { code = it.trim() },
                singleLine = true,
                textStyle = TextStyle(fontFamily = AppFont, color = c.text, fontSize = 16.sp, textDirection = TextDirection.Ltr),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { go() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = tr("Your plan's code", "내 요금제 코드") },
            )
        }
    }
}

/** The payment page is open in the browser; what is here is for someone who comes back from it early. */
@Composable
private fun PayPage(state: Plans.State) {
    val c = pu
    val activity = LocalActivity.current
    Frame(
        onBack = Plans::back,
        buttons = {
            BigButton(tr("Open the payment page", "결제 페이지 열기"), { activity?.let(Plans::payAgain) })
            TextLink(tr("Pick another plan", "다른 요금제 고르기"), Plans::back, Modifier.padding(top = 2.dp))
        },
    ) {
        EyeCursor(EyeMood.THINK, Modifier.size(104.dp))
        Spacer(Modifier.height(14.dp))
        Headline(tr("Waiting for your payment", "결제를 기다리고 있어요"), Modifier.semantics { heading() }, center = true)
        Sub(
            if (state.pick.pack) {
                tr("You pay in your browser. The moment it's through, your tasks are here by themselves.", "결제는 브라우저에서 해요. 끝나는 즉시 작업이 여기에 저절로 생겨요.")
            } else {
                tr(
                    "You pay in your browser. The moment it's through, ${state.pick.planName} switches on here by itself.",
                    "결제는 브라우저에서 해요. 끝나는 즉시 여기서 ${state.pick.planName}가 저절로 켜져요.",
                )
            }, center = true
        )
    }
}

@Composable
private fun DonePage(state: Plans.State) {
    val c = pu
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(Unit) { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    Box(Modifier.fillMaxSize()) {
        Frame(
            buttons = {
                if (state.ownAi) {
                    BigButton(tr("Let's go", "시작하기"), Plans::close, Modifier.enter(4))
                } else {
                    BigButton(tr("Get my free key", "내 무료 키 받기"), Plans::freeKey, Modifier.enter(4))
                    TextLink(tr("Maybe later", "나중에 할게요"), Plans::close, Modifier.padding(top = 2.dp))
                }
            },
        ) {
            EyeCursor(EyeMood.HAPPY, Modifier.enter(0, rise = 34.dp).size(120.dp))
            Spacer(Modifier.height(16.dp))
            Headline(if (state.restored) tr("Welcome back!", "다시 만나 반가워요!") else PlanWords.started(state.pick), Modifier.enter(1).semantics { heading() }, center = true)
            Sub(
                when {
                    !state.ownAi -> tr("One thing left: your own free key from Google. We get it together.", "하나만 남았어요. Google의 내 무료 키예요. 같이 받아요.")
                    state.pick.pro -> tr("Nothing to set up. Just tell me what you need.", "설정할 건 없어요. 필요한 걸 말해 주세요.")
                    else -> tr("Save as many shortcuts and routines as you like.", "바로 하기와 루틴을 원하는 만큼 저장하세요.")
                },
                Modifier.enter(2), center = true
            )
            if (state.otherOnWeb) {
                Sub(
                    tr("Your old subscription still renews. End it with the link in its receipt, so you don't pay twice.", "이전 구독이 아직 갱신돼요. 두 번 내지 않도록 그 영수증의 링크에서 해지해 주세요."),
                    Modifier.enter(3).padding(top = 10.dp), center = true
                )
            } else if (state.otherRenews) {
                Told(
                    tr("Your old subscription still renews. End it in Google Play, so you don't pay twice.", "이전 구독이 아직 갱신돼요. 두 번 내지 않도록 Google Play에서 해지해 주세요."),
                    tr("Open Google Play", "Google Play 열기"),
                ) { Plans.openPlaySubscriptions(context) }
            } else if (!HostedPlan.IN_PLAY && !state.restored) {
                Sub(
                    if (state.pick.pack) tr("Keep the receipt from your mail: its code brings what is left to your next phone.", "메일로 온 영수증을 보관하세요. 그 안의 코드로 남은 작업을 다음 폰에서도 쓸 수 있어요.")
                    else tr("Keep the receipt from your mail: its code brings the plan to your next phone.", "메일로 온 영수증을 보관하세요. 그 안의 코드로 다음 폰에서도 요금제를 쓸 수 있어요."),
                    Modifier.enter(3).padding(top = 10.dp), center = true
                )
            }
        }
    }
}

/** Something they should know, and the way to it. */
@Composable
private fun Told(text: String, link: String, onClick: () -> Unit) {
    val c = pu
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.enter(3).padding(top = 22.dp).fillMaxWidth().pane(shape).padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, fontSize = 14.5.sp, lineHeight = 20.sp, color = c.text, textAlign = TextAlign.Center)
        TextLink(link, onClick, color = c.accentText)
    }
}
