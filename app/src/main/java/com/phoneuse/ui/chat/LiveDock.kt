package com.phoneuse.ui.chat

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.launch
import com.phoneuse.ui.voice.VoicePackUi
import com.phoneuse.i18n.tr
import com.phoneuse.live.LiveVoice
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.ui.setup.ControlGate
import com.phoneuse.ui.theme.ActionBrush
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.squeeze
import com.phoneuse.ui.voice.packRing
import com.phoneuse.ui.voice.rememberVoicePack
import com.phoneuse.voice.PackState
import com.phoneuse.voice.VoicePacks
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.PI
import kotlin.math.sin

/** What the dock's words are about; the words glide only when this changes, never for each word heard. */
private enum class DockLine { IDLE, OFFER, DOWNLOADING, READY, OPENING, LISTENING, PAUSED, HEARD, NOTICE }

/** The end of a long sentence, from a word's start: what was just said matters more than how it began. */
internal fun liveTail(text: String, max: Int = 84): String {
    if (text.length <= max) return text
    val cut = text.takeLast(max)
    return "…" + cut.substringAfter(' ', cut)
}

/**
 * The home's one big button: tap it and talk. The pill grows into a card while it listens: the microphone turns into
 * bars that follow the voice, the words appear as they are heard, and Start sends them without waiting for a pause.
 * What is said goes to [onSay] (this chat); without control on, the tap leads through turning it on first.
 */
@Composable
fun LiveDock(onSay: (String) -> Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val on by LiveVoice.on.collectAsState()
    val listening by LiveVoice.listening.collectAsState()
    val paused by LiveVoice.paused.collectAsState()
    val inCall by LiveVoice.inCall.collectAsState()
    val heard by LiveVoice.heard.collectAsState()
    val notice by LiveVoice.notice.collectAsState()
    val pending by LiveVoice.pending.collectAsState()
    val say by rememberUpdatedState(onSay)
    DisposableEffect(Unit) {
        val take: (String) -> Boolean = { say(it) }
        LiveVoice.chat = take
        // A new dock may already have taken over (the chat moved to another layout).
        onDispose { if (LiveVoice.chat === take) LiveVoice.chat = null }
    }
    LaunchedEffect(Unit) { LiveVoice.prepare(context) }

    // The better voice is offered here, in the button itself, once it is clear they want to talk. While it downloads,
    // a ring fills around the microphone and talking works as before.
    val better = rememberBetterVoice()
    val pack = better.pack
    val controlOn by PhoneUseAccessibilityService.connected.collectAsState()
    val offering = better.asking && !on && pack.offers
    val speak = { ControlGate.whenOn { LiveVoice.turnOn(context) } }

    val line = when {
        offering -> DockLine.OFFER
        !on && pack.percent != null -> DockLine.DOWNLOADING
        !on && better.justCame -> DockLine.READY
        !on -> DockLine.IDLE
        notice.isNotBlank() -> DockLine.NOTICE
        heard.isNotBlank() -> DockLine.HEARD
        paused -> DockLine.PAUSED
        listening -> DockLine.LISTENING
        else -> DockLine.OPENING
    }
    val words = lasting(heard)
    val note = lasting(notice)
    val touch = remember { MutableInteractionSource() }
    Column(
        modifier.dockSurface(touch, better).then(
            // The whole pill is the button; once it listens, only End, Start and the bars are.
            if (on || offering) Modifier else Modifier.clickable(touch, LocalIndication.current, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                // One question at a time: without control on, this tap leads to that; the voice comes up on a later one.
                if (controlOn && pack.offers) better.asking = true else speak()
            },
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = DOCK_HEIGHT).padding(start = 26.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnimatedContent(
                targetState = line,
                // Not a live region: a screen reader saying these lines would be heard by the microphone as a task.
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    val glide = Motion.page(IntOffset.VisibilityThreshold)
                    ((fadeIn(Motion.fade()) + slideInVertically(glide) { it / 3 }) togetherWith
                        (fadeOut(Motion.fadeOut()) + slideOutVertically(glide) { -it / 3 }))
                        .using(SizeTransform(clip = false) { _, _ -> Motion.card(IntSize.VisibilityThreshold) })
                },
                contentAlignment = Alignment.CenterStart,
                label = "liveWords",
            ) { shown ->
                when (shown) {
                    DockLine.IDLE -> DockWords(tr("Tap and talk", "누르고 말하세요"), tr("I'll do it on your phone", "폰에서 대신 해 드려요"))
                    DockLine.OFFER -> DockWords(pack.title, pack.detail)
                    DockLine.DOWNLOADING -> DockWords(tr("Tap and talk", "누르고 말하세요"), pack.coming)
                    DockLine.READY -> DockWords(pack.ready, tr("Tap and talk", "누르고 말하세요"))
                    DockLine.OPENING -> DockWords(tr("One moment…", "잠깐만요…"), tr("Opening the microphone", "마이크를 켜는 중"))
                    DockLine.LISTENING -> DockWords(tr("I'm listening", "듣고 있어요"), if (pack.percent != null) pack.coming else tr("Say what you want done", "할 일을 말해 주세요"))
                    DockLine.PAUSED -> DockWords(tr("Paused", "잠시 멈춤"), if (inCall) tr("You're on a call", "통화 중이에요") else tr("Your phone is playing sound", "폰에서 소리가 나고 있어요"))
                    DockLine.HEARD -> DockWords(liveTail(words), null)
                    DockLine.NOTICE -> DockWords(note.substringBefore(". "), note.substringAfter(". ", "").ifBlank { null })
                }
            }
            Spacer(Modifier.width(14.dp))
            LiveOrb(on, listening, onEnd = { LiveVoice.turnOff() }, Modifier.packRing(pack.state, Color.White), tick = !on && better.justCame)
        }
        BetterVoiceButtons(offering, better) { speak() }
        AnimatedVisibility(
            visible = on,
            enter = expandVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeIn(Motion.fade()),
            exit = shrinkVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeOut(Motion.fadeOut()),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                // Start slides in beside End once there is something to send.
                val start by animateFloatAsState(if (pending) 1f else 0f, Motion.Card, label = "startNow")
                DockButton(tr("End", "종료"), Color(0x33FFFFFF), Color.White, Modifier.weight(1f)) { LiveVoice.turnOff() }
                if (start > 0.02f) {
                    Spacer(Modifier.width(8.dp * start.coerceAtMost(1f)))
                    DockButton(
                        tr("Start now", "바로 시작"), Color.White, DockInk,
                        Modifier.weight(1.4f * start).graphicsLayer { alpha = start.coerceIn(0f, 1f) },
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        LiveVoice.startNow()
                    }
                }
            }
        }
    }
}

private val DOCK_HEIGHT = 76.dp
private val ORB = 52.dp

/** The offer of a better voice inside the dock: asked for, on its way, and here. */
private class BetterVoice {
    lateinit var pack: VoicePackUi
    var asking by mutableStateOf(false)

    /** It arrived just now, while this dock was on the screen: said once, for a moment. */
    var justCame by mutableStateOf(false)

    /** The button that was tapped, on its way to become the ring around the microphone. */
    val flight = Animatable(1f)
}

@Composable
private fun rememberBetterVoice(): BetterVoice {
    val better = remember { BetterVoice() }
    better.pack = rememberVoicePack()
    val here = better.pack.state == PackState.Ready
    val before = remember { booleanArrayOf(here) }
    LaunchedEffect(here) {
        if (here && !before[0]) {
            better.justCame = true
            delay(CAME_MS)
            better.justCame = false
        }
        before[0] = here
    }
    return better
}

private const val CAME_MS = 3_200L

/**
 * The pill itself, for the dock and the dock at rest: a piece of the first run's night sky, deep where the words are and
 * brighter toward the voice, behind the same ribbed glass, with light along its top edge. Drawn once and kept: at rest
 * it costs nothing.
 */
@Composable
private fun Modifier.dockSurface(touch: MutableInteractionSource, better: BetterVoice): Modifier {
    val shape = RoundedCornerShape(DOCK_HEIGHT / 2)
    return fillMaxWidth()
        .squeeze(touch, 0.98f)
        .shadow(8.dp, shape, ambientColor = DockShade, spotColor = DockShade)
        .clip(shape)
        .drawWithCache {
            val rtl = layoutDirection == LayoutDirection.Rtl
            val edge = 1.dp.toPx()
            val sky = Brush.linearGradient(DockSky, Offset(0f, 0f), Offset(size.width, size.height * 0.4f))
            val rib = 15.dp.toPx()
            val ribs = (size.width * 0.52f / rib).toInt()
            val light = Brush.horizontalGradient(listOf(Color.White, Color.Transparent), 0f, rib * 0.7f)
            val rim = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.55f), Color.White.copy(alpha = 0.10f)), endY = minOf(size.height, 60.dp.toPx()))
            val round = CornerRadius(DOCK_HEIGHT.toPx() / 2 - edge / 2)
            onDrawWithContent {
                // The bright side is where the voice is: on the left in Arabic.
                scale(if (rtl) -1f else 1f, 1f) {
                    drawRect(sky)
                    for (i in 1..ribs) {
                        translate(left = size.width - i * rib) {
                            drawRect(light, size = Size(rib * 0.7f, size.height), alpha = 0.15f * (1f - (i - 1f) / ribs))
                        }
                    }
                }
                drawContent()
                drawRoundRect(rim, Offset(edge / 2, edge / 2), Size(size.width - edge, size.height - edge), round, style = Stroke(edge))
                val p = better.flight.value
                if (p < 1f) {
                    // "Get it" on its way up to become the ring around the voice, both on the same side.
                    val gap = 12.dp.toPx()
                    val orb = ORB.toPx()
                    val wide = size.width * 0.55f
                    val w = wide + (orb - wide) * p
                    val h = 48.dp.toPx() + (orb - 48.dp.toPx()) * p
                    val top = DOCK_HEIGHT.toPx()
                    val y = top + ((top - orb) / 2 - top) * p
                    drawRoundRect(Color.White, Offset(if (rtl) gap else size.width - gap - w, y), Size(w, h), CornerRadius(h / 2), alpha = 1f - ((p - 0.6f) * 2.5f).coerceIn(0f, 1f))
                }
            }
        }
}

/** From where the words begin to where the voice is. White reads on all of it. */
private val DockSky = listOf(Color(0xFF14308F), Color(0xFF1D4BD6), Color(0xFF2F6DF6))
private val DockShade = Color(0xFF0A2278)

/** "Not now" goes straight on to listening, and is remembered for that language only. */
@Composable
private fun BetterVoiceButtons(open: Boolean, better: BetterVoice, speak: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    AnimatedVisibility(
        visible = open,
        enter = expandVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeIn(Motion.fade()),
        exit = shrinkVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeOut(Motion.fadeOut()),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            DockButton(tr("Not now", "나중에"), Color(0x33FFFFFF), Color.White, Modifier.weight(1f)) {
                better.asking = false
                VoicePacks.decline()
                speak()
            }
            Spacer(Modifier.width(8.dp))
            DockButton(if (better.pack.state == PackState.Failed) tr("Go on", "이어받기") else tr("Get it", "받기"), Color.White, DockInk, Modifier.weight(1.4f)) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                better.asking = false
                better.pack.get()
                scope.launch {
                    better.flight.snapTo(0f)
                    better.flight.animateTo(1f, tween(500, easing = FastOutSlowInEasing))
                }
            }
        }
    }
}

/** What stands on the dock's white: the deep blue of the logo. */
private val DockInk = Color(0xFF102578)

/**
 * The dock at rest, for the last page of the first run: it looks and sits as it will on the home, offers the better
 * voice as there, and works. [onTalk] goes to the home, listening.
 */
@Composable
fun LiveDockAtRest(onTalk: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val touch = remember { MutableInteractionSource() }
    val better = rememberBetterVoice()
    val pack = better.pack
    val controlOn by PhoneUseAccessibilityService.connected.collectAsState()
    val offering = better.asking && pack.offers
    Column(
        modifier.dockSurface(touch, better).then(
            if (offering) Modifier else Modifier.clickable(touch, LocalIndication.current, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (controlOn && pack.offers) better.asking = true else onTalk()
            },
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = DOCK_HEIGHT).padding(start = 26.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                when {
                    offering -> DockWords(pack.title, pack.detail)
                    pack.percent != null -> DockWords(tr("Tap and talk", "누르고 말하세요"), pack.coming)
                    better.justCame -> DockWords(pack.ready, tr("Tap and talk", "누르고 말하세요"))
                    else -> DockWords(tr("Tap and talk", "누르고 말하세요"), tr("I'll do it on your phone", "폰에서 대신 해 드려요"))
                }
            }
            Spacer(Modifier.width(14.dp))
            LiveOrb(on = false, listening = false, onEnd = {}, Modifier.packRing(pack.state, Color.White), tick = better.justCame)
        }
        BetterVoiceButtons(offering, better, onTalk)
    }
}

@Composable
private fun DockWords(title: String, sub: String?) {
    Column {
        Text(
            title,
            fontSize = 19.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            maxLines = if (sub == null) 3 else 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (sub != null) Text(sub, Modifier.padding(top = 1.dp), fontSize = 14.5.sp, lineHeight = 19.sp, color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DockButton(text: String, fill: Color, ink: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val touch = remember { MutableInteractionSource() }
    Box(
        modifier
            .squeeze(touch)
            .height(48.dp)
            .clip(shape)
            .background(fill)
            .clickable(touch, LocalIndication.current, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = ink, maxLines = 1, softWrap = false)
    }
}

/**
 * The voice, in a round of clear glass: its bars stand still while nobody talks, and follow the voice once it listens.
 * Rings and bars change only in the draw phase.
 */
@Composable
private fun LiveOrb(on: Boolean, listening: Boolean, onEnd: () -> Unit, modifier: Modifier = Modifier, tick: Boolean = false) {
    val level = rememberVoiceLevel(on)
    val live = animateFloatAsState(if (on) 1f else 0f, Motion.Card, label = "micToBars")
    val done = animateFloatAsState(if (tick) 1f else 0f, tween(if (tick) 420 else 260, easing = FastOutSlowInEasing), label = "voiceTick")
    Box(
        modifier
            .size(ORB)
            .drawBehind {
                val r = size.minDimension / 2
                val v = live.value.coerceIn(0f, 1f)
                if (v > 0f) {
                    val l = level.value
                    drawCircle(Color.White.copy(alpha = 0.12f * v), r + v * (9.dp.toPx() + 22.dp.toPx() * l))
                    drawCircle(Color.White.copy(alpha = 0.20f * v), r + v * (4.dp.toPx() + 11.dp.toPx() * l))
                }
            }
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.18f))
            .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
            .then(
                if (on) {
                    Modifier
                        .clickable(role = Role.Button, onClick = onEnd)
                        .semantics { contentDescription = tr("Turn off live voice", "라이브 음성 끄기") }
                } else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            PuIcons.Wave, null, tint = Color.White,
            modifier = Modifier.size(28.dp).graphicsLayer {
                val v = maxOf(live.value, done.value)
                alpha = (1f - v).coerceIn(0f, 1f)
                val s = 1f - 0.4f * v
                scaleX = s
                scaleY = s
            },
        )
        Icon(PuIcons.Check, null, tint = Color.White, modifier = Modifier.size(28.dp).graphicsLayer {
            alpha = done.value
            val s = 0.6f + 0.4f * done.value
            scaleX = s
            scaleY = s
        })
        val bars by remember { derivedStateOf { live.value > 0.01f } }
        if (bars) VoiceBars(level, listening, Color.White, Modifier.fillMaxSize().graphicsLayer { alpha = live.value.coerceIn(0f, 1f) })
    }
}

/** How loud the voice is, eased between the readings that come eight times a second. */
@Composable
internal fun rememberVoiceLevel(on: Boolean): Animatable<Float, AnimationVector1D> {
    val level = remember { Animatable(0f) }
    LaunchedEffect(on) {
        if (on) LiveVoice.level.collectLatest { level.animateTo(it, LEVEL_SPRING) } else level.animateTo(0f, LEVEL_SPRING)
    }
    return level
}

private val LEVEL_SPRING = spring<Float>(dampingRatio = 0.8f, stiffness = 420f)

/** Five bars that rise with [level] and ripple softly while [listening], all in the draw phase. */
@Composable
internal fun VoiceBars(level: Animatable<Float, AnimationVector1D>, listening: Boolean, color: Color, modifier: Modifier = Modifier, bar: Dp = 4.dp, gap: Dp = 3.5.dp) {
    val phase: State<Float> = if (listening) {
        rememberInfiniteTransition(label = "ripple").animateFloat(
            0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "phase",
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    val quiet = animateFloatAsState(if (listening) 1f else 0.45f, Motion.Soft, label = "quiet")
    Canvas(modifier) {
        val w = bar.toPx()
        val step = w + gap.toPx()
        val left = (size.width - (step * BAR_SHAPE.size - gap.toPx())) / 2
        for (i in BAR_SHAPE.indices) {
            val ripple = 0.5f + 0.5f * sin(phase.value + i * 1.1f)
            val share = (0.16f + 0.10f * ripple + 0.62f * level.value * BAR_SHAPE[i]).coerceAtMost(0.62f)
            val h = (size.height * share).coerceAtLeast(w)
            drawRoundRect(
                color.copy(alpha = color.alpha * quiet.value),
                topLeft = Offset(left + i * step, (size.height - h) / 2),
                size = Size(w, h),
                cornerRadius = CornerRadius(w / 2),
            )
        }
    }
}

private val BAR_SHAPE = floatArrayOf(0.55f, 0.95f, 1.25f, 0.95f, 0.55f)

/** [value], or while it is blank the last one that wasn't: words stay readable while they fade out. */
@Composable
private fun lasting(value: String): String {
    val kept = remember { arrayOf("") }
    if (value.isNotBlank()) kept[0] = value
    return kept[0]
}


/**
 * Live as a round button, for the composer inside a conversation: it sits where Send is while there is nothing to
 * send, and lights up while the phone listens.
 */
@Composable
fun LiveButton(modifier: Modifier = Modifier, size: Dp = 44.dp, onTurnOn: (speak: () -> Unit) -> Unit = { it() }) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val on by LiveVoice.on.collectAsState()
    val listening by LiveVoice.listening.collectAsState()
    val touch = remember { MutableInteractionSource() }
    val label = if (on) tr("Turn off live voice", "라이브 음성 끄기") else tr("Talk to DoThis bot", "DoThis bot에게 말하기")
    Box(
        modifier
            .squeeze(touch, 0.92f)
            .size(size)
            .clip(CircleShape)
            .background(ActionBrush)
            .clickable(touch, LocalIndication.current, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (on) LiveVoice.turnOff() else onTurnOn { ControlGate.whenOn { LiveVoice.turnOn(context) } }
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        if (on) {
            VoiceBars(rememberVoiceLevel(true), listening, Color.White, Modifier.fillMaxSize(), bar = 3.dp, gap = 2.5.dp)
        } else {
            Icon(PuIcons.Wave, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}
