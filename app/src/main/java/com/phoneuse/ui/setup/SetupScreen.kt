package com.phoneuse.ui.setup

import android.content.Context
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.phoneuse.app.RunOutcome
import com.phoneuse.app.AgentRunner
import com.phoneuse.app.AppGraph
import com.phoneuse.app.HostedPlan
import com.phoneuse.app.KeySetup
import com.phoneuse.app.SettingsStore
import com.phoneuse.app.Source
import com.phoneuse.i18n.tr
import com.phoneuse.app.AuthMode
import com.phoneuse.plans.Plans
import com.phoneuse.service.PhoneUseAccessibilityService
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
import com.phoneuse.ui.theme.BigButton
import com.phoneuse.ui.theme.BubbleInk
import com.phoneuse.ui.theme.CursorPose
import com.phoneuse.ui.theme.DisplayStyle
import com.phoneuse.ui.theme.UnderStyle
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.Sky
import com.phoneuse.ui.theme.TextLink
import com.phoneuse.ui.theme.drawPearl
import com.phoneuse.ui.theme.pane
import com.phoneuse.ui.theme.pearlPicture
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.theme.squeeze
import com.phoneuse.ui.usage.UsageBar
import com.phoneuse.ui.usage.rememberUsageMeter
import com.phoneuse.usage.UsageMeter
import com.phoneuse.usage.UsageWords
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/*
 * The first run: a short demo on the very first open, then one real task on this phone, and only what that task needs.
 * Everything stands on one sky, and one cursor goes with the person from page to page.
 */

/** Kept between starts: a trip to Android's settings, or a restart, comes back to the same one. */
private enum class SetupStep(val counted: Step) {
    HELLO(Step.SETUP_HELLO), TASK(Step.SETUP_TASK), KEY(Step.SETUP_KEY), DONE(Step.SETUP_ALL_SET)
}

/** What is on the screen, in the order it comes. */
private enum class Page { FILM, PICK, SWITCH, WORK, GOOD, BAD, KEY, DONE }

/** A task that ends in another app is looked at for a moment, then the first run comes back. */
private const val LOOK_FIRST_MS = 4_000L

/** One page to the next, in milliseconds. */
private const val TURN_MS = 720
private val Travel = Easing(::travel)

/** Places the cursor asks for: where a page left room for it, or something it goes with. */
private enum class Spot { FILM_WORDS, PICK_TITLE, PICK_LINE, PICK_TASKS, REQUEST, WINDOW, WORK_WORDS, ANSWER, SAD_WORDS, DONE_WORDS, SCROLL }

/** What the pages and the cursor over them share. Places are in dp, on the page as it will stand. */
private class Stage {
    val spots = mutableStateMapOf<Spot, Rect>()
    val time = mutableFloatStateOf(0f)

    /** Seconds since this page came; it stops counting once nothing on it moves. */
    val seconds = mutableFloatStateOf(0f)
    val pose = CursorPose()
    val from = CursorPose()
    var fromDay = 0f
    var fromRibs = 0f

    /** The card that was tapped, while its words travel to the next page. */
    var picked by mutableStateOf<Rect?>(null)
}

private val LocalStage = staticCompositionLocalOf<Stage> { error("no stage") }

/** The page these are laid out on, to measure against: a page still sliding in is measured as if it stood. */
private val LocalSheet = staticCompositionLocalOf<Array<LayoutCoordinates?>> { arrayOfNulls(1) }

@Composable
private fun Modifier.spot(spot: Spot): Modifier {
    val stage = LocalStage.current
    val sheet = LocalSheet.current
    val density = LocalDensity.current.density
    return onGloballyPositioned { here ->
        val page = sheet[0]?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        val r = page.localBoundingBoxOf(here, clipBounds = false)
        stage.spots[spot] = Rect(r.left / density, r.top / density, r.right / density, r.bottom / density)
    }
}

/**
 * What a new person sees first. [onDone] shows the home, [onTalk] the home already listening, [onOtherAi] the settings
 * for other AIs.
 */
@Composable
fun SetupScreen(settings: SettingsStore, onDone: () -> Unit, onTalk: () -> Unit, onOtherAi: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val runner = AppGraph.runner
    val dark = pu.dark
    val still = rememberStill()

    // ---- where they are ----
    var step by rememberSaveable { mutableStateOf<SetupStep?>(null) }
    val pro = HostedPlan.usage.collectAsState().value?.plan == "pro"
    val plansOpen by remember { Plans.state.map { it.open } }.collectAsState(false)
    // The key is asked for when nothing free is left, never before: the other free tasks are theirs to try first.
    val out = rememberUsageMeter()?.out == true
    // With nothing free left there is no first task to try: what they need is the way on.
    val firstTask = if (out && !pro) SetupStep.KEY else SetupStep.TASK
    fun go(to: SetupStep) {
        step = to
        scope.launch { settings.setSetupStep(to.name) }
    }
    LaunchedEffect(Unit) {
        if (step != null) return@LaunchedEffect
        val kept = SetupStep.entries.firstOrNull { it.name == settings.setupStep.first() } ?: SetupStep.HELLO
        // The demo is for the very first open only.
        step = if (kept == SetupStep.HELLO && settings.introSeen.first()) SetupStep.TASK else kept
    }
    LaunchedEffect(Unit) { Stats.screen(Place.SETUP) }
    LaunchedEffect(step) {
        val at = step ?: return@LaunchedEffect
        Stats.count(at.counted)
        if (at == SetupStep.HELLO) settings.setIntroSeen()
        // Whether plans are on sale is known by the time the key page may offer one.
        if (at == SetupStep.TASK || at == SetupStep.KEY) HostedPlan.refresh(context)
    }
    // Pro needs no key: its page is skipped, or left once the plans over it are closed.
    LaunchedEffect(step, pro, plansOpen) { if (step == SetupStep.KEY && pro && !plansOpen) go(SetupStep.DONE) }
    fun leave(via: Via, then: () -> Unit) {
        Stats.count(Step.SETUP_LEFT, Fact.via(via))
        then()
    }

    // ---- the first task ----
    val running by runner.running.collectAsState()
    val result by runner.lastRun.collectAsState()
    val wish by ControlGate.wish.collectAsState()
    var task by rememberSaveable { mutableStateOf<String?>(null) }
    var goes by rememberSaveable { mutableIntStateOf(0) }
    var preparing by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        ControlGate.inline.value = true
        onDispose { ControlGate.inline.value = false }
    }
    // Kept while its page leaves the screen, when a new task has already cleared it.
    val kept = remember { arrayOfNulls<AgentRunner.RunResult>(1) }
    result?.let { kept[0] = it }
    // The task may end in another app and stay there: after a look at it, the first run goes on.
    LaunchedEffect(task, goes) {
        if (task == null) return@LaunchedEffect
        runner.running.first { it }
        runner.running.first { !it }
        delay(LOOK_FIRST_MS)
        if (!AppGraph.uiVisible.value && !runner.running.value) runCatching { MainActivity.front(PhoneUseAccessibilityService.instance ?: context.applicationContext) }
    }
    // Stopped, or it never got going (the app was closed meanwhile): back to picking one.
    LaunchedEffect(task, running, preparing, result) {
        if (task == null || running || preparing) return@LaunchedEffect
        if (result == null) delay(1_500)
        if (runner.lastRun.value?.outcome.let { it == null || it == RunOutcome.CANCELLED } && !runner.running.value) task = null
    }

    val page = when (step) {
        null -> null
        SetupStep.HELLO -> Page.FILM
        SetupStep.KEY -> Page.KEY
        SetupStep.DONE -> Page.DONE
        SetupStep.TASK -> when {
            wish != null -> Page.SWITCH
            task == null -> Page.PICK
            preparing || running || result == null -> Page.WORK
            result?.outcome == RunOutcome.CANCELLED -> Page.PICK
            result?.outcome == RunOutcome.FINISHED -> Page.GOOD
            else -> Page.BAD
        }
    }
    val label = rememberSaveable { mutableStateOf("") }
    val stage = remember { Stage() }
    fun start(qa: QuickAction, card: Rect?) {
        if (preparing || running || wish != null) return
        problem = null
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        label.value = qa.label
        stage.picked = card.takeUnless { still }
        ControlGate.whenOn {
            task = qa.label
            goes++
            preparing = true
            scope.launch {
                val wrong = prepareAi(context, settings)
                if (wrong != null || !runner.send(null, qa.prompt, Source.APP)) {
                    problem = wrong ?: tr("Couldn't start. Try again in a moment.", "시작하지 못했어요. 잠시 뒤 다시 해 주세요.")
                    task = null
                }
                preparing = false
            }
        }
    }
    val connected by PhoneUseAccessibilityService.connected.collectAsState()
    // The switch is on: what waited for it goes on by itself, once that has been seen.
    LaunchedEffect(wish, connected) {
        val waiting = wish ?: return@LaunchedEffect
        if (!connected) return@LaunchedEffect
        delay(SEEN_ON_MS)
        ControlGate.dismiss()
        runCatching { waiting.then() }
    }

    fun back() {
        when (page) {
            Page.SWITCH -> ControlGate.dismiss()
            Page.GOOD, Page.BAD -> task = null
            Page.KEY -> {
                // What was begun for a key ends with its page, or the bot would go on fetching one behind the others.
                scope.launch { KeySetup.dismiss() }
                if (firstTask != SetupStep.KEY) go(SetupStep.TASK)
            }
            else -> Unit
        }
    }
    // While it works the bot may press Back itself: that must not turn these pages.
    val canGoBack = page == Page.SWITCH || page == Page.GOOD || page == Page.BAD || page == Page.KEY && firstTask != SetupStep.KEY
    BackHandler(enabled = running || preparing || canGoBack) { if (!running && !preparing) back() }

    if (page == null) {
        Box(Modifier.fillMaxSize().background(Color(0xFF14389A)))
        return
    }

    // ---- the stage: sky, film, pages, cursor ----
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val film = if (page == Page.FILM) remember(dark, measurer) { Film(measurer, if (dark) Look.Dark else Look.Light, dark) } else null
    val last = remember { arrayOf(page) }
    if (last[0] != page) {
        // Read once, as the page turns: from here the cursor and the sky set out.
        stage.from.set(stage.pose)
        stage.fromDay = if (last[0] == Page.FILM) (if (dark) -1f else 1f) else stage.fromDay
        stage.fromRibs = if (last[0] == Page.FILM) .9f else if (last[0] == Page.DONE) .5f else 0f
        stage.seconds.floatValue = 0f
        last[0] = page
    }
    if (page != Page.FILM && stage.fromDay == 0f) stage.fromDay = if (dark) -1f else 1f
    val clip = rememberSettingsSteps(Steps.SWITCH)
    Plays(stage, page, film, still, until = if (page == Page.SWITCH) clip.ends else 4f)
    if (page == Page.FILM) FilmBars(stage, film)
    val lid = rememberBlink(still)

    CompositionLocalProvider(LocalStage provides stage) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val insets = WindowInsets.safeDrawing.asPaddingValues()
            val above = insets.calculateTopPadding()
            val below = insets.calculateBottomPadding()
            val wide = maxWidth.value
            val tall = maxHeight.value
            val filmTall = tall - (below.value - 16f).coerceAtLeast(0f)
            film?.place(wide, filmTall, above.value)
            Sky(
                day = { film?.day(stage.time.floatValue) ?: mix(stage.fromDay, if (dark) -1f else 1f, go(stage.seconds.floatValue, 0f, .9f)) },
                ribs = { film?.ribs(stage.time.floatValue) ?: mix(stage.fromRibs, if (page == Page.DONE) .5f else 0f, go(stage.seconds.floatValue, 0f, .9f)) },
                modifier = Modifier.fillMaxSize(),
                moving = !still,
            )
            if (film != null) {
                Spacer(
                    Modifier.fillMaxSize().clearAndSetSemantics {
                        contentDescription = tr(
                            "A short demo: from one sentence, I read your mail, set an alarm, compare rides, write a message, ask before anything is paid, and change your settings.",
                            "짧은 시범: 한마디만 하면 메일을 읽고, 알람을 맞추고, 교통편을 비교하고, 메시지를 쓰고, 결제 전에 물어보고, 설정을 바꿔요.",
                        )
                    }.drawWithCache { onDrawBehind { with(film) { back(stage.time.floatValue, still) } } },
                )
            }
            val ahead = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
            AnimatedContent(
                page,
                Modifier.fillMaxSize(),
                transitionSpec = {
                    val way = if (targetState > initialState) ahead else -ahead
                    if (still) {
                        fadeIn(Motion.fade()) togetherWith fadeOut(Motion.fadeOut())
                    } else {
                        (slideInHorizontally(tween(TURN_MS, easing = Travel)) { way * it * 28 / 25 } togetherWith
                            slideOutHorizontally(tween(TURN_MS, easing = Travel)) { -way * it * 28 / 25 }) using SizeTransform(clip = false)
                    }
                },
                label = "setup",
            ) { shown ->
                Sheet(this, ahead) {
                    when (shown) {
                        Page.FILM -> FilmEnd(stage, film, above, below) { go(firstTask) }
                        Page.PICK -> PickPage(if (preparing) task else null, problem, ::start) {
                            Stats.count(Step.SETUP_TASK_SKIPPED)
                            go(if (pro || !out) SetupStep.DONE else SetupStep.KEY)
                        }
                        Page.SWITCH -> SwitchPage(connected, label.value, stage) {
                            ControlGate.dismiss()
                            go(SetupStep.DONE)
                        }
                        Page.WORK -> WorkPage(task ?: label.value)
                        Page.GOOD -> GoodPage(kept[0], { go(if (pro || !out) SetupStep.DONE else SetupStep.KEY) }) { task = null }
                        Page.BAD -> BadPage(kept[0], { go(if (pro || !out) SetupStep.DONE else SetupStep.KEY) }) { task = null }
                        Page.KEY -> KeyPage(settings, onNext = { go(SetupStep.DONE) }, onOtherAi = { leave(Via.OTHER_AI, onOtherAi) })
                        Page.DONE -> DonePage({ leave(Via.TALK, onTalk) }, { leave(Via.LOOK, onDone) })
                    }
                }
            }
            if (page == Page.SWITCH && stage.picked != null) TravellingRequest(stage, label.value)
            // The cursor, over everything. While the bot works on this very screen, its working cursor is the only one.
            val handsOn = page == Page.WORK && rememberHandsOn()
            Spacer(
                Modifier.fillMaxSize().drawWithCache {
                    val body = pearlPicture(156f * density)
                    val target = CursorPose()
                    onDrawBehind {
                        val u = stage.seconds.floatValue
                        val pose = stage.pose
                        if (film != null) {
                            filmEnd(stage, wide, target)
                            film.cursor(stage.time.floatValue, still, target, pose)
                        } else {
                            perch(page, stage, wide, tall, target, clip, still)
                            // It comes from where it was, in a shallow arc, leaning into the way.
                            val p = if (still) 1f else go(u, .04f, .8f)
                            val from = stage.from
                            if (from.size < 1f) {
                                pose.set(target)
                                pose.size *= part(u, 0f, .6f)
                            } else {
                                pose.x = mix(from.x, target.x, p)
                                pose.y = mix(from.y, target.y, p) - if (p < 1f) sin(p * PI.toFloat()) * 24f else 0f
                                pose.size = mix(from.size, target.size, p)
                                val q = unit(u / .3f)
                                pose.look(mix(from.lookX, target.lookX, q), mix(from.lookY, target.lookY, q), mix(from.open, target.open, q), mix(from.smile, target.smile, q))
                                pose.press = if (p >= 1f) target.press else 0f
                                pose.lean = if (still) 0f else ((target.x - from.x) * (p - go(u - .03f, .04f, .8f)) * .12f).coerceIn(-10f, 10f)
                            }
                        }
                        val open = pose.open
                        pose.open *= lid()
                        // On the switch's page it walks into the drawn settings and goes on there.
                        val shown = if (page == Page.WORK) !handsOn else page != Page.SWITCH || u < WALKED_IN
                        if (shown) scale(density, density, Offset.Zero) { drawPearl(body, pose) }
                        pose.open = open
                        if (film != null) with(film) { front(stage.time.floatValue, pose) }
                    }
                },
            )
            if (film != null) SkipButton(stage, film, Modifier.align(Alignment.TopEnd).padding(top = above, end = 8.dp))
        }
    }
}

/** How long "that's it" is seen before going on with what was asked. */
private const val SEEN_ON_MS = 1_200L

/** By now the cursor has reached the drawn settings on the switch's page. */
private const val WALKED_IN = .86f

/** Moves the film's time and the page's seconds on, and stops when nothing is left to move. */
@Composable
private fun Plays(stage: Stage, page: Page, film: Film?, still: Boolean, until: Float) {
    LaunchedEffect(page, film == null, still) {
        if (page == Page.FILM && film != null) {
            if (still) {
                for (at in Film.STILLS) {
                    if (at < stage.time.floatValue) continue
                    stage.time.floatValue = at
                    if (at < Film.END) delay((Film.STILL_SECONDS * 1000).toLong())
                }
                return@LaunchedEffect
            }
            var last = withFrameNanos { it }
            while (stage.time.floatValue < Film.END) {
                withFrameNanos {
                    stage.time.floatValue += ((it - last) / 1e9f).coerceAtMost(.05f)
                    last = it
                }
            }
            return@LaunchedEffect
        }
        var last = withFrameNanos { it }
        while (stage.seconds.floatValue < until) {
            withFrameNanos {
                stage.seconds.floatValue += ((it - last) / 1e9f).coerceAtMost(.05f)
                last = it
            }
        }
    }
}

/** The eyelids: 1 open. It blinks now and then, and draws nothing in between. */
@Composable
private fun rememberBlink(still: Boolean): () -> Float {
    val lid = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(2_600, 5_600))
            lid.animateTo(.08f, tween(70))
            lid.animateTo(1f, tween(120))
        }
    }
    return { lid.value }
}

/** The status bar's signs stay readable: white over the demo's night, the theme's own once it is day. */
@Composable
private fun FilmBars(stage: Stage, film: Film?) {
    val view = LocalView.current
    val dark = pu.dark
    val bright by remember(film) { derivedStateOf { film != null && film.day(stage.time.floatValue) > .6f } }
    DisposableEffect(bright, dark) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = bright && !dark
        onDispose { bars?.isAppearanceLightStatusBars = !dark }
    }
}

/** Where the cursor sits over the film's last words. */
private fun filmEnd(stage: Stage, wide: Float, out: CursorPose) {
    val words = stage.spots[Spot.FILM_WORDS] ?: Rect(0f, 500f, wide, 600f)
    val room = words.top - 70f
    val s = (room * .62f).coerceIn(64f, 156f)
    out.x = wide / 2f - s * .46f
    out.y = 62f + (room - s) * .55f
    out.size = s
}

/** Where the cursor belongs on [page], and what it looks at. */
private fun perch(page: Page, stage: Stage, wide: Float, tall: Float, out: CursorPose, clip: SettingsSteps, still: Boolean) {
    val u = stage.seconds.floatValue
    val spots = stage.spots
    out.press = 0f
    fun place(x: Float, y: Float, size: Float) {
        out.x = x; out.y = y; out.size = size
    }
    /** In the middle of what is free above [words]. */
    fun over(words: Rect?, from: Float, share: Float) {
        val top = words?.top ?: (tall * .5f)
        val room = top - from
        val s = (room * share).coerceIn(0f, 150f)
        place(wide / 2f - s * .46f, from + (room - s) * .55f, if (s < 44f) 0f else s)
    }
    when (page) {
        Page.FILM -> Unit
        Page.PICK -> {
            val line = spots[Spot.PICK_LINE] ?: Rect(24f, 150f, wide - 24f, 174f)
            val tasks = spots[Spot.PICK_TASKS]
            val gap = (tasks?.top ?: tall) - line.bottom
            val s = (gap * .62f).coerceIn(0f, 150f)
            if (s < 56f) {
                val title = spots[Spot.PICK_TITLE] ?: line
                place(title.right - 54f, title.top - 12f, 58f)
            } else {
                place(wide / 2f - s * .46f, line.bottom + (gap - s) * .55f, s)
            }
            if (u < .9f) out.look(0f, 0f) else if (u < 2.9f) out.look(-.6f, 1.3f) else out.look(0f, 0f, 1f, 1f)
        }
        Page.SWITCH -> {
            val window = spots[Spot.WINDOW] ?: Rect(24f, tall * .4f, wide - 24f, tall * .8f)
            clip.cursor(clip.moment(u, still), window.width, still, out)
            out.x += window.left
            out.y += window.top
        }
        Page.WORK -> {
            over(spots[Spot.WORK_WORDS], 56f, .6f)
            out.look(-.5f, .9f, .95f, 0f)
        }
        Page.GOOD -> {
            val answer = spots[Spot.ANSWER] ?: Rect(24f, 200f, wide - 24f, 300f)
            place(answer.right - 78f, answer.top - 66f, 78f)
            if (u < 1.4f) out.look(-1f, .8f, 1.1f, 0f) else out.look(0f, 0f, 1f, 1f)
        }
        Page.BAD -> {
            over(spots[Spot.SAD_WORDS], 56f, .6f)
            out.look(-.2f, 1.1f, .75f, 0f)
        }
        // The page for the key has a cursor of its own, which brings the key.
        Page.KEY -> place(wide / 2f, -80f, 60f)
        Page.DONE -> {
            over(spots[Spot.DONE_WORDS], 56f, .6f)
            if (u < 2.4f) out.look(0f, 1.4f) else out.look(0f, 0f, 1f, 1f)
        }
    }
}

/** A page, measured as it will stand; on the way in and out it turns a little, like a card. */
@Composable
private fun Sheet(scope: AnimatedVisibilityScope, ahead: Int, content: @Composable () -> Unit) {
    val sheet = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val turn by scope.transition.animateFloat({ tween(TURN_MS, easing = Travel) }, label = "turn") {
        when (it) {
            EnterExitState.PreEnter -> 1f
            EnterExitState.Visible -> 0f
            EnterExitState.PostExit -> -1f
        }
    }
    CompositionLocalProvider(LocalSheet provides sheet) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (turn != 0f) {
                    rotationY = -turn * 10f * ahead
                    cameraDistance = 14f
                }
            }.onPlaced { sheet[0] = it },
        ) { content() }
    }
}

/**
 * A page: its words at the top, scrolling where they don't fit (small phones, large text), and what to tap always at
 * the bottom, under the thumb. On a phone held sideways the buttons stand beside the words. [content] is told how much
 * height there is.
 */
@Composable
private fun PageFrame(buttons: @Composable ColumnScope.() -> Unit, bottom: Boolean = false, content: @Composable ColumnScope.(room: Dp) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        val direction = LocalLayoutDirection.current
        val above = insets.calculateTopPadding()
        val below = insets.calculateBottomPadding()
        val start = (if (direction == LayoutDirection.Ltr) insets.calculateLeftPadding(direction) else insets.calculateRightPadding(direction))
        val end = (if (direction == LayoutDirection.Ltr) insets.calculateRightPadding(direction) else insets.calculateLeftPadding(direction))
        val tall = maxHeight
        val sideways = maxWidth >= 560.dp && maxHeight <= 480.dp
        val extra = if (maxHeight >= 1000.dp) maxHeight * .07f else 0.dp
        val words: @Composable (Modifier) -> Unit = { modifier ->
            val scroll = rememberScrollState()
            BoxWithConstraints(modifier.fadeAtEnds(scroll, above).spot(Spot.SCROLL)) {
                val room = maxHeight
                Box(Modifier.fillMaxWidth().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier.widthIn(max = 488.dp).fillMaxWidth().heightIn(min = room)
                            .padding(start = 24.dp + if (sideways) start else 0.dp, end = 24.dp, top = above + (if (sideways) 24.dp else if (tall < COMPACT) 16.dp else 32.dp) + extra, bottom = 20.dp),
                        verticalArrangement = if (bottom) Arrangement.Bottom else Arrangement.Top,
                    ) { content(room) }
                }
            }
        }
        if (sideways) {
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                words(Modifier.weight(1f).height(tall))
                Column(Modifier.width(320.dp + end).padding(end = 28.dp + end, top = above, bottom = below), horizontalAlignment = Alignment.CenterHorizontally, content = buttons)
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                words(Modifier.weight(1f).fillMaxWidth())
                Column(
                    Modifier.widthIn(max = 488.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = below + 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, content = buttons,
                )
            }
        }
    }
}

/**
 * More below: the last lines fade out over the sky. Scrolled: the first ones do under the status bar ([above] high),
 * so that they never run into the clock. Costs nothing where everything fits.
 */
@Composable
private fun Modifier.fadeAtEnds(scroll: androidx.compose.foundation.ScrollState, above: Dp): Modifier {
    val more by remember(scroll) { derivedStateOf { scroll.canScrollForward } }
    val before by remember(scroll) { derivedStateOf { scroll.canScrollBackward } }
    if (!more && !before) return this
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val fade = 26.dp.toPx()
        if (more) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - fade, size.height), Offset(0f, size.height - fade), blendMode = BlendMode.DstIn)
        if (before) {
            val bar = above.toPx()
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), bar, bar + fade), size = Size(size.width, bar + fade), blendMode = BlendMode.DstIn)
        }
    }
}

/** Windows lower than this are small phones, or half of a split screen. */
private val COMPACT = 660.dp

/** Steps that are also used in sheets, laid out as a page. */
private val InPage: StepFrame = { words, buttons -> PageFrame(buttons) { words() } }

@Composable
private fun SkipButton(stage: Stage, film: Film, modifier: Modifier) {
    val shown by remember { derivedStateOf { stage.time.floatValue < Film.LAST } }
    if (!shown) return
    val ink by remember(film) { derivedStateOf { film.ink(stage.time.floatValue) } }
    TextLink(tr("Skip", "건너뛰기"), { stage.time.floatValue = Film.LAST }, modifier, color = ink)
}

/** The demo's last words, and the way in. */
@Composable
private fun FilmEnd(stage: Stage, film: Film?, above: Dp, below: Dp, onNext: () -> Unit) {
    // Kept while the page slides away, when the film itself is gone.
    val kept = remember { arrayOf(film) }
    film?.let { kept[0] = it }
    val near by remember { derivedStateOf { stage.time.floatValue > Film.LAST - 1f } }
    if (!near) return
    val shown by remember { derivedStateOf { stage.time.floatValue >= Film.LAST } }
    val c = pu
    BoxWithConstraints(Modifier.fillMaxSize().padding(top = above, bottom = below + 20.dp), contentAlignment = Alignment.BottomCenter) {
        val short = maxHeight < 420.dp
        Column(
            Modifier.widthIn(max = 488.dp).fillMaxWidth().padding(horizontal = 24.dp).then(if (shown) Modifier else Modifier.clearAndSetSemantics { }),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.spot(Spot.FILM_WORDS).graphicsLayer {
                    val p = kept[0]?.words(stage.time.floatValue) ?: 1f
                    alpha = unit(p * 1.4f)
                    translationY = (1f - p) * 60.dp.toPx()
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    tr("Say it once, and I'll use your phone for you", "한 번만 말하면 폰을 대신 써 드려요"),
                    Modifier.semantics { heading() }, style = DisplayStyle, fontSize = if (short) 28.sp else 36.sp, lineHeight = if (short) 33.sp else 41.sp, color = c.text, textAlign = TextAlign.Center,
                )
                Text(
                    tr("Works in the apps you already have.", "이미 쓰고 있는 앱에서 그대로 돼요."),
                    Modifier.padding(top = 10.dp), style = UnderStyle, fontSize = 17.sp, lineHeight = 24.sp, color = c.textSub, textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(if (short) 14.dp else 28.dp))
            Column(
                Modifier.graphicsLayer {
                    val p = kept[0]?.button(stage.time.floatValue) ?: 1f
                    alpha = unit(p * 2f)
                    translationY = (1f - p) * 120.dp.toPx()
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                BigButton(tr("Get started", "시작하기"), { if (shown) onNext() })
                CountingNote(Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** Our AI for the first tasks, unless the person already has their own. Returns what went wrong, for the person. */
private suspend fun prepareAi(context: Context, settings: SettingsStore): String? {
    val mode = settings.authMode.first()
    val own = mode != AuthMode.COMPATIBLE && settings.providerKey(mode).first().isNotBlank()
    return if (own) null else HostedPlan.startTrial(context, settings)
}

/** One real task on this phone, picked with a tap: seeing it work is what makes someone want it. */
@Composable
private fun PickPage(preparing: String?, problem: String?, onPick: (QuickAction, Rect?) -> Unit, onSkip: () -> Unit) {
    val c = pu
    PageFrame(buttons = { TextLink(tr("Look around first", "먼저 둘러보기"), onSkip, color = c.text) }) {
        Headline(tr("Pick one.\nWatch me do it.", "하나 골라 보세요.\n제가 해 볼게요."), Modifier.spot(Spot.PICK_TITLE))
        Sub(tr("On your phone, for real, and free.", "지금 이 폰에서 진짜로, 무료로요."), Modifier.spot(Spot.PICK_LINE))
        problem?.let {
            Text(
                it, Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                fontSize = 15.sp, lineHeight = 21.sp, color = c.danger,
            )
        }
        Spacer(Modifier.weight(1f).heightIn(min = 22.dp))
        Column(Modifier.spot(Spot.PICK_TASKS), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (qa in DEMOS) Choice(qa, busy = preparing == qa.label) { onPick(qa, it) }
        }
    }
}

/** One task to pick: what it is, and what will be done. It tells where it stood when it was tapped. */
@Composable
private fun Choice(qa: QuickAction, busy: Boolean, onPick: (Rect?) -> Unit) {
    val c = pu
    val touch = remember { MutableInteractionSource() }
    val sheet = LocalSheet.current
    val density = LocalDensity.current.density
    val here = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Row(
        Modifier.fillMaxWidth().onPlaced { here[0] = it }.squeeze(touch, .98f).pane(RoundedCornerShape(26.dp))
            .clickable(touch, LocalIndication.current, role = Role.Button, onClickLabel = tr("Start this task", "이 작업 시작")) {
                val at = here[0]?.takeIf { it.isAttached }
                val page = sheet[0]?.takeIf { it.isAttached }
                onPick(if (at == null || page == null) null else page.localBoundingBoxOf(at, false).let { Rect(it.left / density, it.top / density, it.right / density, it.bottom / density) })
            }
            .padding(horizontal = 20.dp, vertical = 17.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(qa.label, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium, color = c.text)
            if (qa.note.isNotEmpty()) Text(qa.note, Modifier.padding(top = 2.dp), fontSize = 15.sp, lineHeight = 20.sp, color = c.textSub)
        }
        if (busy) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(20.dp), color = c.accent, strokeWidth = 2.dp)
    }
}

/** What they asked for, in their own words' bubble. */
@Composable
private fun Request(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.clip(RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp)).background(pu.primary).padding(horizontal = 17.dp, vertical = 11.dp),
        fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = pu.onPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

/** The task's own words on their way from the card that was tapped to where they stay on the next page. */
@Composable
private fun TravellingRequest(stage: Stage, text: String) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Placed by its left edge, whichever way the text runs.
    Box(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
        Request(
            text,
            Modifier.widthIn(max = 440.dp).clearAndSetSemantics { }.graphicsLayer {
                val card = stage.picked
                val slot = stage.spots[Spot.REQUEST]
                if (card == null || slot == null || stage.seconds.floatValue >= WALKED_IN) {
                    alpha = 0f
                    return@graphicsLayer
                }
                val p = go(stage.seconds.floatValue, 0f, TURN_MS / 1000f)
                val x0 = if (rtl) card.right - 20f - size.width / density else card.left + 20f
                translationX = mix(x0, slot.left, p) * density
                translationY = mix(card.top + 16f, slot.top, p) * density
            },
        )
    }
}

@Composable
private fun SwitchPage(connected: Boolean, request: String, stage: Stage, onLater: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The whole drawn screen fits between the words and the buttons, with the first lines of what follows in sight.
        // On a small phone the words make way for it: it is what shows what to do.
        val compact = maxHeight < COMPACT
        val tall = (maxHeight - if (compact) 425.dp else 560.dp).coerceIn(152.dp, 304.dp)
        ControlSteps(
            connected = connected,
            onLater = onLater,
            via = Via.SETUP,
            seconds = { stage.seconds.floatValue },
            cursor = { stage.seconds.floatValue >= WALKED_IN },
            clipHeight = tall,
            compact = compact,
            brief = true,
            window = Modifier.spot(Spot.WINDOW),
            top = {
                if (request.isNotEmpty() && !compact) {
                    Request(
                        request,
                        Modifier.align(Alignment.End).spot(Spot.REQUEST).graphicsLayer { alpha = if (stage.picked == null || stage.seconds.floatValue >= WALKED_IN) 1f else 0f },
                    )
                    Spacer(Modifier.height(16.dp))
                }
            },
            frame = InPage,
        )
    }
}

/** Whether the bot's working cursor, and with it its own Stop, is on the screen now. */
@Composable
private fun rememberHandsOn(): Boolean {
    val on by PhoneUseAccessibilityService.connected.collectAsState()
    val cursor = remember(on) { PhoneUseAccessibilityService.instance?.overlay?.cursor ?: MutableStateFlow(null) }
    return cursor.collectAsState().value != null
}

/** Seen for a moment before the bot opens another app, and again by someone who comes back to look. */
@Composable
private fun WorkPage(task: String) {
    val runner = AppGraph.runner
    val steps by runner.liveSteps.collectAsState()
    val card by runner.chatGate.card.collectAsState()
    val question = card
    val handsOn = rememberHandsOn()
    PageFrame(
        bottom = true,
        buttons = {
            // The same near-black pill as over other apps: what is being done, and Stop.
            val shape = RoundedCornerShape(30.dp)
            Row(
                Modifier.fillMaxWidth().padding(bottom = 6.dp).alpha(if (handsOn) 0f else 1f).clip(shape).background(BubbleInk).heightIn(min = 60.dp).padding(start = 22.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimatedContent(
                    if (question != null) tr("Waiting for you", "답을 기다려요") else steps.lastOrNull()?.text ?: tr("Getting started…", "시작하는 중…"),
                    Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    transitionSpec = {
                        val glide = Motion.page(IntOffset.VisibilityThreshold)
                        (fadeIn(Motion.fade()) + slideInVertically(glide) { it / 2 }) togetherWith
                            (fadeOut(Motion.fadeOut()) + slideOutVertically(glide) { -it / 2 }) using SizeTransform(clip = false)
                    },
                    contentAlignment = Alignment.CenterStart,
                    label = "firstStep",
                ) { line -> Text(line, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Box(
                    Modifier.padding(start = 10.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Color(0x29FFFFFF))
                        .clickable(role = Role.Button) { runner.stop() }.padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(tr("Stop", "중단"), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White) }
            }
        },
    ) {
        Column(Modifier.spot(Spot.WORK_WORDS)) {
            Headline(if (question != null) tr("One question", "하나만 물어볼게요") else tr("On it", "하고 있어요"))
            Sub(task)
        }
        if (question != null) {
            Spacer(Modifier.height(18.dp))
            ChatCardView(question, onAnswer = { id, text -> runner.chatGate.answer(id, text) })
        }
    }
}

/** It worked: how long it took, what came of it, and what that used. */
@Composable
private fun GoodPage(run: AgentRunner.RunResult?, onNext: () -> Unit, onAgain: () -> Unit) {
    val seconds = run?.seconds ?: 0
    // A question at its end can't be answered here, and would only leave them wondering how.
    val answer = run?.answer?.trimEnd()?.removeSuffix(run.followUp?.trim().orEmpty())?.trimEnd()
    PageFrame(
        buttons = {
            BigButton(tr("Next", "다음"), onNext)
            TextLink(tr("Try another one", "다른 것도 해 보기"), onAgain, Modifier.padding(top = 2.dp), color = pu.text)
        },
    ) {
        Headline(if (seconds in 1..600) tr("Done in ${lasted(seconds)}", "${lasted(seconds)} 만에 끝!") else tr("Done!", "끝났어요!"))
        if (run?.asked != true) Sub(tr("And you only tapped once.", "한 번만 눌렀을 뿐이에요."))
        // The cursor sits on its corner.
        Spacer(Modifier.height(44.dp))
        if (!answer.isNullOrBlank()) {
            Box(Modifier.spot(Spot.ANSWER).fillMaxWidth().pane(RoundedCornerShape(30.dp)).padding(horizontal = 22.dp, vertical = 20.dp)) { MarkdownText(answer) }
        } else {
            Spacer(Modifier.spot(Spot.ANSWER).fillMaxWidth().height(1.dp))
        }
        FreeTasks(Modifier.padding(top = 20.dp))
    }
}

/** "1 of 3 free tasks used", with its bar filling as the count comes in. */
@Composable
private fun FreeTasks(modifier: Modifier = Modifier) {
    val meter = rememberUsageMeter()
    AnimatedVisibility(meter?.fraction != null, modifier, enter = fadeIn(Motion.fade()), exit = fadeOut(Motion.fadeOut())) {
        val m = meter ?: return@AnimatedVisibility
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Text(UsageWords.title(m), fontSize = 15.sp, lineHeight = 21.sp, color = pu.textSub)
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
    PageFrame(
        bottom = true,
        buttons = {
            if (out) {
                BigButton(tr("Next", "다음"), onNext)
            } else {
                BigButton(tr("Try another one", "다른 것 해 보기"), onAgain)
                TextLink(tr("Go on without it", "그냥 계속하기"), onNext, Modifier.padding(top = 2.dp), color = c.text)
            }
        },
    ) {
        Column(Modifier.spot(Spot.SAD_WORDS)) {
            if (needsAi) {
                Headline(tr("Let's keep going!", "계속해 볼까요?"))
                answer?.let { Sub(it) }
            } else {
                Headline(tr("That one beat me", "이번엔 못 해냈어요"))
                Sub(tr("It happens with some screens. Another one usually works.", "가끔 어려운 화면이 있어요. 다른 건 대개 잘 돼요."))
                if (!answer.isNullOrBlank()) {
                    Text(answer, Modifier.padding(top = 16.dp), fontSize = 15.sp, lineHeight = 21.sp, color = c.textSub, maxLines = 8, overflow = TextOverflow.Ellipsis)
                }
            }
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
    PageFrame(
        bottom = true,
        buttons = {
            LiveDockAtRest(onTalk)
            TextLink(tr("Look around first", "먼저 둘러보기"), onLook, Modifier.padding(top = 8.dp), color = pu.text)
        },
    ) {
        Column(Modifier.spot(Spot.DONE_WORDS).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                tr("You're all set", "준비 끝!"), Modifier.semantics { heading() },
                style = DisplayStyle, fontSize = 34.sp, lineHeight = 39.sp, color = pu.text, textAlign = TextAlign.Center,
            )
            Quiet(tr("From now on, tap the blue button and tell me what you need.", "이제 파란 버튼을 누르고 필요한 걸 말해 주세요."))
            // What is still free, said where the person decides what to ask next.
            val meter = rememberUsageMeter()
            val left = meter?.left ?: 0
            if (meter?.plan == UsageMeter.Plan.FREE_TASKS && left > 0) {
                Quiet(
                    if (left == 1) tr("One free task left: ask me anything.", "무료 작업이 1개 남았어요. 뭐든 시켜 보세요.")
                    else tr("$left free tasks left: ask me anything.", "무료 작업이 ${left}개 남았어요. 뭐든 시켜 보세요."),
                )
            }
        }
        CountingQuestion(Modifier.padding(top = 22.dp))
    }
}

@Composable
private fun Quiet(text: String) = Text(text, Modifier.padding(top = 8.dp), style = UnderStyle, fontSize = 17.sp, lineHeight = 24.sp, color = pu.textSub, textAlign = TextAlign.Center)
