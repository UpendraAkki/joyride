package com.phoneuse.overlay

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.i18n.tr
import com.phoneuse.live.LiveVoice
import com.phoneuse.ui.chat.VoiceBars
import com.phoneuse.ui.chat.rememberVoiceLevel
import com.phoneuse.ui.theme.AppFont
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.glass
import kotlinx.coroutines.delay

/** Stop's colour wherever it floats over another app, and nothing else's. bench/screens/walk.py looks for it. */
internal val StopRed = Color(0xFFFF6B5E)

/** On [StopRed]: over 6 to 1, readable in the sun and with weak eyes, where white would be under 3 to 1. */
private val StopInk = Color(0xFF2B0703)

private val LiveBlue = Color(0xFF347AFF)
private val Soft = Color(0x1FFFFFFF)

private const val BAR_OPEN_MS = 6_000L
private const val PAUSE_POLL_MS = 150L

/** How long the task waits for a finger that went down on its controls. */
private const val PRESS_MS = 3_000L

/** How far a finger may wander on Stop and still mean it: an unsteady hand slides, a hand that moves the button goes further. */
private val UNSTEADY = 36.dp

/**
 * What floats over the app while the bot works in it. Most of the time that is one word: Stop, where every touch ends
 * the task, with a small round end that opens the rest (speak, type, what it is doing) for a few seconds. As soon as
 * the person touches the app the task waits, and this becomes two big buttons, Stop and Carry on.
 */
@Composable
internal fun RunControls(
    state: AgentUiState,
    onType: () -> Unit,
    onStop: () -> Unit,
    onDrag: (start: Boolean, dx: Float, dy: Float) -> Unit,
) {
    val pauses by UserHands.pauses.collectAsState()
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(pauses) {
        while (UserHands.busy()) {
            paused = true
            delay(PAUSE_POLL_MS)
        }
        paused = false
    }
    val live by LiveVoice.on.collectAsState()
    val heard by LiveVoice.heard.collectAsState()
    val notice by LiveVoice.notice.collectAsState()
    // What the person said wins over what the agent is doing: they see they were heard.
    val said = if (!live) "" else notice.ifBlank { heard }
    var open by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    val openFor = LocalAccessibilityManager.current
        ?.calculateRecommendedTimeoutMillis(BAR_OPEN_MS, containsIcons = true, containsText = true, containsControls = true) ?: BAR_OPEN_MS
    LaunchedEffect(open, touches) {
        if (open) {
            delay(openFor)
            open = false
        }
    }
    when {
        paused && said.isBlank() -> PausedPanel(
            // Never gone from under a slow finger: a press keeps the task waiting.
            Modifier.onPress { UserHands.hold(PRESS_MS) },
            onStop,
            onGoOn = {
                UserHands.handBack()
                paused = false
            },
            onType = {
                UserHands.handBack()
                onType()
            },
            onDrag = onDrag,
        )
        open || said.isNotBlank() ->
            RunBar(Modifier.onPress { touches++ }, state, live, said, heard.isNotBlank() && notice.isBlank(), onType, onStop)
        else -> StopPill(live, onStop, onMore = { open = true }, onDrag)
    }
}

/** One word on a dark pill, and a round end for everything else. A drag moves it; anything less is a Stop. */
@Composable
private fun StopPill(live: Boolean, onStop: () -> Unit, onMore: () -> Unit, onDrag: (Boolean, Float, Float) -> Unit) {
    val haptics = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    val press = animateFloatAsState(if (pressed) 0.94f else 1f, Motion.Page, label = "press")
    val pop = rememberArrival()
    Row(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .glassRoom()
            .graphicsLayer {
                val s = 0.9f + 0.1f * pop.value
                scaleX = s
                scaleY = s
                alpha = pop.value.coerceIn(0f, 1f)
            }
            .glass(CircleShape)
            .clip(CircleShape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .tapOrDrag(
                    onTap = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onStop()
                    },
                    onDrag = onDrag,
                    slack = UNSTEADY,
                    onPress = {
                        pressed = it
                        // Nothing more is done while the finger is on Stop.
                        if (it) UserHands.hold(PRESS_MS)
                    },
                )
                .semantics(mergeDescendants = true) { contentDescription = tr("Stop", "중단") }
                .padding(4.dp),
        ) {
            StopFace(
                Modifier
                    .graphicsLayer {
                        scaleX = press.value
                        scaleY = press.value
                    }
                    .clip(CircleShape)
                    .background(StopRed)
                    .heightIn(min = 48.dp)
                    .padding(start = 18.dp, end = 20.dp),
            )
        }
        Box(
            Modifier
                .size(width = 52.dp, height = 56.dp)
                .tapOrDrag(onMore, onDrag)
                .semantics { contentDescription = tr("Say or type something", "말하거나 입력하기") }
                .padding(end = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (live) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(LiveBlue), contentAlignment = Alignment.Center) {
                    Icon(PuIcons.Mic, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            } else {
                Icon(PuIcons.Bubble, null, tint = Color(0xD9FFFFFF), modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** The bar behind the round end: speak, what it is doing now, type, and Stop where it was. */
@Composable
private fun RunBar(
    modifier: Modifier,
    state: AgentUiState,
    live: Boolean,
    said: String,
    mine: Boolean,
    onType: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    val listening by LiveVoice.listening.collectAsState()
    val label = said.ifBlank { state.lines.lastOrNull()?.takeIf { it.isNotBlank() } ?: phaseLabel(state.phase) }
    val rise = rememberArrival()
    Box(
        modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .glassRoom()
            .graphicsLayer {
                translationY = (1f - rise.value) * 24.dp.toPx()
                alpha = rise.value.coerceIn(0f, 1f)
            },
    ) {
        Row(
            Modifier
                .widthIn(min = 260.dp, max = 380.dp)
                .glass(CircleShape)
                .clip(CircleShape)
                .heightIn(min = 60.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Tap to talk hands-free; lit, with a moving waveform, while it listens.
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (live) LiveBlue else Soft)
                    .clickable(role = Role.Button) { LiveVoice.toggle(context) }
                    .semantics { contentDescription = if (live) tr("Turn off live voice", "라이브 음성 끄기") else tr("Turn on live voice", "라이브 음성 켜기") },
                contentAlignment = Alignment.Center,
            ) {
                if (live) VoiceBars(rememberVoiceLevel(true), listening, Color.White, Modifier.fillMaxSize(), bar = 3.dp, gap = 2.5.dp)
                else Icon(PuIcons.Mic, null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                Crossfade(label, animationSpec = tween(180), label = "barText") { text ->
                    Text(
                        text,
                        fontSize = 14.5.sp,
                        lineHeight = 18.sp,
                        fontFamily = AppFont,
                        fontWeight = FontWeight.Medium,
                        color = if (mine) Color(0xFF67B3FF) else Color(0xFFF2F2F2),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            RoundButton(PuIcons.Keyboard, tr("Type an instruction", "지시 입력"), Color.Transparent, onType)
            Spacer(Modifier.width(2.dp))
            StopButton(onStop, height = 48.dp)
        }
    }
}

/**
 * The person's hands are on the phone: the task waits. Two buttons too big to miss and one to say something; left
 * alone, the task carries on by itself.
 */
@Composable
private fun PausedPanel(
    modifier: Modifier,
    onStop: () -> Unit,
    onGoOn: () -> Unit,
    onType: () -> Unit,
    onDrag: (Boolean, Float, Float) -> Unit,
) {
    val rise = rememberArrival()
    val shape = RoundedCornerShape(30.dp)
    Box(
        modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .glassRoom()
            .graphicsLayer {
                translationY = (1f - rise.value) * 24.dp.toPx()
                alpha = rise.value.coerceIn(0f, 1f)
            },
    ) {
        Column(
            Modifier
                .widthIn(min = 300.dp, max = 380.dp)
                .glass(shape)
                .clip(shape)
                .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                if (UserHands.asked) tr("I'm waiting. Say “carry on” when you're ready", "기다릴게요. 준비되면 “계속해”라고 하세요")
                else tr("I'm waiting while you use the phone", "직접 쓰시는 동안 기다릴게요"),
                Modifier
                    .fillMaxWidth()
                    // Held here it moves out of the way of what they want to press.
                    .tapOrDrag(onTap = null, onDrag)
                    .padding(horizontal = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontFamily = AppFont,
                fontWeight = FontWeight.Medium,
                color = Color(0xFFF2F2F2),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                StopButton(onStop, Modifier.weight(1f), height = 58.dp)
                Row(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 58.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(role = Role.Button, onClick = onGoOn)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(PuIcons.Play, null, tint = Color.Black, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Carry on", "계속하기"), color = Color.Black, fontSize = 17.sp, fontFamily = AppFont, fontWeight = FontWeight.SemiBold, maxLines = 2)
                }
                RoundButton(PuIcons.Bubble, tr("Say or type something", "말하거나 입력하기"), Soft, onType)
            }
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, background: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Color(0xE6FFFFFF), modifier = Modifier.size(22.dp))
    }
}

/** Stop as it looks everywhere over other apps: the sign, the word and the colour, and a buzz when it is pressed. */
@Composable
internal fun StopButton(onStop: () -> Unit, modifier: Modifier = Modifier, height: Dp = 52.dp) {
    val haptics = LocalHapticFeedback.current
    StopFace(
        modifier
            .clip(CircleShape)
            .background(StopRed)
            .clickable(role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onStop()
            }
            .heightIn(min = height)
            .padding(horizontal = 16.dp),
    )
}

@Composable
private fun StopFace(modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        Icon(PuIcons.Stop, null, tint = StopInk, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(tr("Stop", "중단"), color = StopInk, fontSize = 17.sp, fontFamily = AppFont, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

internal fun phaseLabel(phase: AgentPhase): String = when (phase) {
    AgentPhase.THINKING -> tr("Thinking", "생각 중")
    AgentPhase.ACTING -> tr("Operating the phone", "폰 조작 중")
    AgentPhase.WAITING_USER -> tr("Waiting for your answer", "답을 기다리는 중")
    AgentPhase.IDLE -> tr("Wrapping up", "정리 중")
}

/** Runs [block] when a finger goes down anywhere inside, whatever it then does. */
private fun Modifier.onPress(block: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) block()
    }
}

/** 0 to 1 once, with the cards' spring, when what uses it appears; read it while drawing only. */
@Composable
internal fun rememberArrival(): Animatable<Float, AnimationVector1D> {
    val arrival = remember { Animatable(0f) }
    LaunchedEffect(Unit) { arrival.animateTo(1f, Motion.Card) }
    return arrival
}

/** The room a [glass] control keeps in its window for its shadow; no more, since it takes touches from the app. */
internal fun Modifier.glassRoom() = padding(start = 7.dp, end = 7.dp, top = 5.dp, bottom = 12.dp)

/**
 * A tap calls [onTap] (null: only a handle to drag by); moving further than [slack] (and the touch slop) drags instead:
 * [onDrag] (true, 0, 0) once, then the finger's travel on the screen since then. [onPress] tells when the finger is
 * down. Screen coordinates, because the window itself moves under the finger.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.tapOrDrag(
    onTap: (() -> Unit)?,
    onDrag: (Boolean, Float, Float) -> Unit,
    slack: Dp = 0.dp,
    onPress: (Boolean) -> Unit = {},
): Modifier = composed {
    val slop = maxOf(LocalViewConfiguration.current.touchSlop, with(LocalDensity.current) { slack.toPx() })
    val latestTap by rememberUpdatedState(onTap)
    val latestDrag by rememberUpdatedState(onDrag)
    val latestPress by rememberUpdatedState(onPress)
    var fromX by remember { mutableFloatStateOf(0f) }
    var fromY by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    this
        .then(if (onTap == null) Modifier else Modifier.semantics { role = Role.Button; onClick { latestTap?.invoke(); true } })
        .pointerInteropFilter { e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    fromX = e.rawX
                    fromY = e.rawY
                    dragging = false
                    latestPress(true)
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - fromX
                    val dy = e.rawY - fromY
                    if (dragging) {
                        latestDrag(false, dx, dy)
                    } else if (dx * dx + dy * dy > slop * slop) {
                        // It moves from here on, so nothing jumps by the distance the finger was allowed to wander.
                        dragging = true
                        fromX = e.rawX
                        fromY = e.rawY
                        latestPress(false)
                        latestDrag(true, 0f, 0f)
                    }
                }
                android.view.MotionEvent.ACTION_UP -> {
                    latestPress(false)
                    if (!dragging) latestTap?.invoke()
                }
                android.view.MotionEvent.ACTION_CANCEL -> latestPress(false)
            }
            true
        }
}
