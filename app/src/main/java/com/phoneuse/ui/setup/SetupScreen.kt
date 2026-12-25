package com.phoneuse.ui.setup

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.AgentRunner
import com.phoneuse.app.AppGraph
import com.phoneuse.app.AuthMode
import com.phoneuse.app.HostedPlan
import com.phoneuse.app.KeySetup
import com.phoneuse.app.RunOutcome
import com.phoneuse.app.SettingsStore
import com.phoneuse.app.Source
import com.phoneuse.i18n.tr
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.plans.Plans
import com.phoneuse.stats.Fact
import com.phoneuse.stats.Place
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Step
import com.phoneuse.stats.Via
import com.phoneuse.ui.MainActivity
import com.phoneuse.ui.chat.ChatCardView
import com.phoneuse.ui.chat.DEMOS
import com.phoneuse.ui.chat.LiveDockAtRest
import com.phoneuse.ui.chat.MarkdownText
import com.phoneuse.ui.chat.QuickAction
import com.phoneuse.ui.chat.TASK_COLORS
import com.phoneuse.ui.chat.TaskCard
import com.phoneuse.ui.theme.BigButton
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.Confetti
import com.phoneuse.ui.theme.DisplayStyle
import com.phoneuse.ui.theme.EyeCursor
import com.phoneuse.ui.theme.EyeMood
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.TextLink
import com.phoneuse.ui.theme.enter
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.usage.UsageBar
import com.phoneuse.ui.usage.fromTheStart
import com.phoneuse.ui.usage.rememberUsageMeter
import com.phoneuse.usage.UsageWords
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The first run, one thing at a time: what it is, what it needs, that it works, where to start. How to keep going
 * (KEY) comes only once the free tasks are gone: nobody is asked for work while there is something free left to try.
 */
private enum class SetupStep(val counted: Step) {
    HELLO(Step.SETUP_HELLO), CONTROL(Step.SETUP_CONTROL), TASK(Step.SETUP_TASK), KEY(Step.SETUP_KEY), DONE(Step.SETUP_ALL_SET)
}

/** The steps drawn as pieces at the top. The first and last page are a hello and a goodbye, not work. */
private val COUNTED = listOf(SetupStep.CONTROL, SetupStep.TASK)

/** How long "control is on" is shown before the next page. */
private const val CONTROL_SHOWN_MS = 1_100L

/** A task that ends in another app (directions, say) is looked at for a moment, then the first run comes back. */
private const val LOOK_FIRST_MS = 4_000L

/**
 * What a new person sees first: [SetupStep.HELLO] shows what the bot does, CONTROL switches it on, TASK does one real
 * thing on this phone with nothing to sign up for, KEY (only with no free task left) gets the person's own free key so
 * it can go on, and DONE hands over the one button to remember. The page is kept, so a trip to Android's settings or a restart comes back to it.
 *
 * [onDone] shows the home, [onTalk] the home already listening, [onOtherAi] the settings for other AIs.
 */
@Composable
fun SetupScreen(settings: SettingsStore, onDone: () -> Unit, onTalk: () -> Unit, onOtherAi: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableStateOf<SetupStep?>(null) }
    LaunchedEffect(Unit) {
        if (step != null) return@LaunchedEffect
        val name = settings.setupStep.first()
        step = SetupStep.entries.firstOrNull { it.name == name } ?: SetupStep.HELLO
    }
    LaunchedEffect(Unit) { Stats.screen(Place.SETUP) }
    // The page this effect is for: by the time it runs, [step] may already be the next one, which has its own.
    val page = step
    LaunchedEffect(page) { page?.let { Stats.count(it.counted) } }
    fun leave(via: Via, then: () -> Unit) {
        Stats.count(Step.SETUP_LEFT, Fact.via(via))
        then()
    }
    val connected by PhoneUseAccessibilityService.connected.collectAsState()
    val busy by AppGraph.runner.running.collectAsState()
    fun go(to: SetupStep) {
        step = to
        scope.launch { settings.setSetupStep(to.name) }
    }
    // Pro needs no key: its page is skipped, or left once the plans over it are closed.
    val pro = HostedPlan.usage.collectAsState().value?.plan == "pro"
    val plansOpen by remember { Plans.state.map { it.open } }.collectAsState(false)
    // The key is asked for when nothing free is left, never before: the other free tasks are theirs to try first.
    val out = rememberUsageMeter()?.out == true
    LaunchedEffect(step, pro, plansOpen) { if (step == SetupStep.KEY && pro && !plansOpen) go(SetupStep.DONE) }
    // Whether plans are on sale is known by the time the key page may offer one.
    LaunchedEffect(step == SetupStep.TASK || step == SetupStep.KEY) {
        if (step == SetupStep.TASK || step == SetupStep.KEY) HostedPlan.refresh(context)
    }
    // With nothing free left there is no first task to try: what they need is the way on.
    val firstTask = if (out && !pro) SetupStep.KEY else SetupStep.TASK
    val back = when (step) {
        SetupStep.CONTROL -> SetupStep.HELLO
        SetupStep.TASK -> if (connected) SetupStep.HELLO else SetupStep.CONTROL
        SetupStep.KEY -> if (firstTask == SetupStep.KEY) SetupStep.HELLO else SetupStep.TASK
        else -> null
    }
    fun goBack() {
        // What was begun for a key ends with its page, or the bot would go on fetching one behind the others.
        if (step == SetupStep.KEY) scope.launch { KeySetup.dismiss() }
        back?.let(::go)
    }
    // While it works the bot may press Back itself: that must not turn these pages.
    BackHandler(enabled = busy || back != null) { if (!busy) goBack() }

    Box(Modifier.fillMaxSize().background(pu.bg).systemBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        val at = step ?: return@Box
        // On is to the left where text runs from right to left.
        val ahead = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize()) {
            Pieces(at, onBack = if (busy || back == null) null else ::goBack)
            AnimatedContent(
                at,
                Modifier.weight(1f).fillMaxWidth(),
                transitionSpec = {
                    val way = if (targetState > initialState) ahead else -ahead
                    val glide = Motion.page(IntOffset.VisibilityThreshold)
                    (fadeIn(Motion.fade()) + slideInHorizontally(glide) { way * it / 5 }) togetherWith
                        (fadeOut(Motion.fadeOut()) + slideOutHorizontally(glide) { -way * it / 8 })
                },
                label = "setup",
            ) { shown ->
                when (shown) {
                    SetupStep.HELLO -> HelloPage { go(if (connected) firstTask else SetupStep.CONTROL) }
                    SetupStep.CONTROL -> ControlPage(connected, onNext = { go(firstTask) }, onLater = { leave(Via.LATER, onDone) })
                    SetupStep.TASK -> TaskPage(settings) { go(if (pro || !out) SetupStep.DONE else SetupStep.KEY) }
                    SetupStep.KEY -> KeyPage(settings, onNext = { go(SetupStep.DONE) }, onOtherAi = { leave(Via.OTHER_AI, onOtherAi) })
                    SetupStep.DONE -> DonePage({ leave(Via.TALK, onTalk) }, { leave(Via.LOOK, onDone) })
                }
            }
        }
    }
}

/** How far along: three pieces that fill, and the way back. */
@Composable
private fun Pieces(at: SetupStep, onBack: (() -> Unit)?) {
    val c = pu
    val i = COUNTED.indexOf(at)
    val full = animateFloatAsState(if (i >= 0) i + 1f else if (at == SetupStep.HELLO) 0f else COUNTED.size.toFloat(), Motion.Soft, label = "pieces")
    val seen = animateFloatAsState(if (i >= 0) 1f else 0f, Motion.fade(), label = "piecesSeen")
    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp)) {
            if (i >= 0 && onBack != null) IconBtn(PuIcons.Back, tr("Back", "뒤로"), onBack, tint = c.textSub)
        }
        Spacer(
            Modifier.weight(1f).height(5.dp).padding(horizontal = 40.dp).drawBehind {
                val gap = 7.dp.toPx()
                val w = (size.width - gap * (COUNTED.size - 1)) / COUNTED.size
                val round = CornerRadius(size.height / 2)
                fromTheStart {
                    for (n in COUNTED.indices) {
                        val x = n * (w + gap)
                        drawRoundRect(c.line, Offset(x, 0f), Size(w, size.height), round, alpha = seen.value)
                        val part = (full.value - n).coerceIn(0f, 1f)
                        if (part > 0.01f) drawRoundRect(c.accent, Offset(x, 0f), Size((w * part).coerceAtLeast(size.height), size.height), round, alpha = seen.value)
                    }
                }
            },
        )
        Spacer(Modifier.width(44.dp))
    }
}

/**
 * A page: its content in the middle, scrolling where it doesn't fit (small phones, large text), and what to tap always
 * at the bottom, under the thumb. [content] is told how much height there is.
 */
@Composable
private fun Page(buttons: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.(room: Dp) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val room = maxHeight
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = room).padding(horizontal = 22.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { content(room) }
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 10.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = buttons,
        )
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.semantics { heading() },
        style = DisplayStyle, fontSize = 31.sp, lineHeight = 37.sp, color = pu.text, textAlign = TextAlign.Center,
    )
}

@Composable
private fun HelloPage(onNext: () -> Unit) {
    Page(
        buttons = {
            BigButton(tr("Let's go", "시작하기"), onNext)
            CountingNote(Modifier.padding(top = 12.dp))
        },
    ) { room ->
        // Everything is there from the first frame, and only the little story moves: nobody waits for a page to arrive.
        HelloDemo(Modifier.fillMaxWidth().height((room - 170.dp).coerceIn(230.dp, 356.dp)))
        Spacer(Modifier.height(22.dp))
        Title(tr("Just say it.\nI'll do it on your phone.", "말만 하세요.\n폰에서 대신 해 드려요."))
        Sub(tr("I tap, type and scroll through your apps, so your hands don't have to.", "앱을 누르고 입력하고 넘기는 일을 손 대신 해 드려요."))
    }
}

@Composable
private fun ControlPage(connected: Boolean, onNext: () -> Unit, onLater: () -> Unit) {
    val next by rememberUpdatedState(onNext)
    LaunchedEffect(connected) {
        if (!connected) return@LaunchedEffect
        delay(CONTROL_SHOWN_MS)
        next()
    }
    ControlSteps(connected, onLater = onLater, via = Via.SETUP, frame = InPage)
}

/** Steps that are also used in sheets, laid out as a [Page]. */
private val InPage: StepFrame = { words, buttons -> Page(buttons) { words() } }

private enum class TaskView { PICK, WORK, GOOD, BAD }

/** Our AI for the first tasks, unless the person already has their own. Returns what went wrong, for the person. */
private suspend fun prepareAi(context: Context, settings: SettingsStore): String? {
    val mode = settings.authMode.first()
    val own = mode != AuthMode.COMPATIBLE && settings.providerKey(mode).first().isNotBlank()
    return if (own) null else HostedPlan.startTrial(context, settings)
}

/** One real task on this phone, picked with a tap: seeing it work is what makes someone want it. */
@Composable
private fun TaskPage(settings: SettingsStore, onNext: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val runner = AppGraph.runner
    val running by runner.running.collectAsState()
    val result by runner.lastRun.collectAsState()
    // A task was started from this page, and what it was called.
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    // The same task may be picked again after a Stop: each go counts.
    var goes by rememberSaveable { mutableIntStateOf(0) }
    var preparing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun start(qa: QuickAction) {
        if (preparing || running) return
        problem = null
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        ControlGate.whenOn {
            picked = qa.label
            goes++
            preparing = true
            scope.launch {
                val wrong = prepareAi(context, settings)
                if (wrong != null || !runner.send(null, qa.prompt, Source.APP)) {
                    problem = wrong ?: tr("Couldn't start. Try again in a moment.", "시작하지 못했어요. 잠시 뒤 다시 해 주세요.")
                    picked = null
                }
                preparing = false
            }
        }
    }
    // The task may end in another app and stay there: after a look at it, the first run goes on.
    LaunchedEffect(picked, goes) {
        if (picked == null) return@LaunchedEffect
        runner.running.first { it }
        runner.running.first { !it }
        delay(LOOK_FIRST_MS)
        if (!AppGraph.uiVisible.value && !runner.running.value) runCatching { MainActivity.front(PhoneUseAccessibilityService.instance ?: context.applicationContext) }
    }

    // Kept while its page leaves the screen, when a new task has already cleared it.
    val kept = remember { arrayOfNulls<AgentRunner.RunResult>(1) }
    result?.let { kept[0] = it }
    val ended = result
    val view = when {
        picked == null || preparing -> TaskView.PICK
        running -> TaskView.WORK
        ended == null || ended.outcome == RunOutcome.CANCELLED -> TaskView.PICK
        ended.outcome == RunOutcome.FINISHED -> TaskView.GOOD
        else -> TaskView.BAD
    }
    AnimatedContent(
        view,
        Modifier.fillMaxSize(),
        transitionSpec = {
            val glide = Motion.page(IntOffset.VisibilityThreshold)
            (fadeIn(Motion.fade()) + slideInVertically(glide) { it / 14 }) togetherWith fadeOut(Motion.fadeOut()) using SizeTransform(clip = false)
        },
        label = "firstTask",
    ) { shown ->
        when (shown) {
            TaskView.PICK -> PickPage(if (preparing) picked else null, problem, ::start) {
                Stats.count(Step.SETUP_TASK_SKIPPED)
                onNext()
            }
            TaskView.WORK -> WorkPage(picked.orEmpty())
            TaskView.GOOD -> GoodPage(kept[0], onNext) { picked = null }
            TaskView.BAD -> BadPage(kept[0], onNext) { picked = null }
        }
    }
}

@Composable
private fun PickPage(preparing: String?, problem: String?, onPick: (QuickAction) -> Unit, onSkip: () -> Unit) {
    val c = pu
    Page(buttons = { TextLink(tr("Skip this", "건너뛰기"), onSkip) }) {
        EyeCursor(EyeMood.IDLE, Modifier.enter(0, rise = 28.dp).size(84.dp), glow = c.dark)
        Spacer(Modifier.height(10.dp))
        Title(tr("Pick one.\nWatch me do it.", "하나 골라 보세요.\n제가 해 볼게요."), Modifier.enter(1))
        Sub(tr("On your phone, for real, and free.", "지금 이 폰에서 진짜로, 무료로요."), Modifier.enter(2))
        Spacer(Modifier.height(22.dp))
        problem?.let {
            Text(
                it, Modifier.padding(bottom = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                fontSize = 14.5.sp, lineHeight = 20.sp, color = c.danger, textAlign = TextAlign.Center,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DEMOS.forEachIndexed { i, qa ->
                TaskCard(qa, TASK_COLORS[i % TASK_COLORS.size], Modifier.enter(i + 3), busy = preparing == qa.label) { onPick(qa) }
            }
        }
    }
}

/** Seen for a moment before the bot opens another app, and again by someone who comes back to look. */
@Composable
private fun WorkPage(task: String) {
    val c = pu
    val runner = AppGraph.runner
    val steps by runner.liveSteps.collectAsState()
    val card by runner.chatGate.card.collectAsState()
    Page(
        buttons = {
            PuButton(tr("Stop", "중단"), { runner.stop() }, Modifier.fillMaxWidth(), kind = ButtonKind.OUTLINE, height = 54.dp, radius = 27.dp, fontSize = 16)
        },
    ) {
        EyeCursor(if (card != null) EyeMood.ASK else EyeMood.THINK, Modifier.size(110.dp), glow = c.dark)
        Spacer(Modifier.height(16.dp))
        Title(if (card != null) tr("One question", "하나만 물어볼게요") else tr("On it", "하고 있어요"))
        Sub(task)
        Spacer(Modifier.height(18.dp))
        val question = card
        if (question != null) {
            ChatCardView(question, onAnswer = { id, text -> runner.chatGate.answer(id, text) })
        } else {
            // What it is doing right now: each step rolls up into the next.
            AnimatedContent(
                steps.lastOrNull()?.text ?: tr("Getting started…", "시작하는 중…"),
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                transitionSpec = {
                    val glide = Motion.page(IntOffset.VisibilityThreshold)
                    (fadeIn(Motion.fade()) + slideInVertically(glide) { it / 2 }) togetherWith
                        (fadeOut(Motion.fadeOut()) + slideOutVertically(glide) { -it / 2 }) using SizeTransform(clip = false)
                },
                contentAlignment = Alignment.Center,
                label = "firstStep",
            ) { line ->
                Text(
                    line, Modifier.fillMaxWidth(), fontSize = 15.5.sp, lineHeight = 22.sp, color = c.accentText,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** It worked: say so out loud, show what came of it, and what that used. */
@Composable
private fun GoodPage(run: AgentRunner.RunResult?, onNext: () -> Unit, onAgain: () -> Unit) {
    val c = pu
    val seconds = run?.seconds ?: 0
    // A question at its end can't be answered here, and would only leave them wondering how.
    val answer = run?.answer?.trimEnd()?.removeSuffix(run.followUp?.trim().orEmpty())?.trimEnd()
    Box(Modifier.fillMaxSize()) {
        Page(
            buttons = {
                BigButton(tr("Next", "다음"), onNext, Modifier.enter(5))
                TextLink(tr("Try another one", "다른 것도 해 보기"), onAgain, Modifier.padding(top = 2.dp))
            },
        ) {
            EyeCursor(EyeMood.HAPPY, Modifier.enter(0, rise = 34.dp).size(104.dp), glow = c.dark)
            Spacer(Modifier.height(12.dp))
            Title(
                if (seconds in 1..600) tr("Done in ${lasted(seconds)}", "${lasted(seconds)} 만에 끝!") else tr("Done!", "끝났어요!"),
                Modifier.enter(1),
            )
            if (run?.asked != true) Sub(tr("And you only tapped once.", "한 번만 눌렀을 뿐이에요."), Modifier.enter(2))
            if (!answer.isNullOrBlank()) {
                val shape = RoundedCornerShape(24.dp)
                Box(
                    Modifier.enter(3).padding(top = 20.dp).fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.line, shape).padding(18.dp),
                ) { MarkdownText(answer) }
            }
            FreeTasks(Modifier.enter(4).padding(top = 20.dp))
        }
        Confetti(Modifier.fillMaxSize())
    }
}

/** "1 of 3 free tasks used", with its bar filling as the count comes in. */
@Composable
private fun FreeTasks(modifier: Modifier = Modifier) {
    val meter = rememberUsageMeter()
    AnimatedVisibility(meter?.fraction != null, modifier, enter = fadeIn(Motion.fade()), exit = fadeOut(Motion.fadeOut())) {
        val m = meter ?: return@AnimatedVisibility
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Text(UsageWords.title(m), fontSize = 14.sp, lineHeight = 19.sp, color = pu.textSub)
            UsageBar(m, Modifier.padding(top = 8.dp).fillMaxWidth())
        }
    }
}

/** How long it took, as a person would say it. */
private fun lasted(seconds: Int): String = if (seconds < 90) {
    tr("$seconds seconds", "${seconds}초")
} else {
    ((seconds + 30) / 60).let { tr("$it minutes", "${it}분") }
}

@Composable
private fun BadPage(run: AgentRunner.RunResult?, onNext: () -> Unit, onAgain: () -> Unit) {
    val c = pu
    val answer = run?.answer
    // Nothing went wrong with the task: it never ran, and what it needs is on the next page.
    val needsAi = run?.needsAi == true
    val out = rememberUsageMeter()?.out == true || needsAi
    Page(
        buttons = {
            if (out) {
                BigButton(tr("Next", "다음"), onNext)
            } else {
                BigButton(tr("Try another one", "다른 것 해 보기"), onAgain)
                TextLink(tr("Go on without it", "그냥 계속하기"), onNext, Modifier.padding(top = 2.dp))
            }
        },
    ) {
        EyeCursor(if (needsAi) EyeMood.HAPPY else EyeMood.SAD, Modifier.enter(0, rise = 28.dp).size(96.dp), glow = c.dark)
        Spacer(Modifier.height(12.dp))
        if (needsAi) {
            Title(tr("Let's keep going!", "계속해 볼까요?"), Modifier.enter(1))
            answer?.let { Sub(it, Modifier.enter(2)) }
            return@Page
        }
        Title(tr("That one beat me", "이번엔 못 해냈어요"), Modifier.enter(1))
        Sub(tr("It happens with some screens. Another one usually works.", "가끔 어려운 화면이 있어요. 다른 건 대개 잘 돼요."), Modifier.enter(2))
        if (!answer.isNullOrBlank()) {
            Text(
                answer, Modifier.enter(3).padding(top = 18.dp), fontSize = 14.sp, lineHeight = 20.sp, color = c.textSub,
                textAlign = TextAlign.Center, maxLines = 8, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun KeyPage(settings: SettingsStore, onNext: () -> Unit, onOtherAi: () -> Unit) {
    // Shown here, so the sheet over the app stays away.
    DisposableEffect(Unit) {
        KeySetup.inline.value = true
        onDispose { KeySetup.inline.value = false }
    }
    KeySteps(settings, onSaved = onNext, onLater = onNext, onOtherAi = onOtherAi, via = Via.SETUP, frame = InPage)
}

/** The end: the one button to remember, looking and sitting as it does on the home, and ready to be tapped. */
@Composable
private fun DonePage(onTalk: () -> Unit, onLook: () -> Unit) {
    val c = pu
    val haptics = LocalHapticFeedback.current
    Box(Modifier.fillMaxSize()) {
        Page(
            buttons = {
                LiveDockAtRest(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onTalk()
                    },
                    Modifier.enter(4, rise = 30.dp),
                )
                TextLink(tr("Look around first", "먼저 둘러보기"), onLook, Modifier.padding(top = 8.dp))
            },
        ) {
            EyeCursor(EyeMood.HAPPY, Modifier.enter(0, rise = 34.dp).size(120.dp), glow = c.dark)
            Spacer(Modifier.height(18.dp))
            Title(tr("You're all set", "준비 끝!"), Modifier.enter(1))
            Sub(tr("From now on, just tap the blue button and tell me what you need.", "이제 파란 버튼을 누르고 필요한 걸 말해 주세요."), Modifier.enter(2))
            // What is still free, said where the person decides what to ask next.
            val meter = rememberUsageMeter()
            val left = meter?.left ?: 0
            if (meter?.plan == com.phoneuse.usage.UsageMeter.Plan.FREE_TASKS && left > 0) {
                Sub(
                    if (left == 1) tr("One free task left: ask me anything.", "무료 작업이 1개 남았어요. 뭐든 시켜 보세요.")
                    else tr("$left free tasks left: ask me anything.", "무료 작업이 ${left}개 남았어요. 뭐든 시켜 보세요."),
                    Modifier.enter(3),
                )
            }
            CountingQuestion(Modifier.enter(3).padding(top = 26.dp))
        }
        Confetti(Modifier.fillMaxSize())
    }
}
