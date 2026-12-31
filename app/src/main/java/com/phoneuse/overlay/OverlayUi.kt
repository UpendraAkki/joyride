package com.phoneuse.overlay

import com.phoneuse.i18n.tr
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.ui.chat.CardHeader
import com.phoneuse.ui.chat.ConfirmDetails
import com.phoneuse.ui.chat.OptionButtons
import com.phoneuse.ui.chat.confirmCopy
import com.phoneuse.ui.chat.look
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.glass
import com.phoneuse.ui.theme.ButtonPair
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.AppFont
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.SendCircle
import com.phoneuse.ui.theme.motionOff
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.delay

/** The light around the screen: the sky's blues, the same in light and dark, brightest where the light falls in. */
private val GlowEdge = listOf(Color(0xFFA9C6FF), Color(0xFF4A83FF), Color(0xFF2C6BF2), Color(0xFF6E9DFF))
private val GlowSoft = Color(0xFF5E93FF)
private val Halo = Color(0xFF4A83FF)

private const val GLOW_STEPS = 24
private const val CORNER_DP = 36f
private const val EDGE_DP = 2f
private const val GLOW_DP = 14f

/**
 * The glow around the screen while the agent works; [shown] false fades it out (the run is over). Each time the agent
 * starts to think it swells once, slowly, and again every few seconds if it takes long. In between it holds still, so
 * the phone is not made to draw the whole screen over and over while an app under it needs the time.
 */
@Composable
fun BorderGlow(phase: AgentPhase, shown: Boolean = true) {
    val visible = animateFloatAsState(if (shown) 1f else 0f, Motion.fade(), label = "glow")
    val gone by remember { derivedStateOf { visible.value <= 0.01f } }
    if (!shown && gone) return
    val thinking = phase == AgentPhase.THINKING
    val swell = remember { Animatable(GLOW_REST) }
    LaunchedEffect(thinking) {
        if (!thinking || motionOff()) {
            swell.animateTo(GLOW_REST, tween(300))
            return@LaunchedEffect
        }
        while (true) {
            swell.animateTo(1f, tween(650, easing = Motion.EaseOut))
            swell.animateTo(GLOW_REST, tween(1100, easing = LinearOutSlowInEasing))
            delay(GLOW_PAUSE_MS)
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                // Fades each ring by itself: a layer as big as the screen would be filled and blended on every frame.
                compositingStrategy = CompositingStrategy.ModulateAlpha
                alpha = swell.value * visible.value
            }
            .drawBehind { drawInnerGlow() },
    )
}

private const val GLOW_REST = 0.62f
private const val GLOW_PAUSE_MS = 2_600L

private fun DrawScope.drawInnerGlow() {
    val edge = EDGE_DP.dp.toPx()
    val glow = GLOW_DP.dp.toPx()
    val corner = CORNER_DP.dp.toPx()
    // Fading rings first (outermost = strongest), then the crisp edge on top.
    val stepPx = glow / GLOW_STEPS
    for (i in 0 until GLOW_STEPS) {
        val inset = edge + i * stepPx + stepPx / 2
        val falloff = 1f - i / GLOW_STEPS.toFloat()
        drawRoundRect(
            color = GlowSoft.copy(alpha = 0.22f * falloff * falloff),
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2 * inset, size.height - 2 * inset),
            cornerRadius = CornerRadius((corner - inset).coerceAtLeast(0f)),
            style = Stroke(stepPx + 0.5f),
        )
    }
    drawRoundRect(
        brush = Brush.linearGradient(GlowEdge, Offset.Zero, Offset(size.width, size.height)),
        topLeft = Offset(edge / 2, edge / 2),
        size = Size(size.width - edge, size.height - edge),
        cornerRadius = CornerRadius(corner),
        style = Stroke(edge),
    )
}

/**
 * The docked panel at the bottom of the screen while the agent works (OverlayRunning board): status and
 * a stop chip, the last three log lines, and an input to steer. A question card takes the panel's place
 * (OverlayConfirm board), with the input and stop below it.
 *
 * [afterRun]: the run has ended and the overlay stays for the bot's follow-up question. Then the dock is only the
 * reply bar while [replyOpen] ([onReply] sends the composer's text, true when it went; [onCloseReply] is ✕), and
 * nothing once the reply is sent.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DockContent(
    afterRun: Boolean = false,
    replyOpen: Boolean = false,
    onReply: () -> Boolean = { false },
    onCloseReply: () -> Unit = {},
    state: AgentUiState,
    draft: TextFieldValue,
    onDraftChange: (TextFieldValue) -> Unit,
    focusClears: Int,
    onStop: () -> Unit,
    onSubmit: (DockCard?) -> Boolean,
    onCardResult: (id: Long, result: String) -> Unit,
    onInputFocus: (Boolean) -> Unit,
    onVoice: () -> Unit = {},
    onMoveHandoff: () -> Unit = {},
    handoffSize: IntSize? = null,
    collapsed: Boolean = false,
    onCollapse: (Boolean) -> Unit = {},
    atTop: Boolean = false,
    onMovePanel: () -> Unit = {},
    /** After the run: the reply bar is folded into a small button (the user went on using the app). */
    replyFolded: Boolean = false,
    onUnfoldReply: () -> Unit = {},
    /** Drags the running controls: (true, 0, 0) when a drag starts, then the finger's travel on the screen since then. */
    onIslandDrag: (start: Boolean, dx: Float, dy: Float) -> Unit = { _, _, _ -> },
    /** After the person dragged the cursor onto something: a question about it, sent by one tap. */
    pointSuggestion: String? = null,
    onPointSuggestion: () -> Unit = {},
    /** The bot asked a question: closing the bar reads "Not now", so it is never taken for an answer. */
    replyAsks: Boolean = false,
) {
    val card = state.card
    if (card is DockCard.HandOff) {
        HandoffBar(
            card = card,
            availableSize = handoffSize,
            onMove = onMoveHandoff,
            onDone = { onCardResult(card.id, OverlayUserGate.HAND_OFF_DONE) },
            onStop = onStop,
        )
        return
    }

    var wantKeyboard by remember { mutableStateOf(false) }
    // They asked to type: the field takes the keyboard by itself instead of waiting for one more tap.
    var typeNow by remember { mutableStateOf(false) }
    var sendRefused by remember(draft.text) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(wantKeyboard) {
        if (wantKeyboard) {
            delay(120) // the window must become focusable before the IME can attach
            keyboard?.show()
            wantKeyboard = false
        }
    }

    // The overlay asks for this before gestures and system keys so they reach the app, not the dock.
    LaunchedEffect(focusClears) {
        if (focusClears > 0) focusManager.clearFocus()
    }

    // Back or IME dismissal leaves the text field focused; drop focus so the dock gives the window focus back.
    val imeVisible = WindowInsets.isImeVisible
    var imeWasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeWasVisible && !imeVisible) focusManager.clearFocus()
        imeWasVisible = imeVisible
    }

    // Text typed while a question card is open answers that card (with its id); otherwise it steers.
    fun send() {
        if (draft.text.isBlank()) return
        if (!onSubmit(state.card)) {
            sendRefused = true
            return
        }
        sendRefused = false
        focusManager.clearFocus()
        // Sent: fold back to the small pill, so the app underneath is in view again.
        if (state.card == null) onCollapse(true)
    }

    if (afterRun && card == null) {
        if (replyOpen && replyFolded) {
            // Folded out of the way of the app's buttons; a tap brings the bar back, a drag moves it.
            FoldedReply(onOpen = onUnfoldReply, onDrag = onIslandDrag)
        } else if (replyOpen) {
            ReplyBar(
                asks = replyAsks,
                suggestion = pointSuggestion,
                onSuggestion = {
                    onPointSuggestion()
                    focusManager.clearFocus()
                    keyboard?.hide()
                },
                draft = draft,
                onText = onDraftChange,
                onSend = {
                    if (draft.text.isNotBlank() && onReply()) {
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }
                },
                onClose = {
                    focusManager.clearFocus()
                    onCloseReply()
                },
                onFocus = { focused ->
                    onInputFocus(focused)
                    if (focused) wantKeyboard = true
                },
            )
        }
        return
    }

    // A question or an approval: the cursor asks it in its pill; here are only the answers, floating.
    var typing by remember(card?.id) { mutableStateOf(false) }
    if ((card is DockCard.Confirm || card is DockCard.Ask) && !typing && !sendRefused) {
        AnswerSheet(card, onResult = { onCardResult(card.id, it) }, onType = { typing = true; typeNow = true }, onStop = onStop)
        return
    }

    if (compactDock(collapsed, card, sendRefused)) {
        RunControls(state, onType = { typeNow = true; onCollapse(false) }, onStop = onStop, onDrag = onIslandDrag)
        return
    }

    val c = pu
    val border = when (card) {
        is DockCard.Confirm -> card.category.look(c).border
        else -> c.line
    }
    val shape = RoundedCornerShape(30.dp)

    Box(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(start = 10.dp, end = 10.dp, bottom = 14.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .shadow(16.dp, shape, ambientColor = Color(0x330A1540), spotColor = Color(0x330A1540))
                .clip(shape)
                .background(if (card == null) c.surface.copy(alpha = 0.96f) else c.surface)
                .border(1.dp, border, shape)
                .padding(
                    start = if (card == null) 12.dp else 16.dp,
                    end = if (card == null) 12.dp else 16.dp,
                    top = if (card == null) 14.dp else 16.dp,
                    bottom = if (card == null) 10.dp else 16.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(if (card == null) 10.dp else 12.dp),
        ) {
            val input: @Composable (String, Boolean) -> Unit = { placeholder, stopInPill ->
                InputPill(
                    draft = draft,
                    onText = onDraftChange,
                    placeholder = placeholder,
                    stopInPill = stopInPill,
                    focusNow = typeNow,
                    onSend = { send() },
                    onStop = onStop,
                    onVoice = onVoice,
                    onFocus = { focused ->
                        onInputFocus(focused)
                        if (focused) {
                            wantKeyboard = true
                            typeNow = false
                        }
                    },
                )
            }
            if (card == null) {
                StatusHeader(state.phase, onStop, onCollapse = { onCollapse(true) })
                LogLines(state)
                input(tr("Add instruction…", "지시 추가…"), false)
            } else {
                CardBody(card) { result -> onCardResult(card.id, result) }
                if (card is DockCard.Ask) input(tr("Or type your answer", "직접 답을 써도 돼요"), true)
                else input(tr("What should be different?", "어떻게 바꿀까요?"), true)
            }
            if (sendRefused) {
                Text(
                    tr("Still here. Send again when the task finishes", "입력창에 남아 있어요. 작업이 끝나면 다시 보내 주세요"),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 13.sp, color = c.textSub,
                )
            }
        }
    }
}

/**
 * After the run, while the cursor's card asks the bot's follow-up question: a small dark bar at the bottom to answer
 * it ("Reply…", send) or dismiss it (✕). The rest of the screen stays the app's.
 */
@Composable
private fun ReplyBar(
    asks: Boolean = false,
    suggestion: String? = null,
    onSuggestion: () -> Unit = {},
    draft: TextFieldValue,
    onText: (TextFieldValue) -> Unit,
    onSend: () -> Unit,
    onClose: () -> Unit,
    onFocus: (Boolean) -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    // Rises into place once, like the card: a spring with a fade.
    val rise = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, Motion.Card) }
    val ready = draft.text.isNotBlank()
    Box(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
            .graphicsLayer {
                val r = rise.value
                translationY = (1f - r) * 40.dp.toPx()
                alpha = r.coerceIn(0f, 1f)
                val s = 0.96f + 0.04f * r
                scaleX = s
                scaleY = s
            },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .height(52.dp)
                .glass(shape)
                .clip(shape)
                .padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (draft.text.isEmpty() && suggestion == null) {
                    Text(tr("Reply…", "답장…"), color = Color(0x99FFFFFF), fontSize = 15.sp, fontFamily = AppFont, maxLines = 1)
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { onFocus(it.isFocused) }
                        .semantics { contentDescription = tr("Reply", "답장") },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = AppFont, fontSize = 15.sp, color = Color.White),
                    cursorBrush = SolidColor(Color(0xFF8DB6FF)),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                )
                // Where the person dragged the cursor: the question about it, one tap away (typing hides it).
                androidx.compose.animation.AnimatedVisibility(
                    visible = suggestion != null && draft.text.isEmpty(),
                    enter = fadeIn(tween(180)) + androidx.compose.animation.scaleIn(initialScale = 0.9f),
                    exit = fadeOut(tween(140)),
                ) {
                    val shown = remember { mutableStateOf("") }
                    suggestion?.let { shown.value = it }
                    Row(
                        Modifier
                            .padding(end = 4.dp)
                            .height(36.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0x332C6BF2))
                            .border(1.dp, Color(0x802C6BF2), RoundedCornerShape(18.dp))
                            .clickable(role = Role.Button, onClick = onSuggestion)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(shown.value, color = Color.White, fontSize = 14.sp, fontFamily = AppFont, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            // One button in one place: OK closes the card while the box is empty ("Not now" when the bot asked
            // something, so it never reads as a yes); once something is typed it is the blue send. Nothing else
            // closes the card.
            Crossfade(ready, animationSpec = tween(160), label = "replyAction") { typed ->
                if (typed) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF2C6BF2))
                            .clickable(role = Role.Button, onClick = onSend)
                            .semantics { contentDescription = tr("Send", "보내기") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(PuIcons.Send, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                } else {
                    Box(
                        Modifier
                            .height(40.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0x33FFFFFF))
                            .clickable(role = Role.Button, onClick = onClose)
                            .padding(horizontal = 18.dp)
                            .semantics { contentDescription = if (asks) tr("Not now, close", "나중에, 닫기") else tr("OK, close", "확인, 닫기") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (asks) tr("Not now", "나중에") else tr("OK", "확인"),
                            color = Color.White, fontSize = 15.sp, fontFamily = AppFont, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/**
 * After the run, the reply bar folded away because the user went on using the app: a small round button where it
 * covers none of the app's buttons. Tap to reply again; drag to move it.
 */
@Composable
private fun FoldedReply(onOpen: () -> Unit, onDrag: (Boolean, Float, Float) -> Unit) {
    val pop = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, Motion.Card) }
    Box(
        Modifier
            .glassRoom()
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .size(48.dp)
            .glass(CircleShape)
            .clip(CircleShape)
            .tapOrDrag(onOpen, onDrag)
            .semantics { contentDescription = tr("Reply. Drag to move", "답장. 끌어서 옮기기") },
        contentAlignment = Alignment.Center,
    ) {
        Icon(PuIcons.Bubble, null, tint = Color(0xFF8DB6FF), modifier = Modifier.size(22.dp))
    }
}

/**
 * The touch area over the agent's cursor after a run: the person picks the cursor up and drags it onto something.
 * [onGrab]: 0 down, 1 move, 2 up, 3 cancel, with raw screen coordinates (the window moves under the finger).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun CursorGrab(onGrab: (Int, Float, Float) -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = tr("Drag me onto something to ask about it", "저를 끌어다 놓고 물어보세요") }
            .pointerInteropFilter { e ->
                val action = when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> 0
                    android.view.MotionEvent.ACTION_MOVE -> 1
                    android.view.MotionEvent.ACTION_UP -> 2
                    android.view.MotionEvent.ACTION_CANCEL -> 3
                    else -> return@pointerInteropFilter false
                }
                onGrab(action, e.rawX, e.rawY)
                true
            },
    )
}

@Composable
private fun StatusHeader(phase: AgentPhase, onStop: () -> Unit, onCollapse: () -> Unit) {
    val c = pu
    val live = phase == AgentPhase.THINKING || phase == AgentPhase.ACTING
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        StatusDot(live)
        Spacer(Modifier.width(10.dp))
        Text(
            phaseLabel(phase),
            Modifier.weight(1f),
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            color = c.text,
        )
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .clickable(role = Role.Button, onClickLabel = tr("Fold the panel", "패널 접기"), onClick = onCollapse)
                .semantics { contentDescription = tr("Fold the panel", "패널 접기") },
            contentAlignment = Alignment.Center,
        ) {
            Icon(PuIcons.ChevronDown, null, tint = c.textSub, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(4.dp))
        StopButton(onStop, height = 44.dp)
    }
}

/** A 9dp dot in the text colour with a soft blue halo that breathes while the agent works. */
@Composable
private fun StatusDot(live: Boolean) {
    val halo: State<Float> = if (live) {
        rememberInfiniteTransition(label = "dot").animateFloat(0.10f, 0.26f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "halo")
    } else {
        remember { mutableFloatStateOf(0.16f) }
    }
    val ink = pu.text
    Canvas(Modifier.size(19.dp)) {
        drawCircle(Halo.copy(alpha = halo.value))
        drawCircle(ink, radius = 4.5.dp.toPx())
    }
}

@Composable
private fun LogLines(state: AgentUiState) {
    val c = pu
    val lines = state.lines.takeLast(1)
    if (lines.isEmpty()) return
    Column(Modifier.padding(horizontal = 4.dp)) {
        lines.forEachIndexed { i, line ->
            Text(
                line,
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
                color = if (i == lines.lastIndex) c.text else c.textSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun InputPill(
    draft: TextFieldValue,
    onText: (TextFieldValue) -> Unit,
    placeholder: String,
    stopInPill: Boolean,
    focusNow: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onFocus: (Boolean) -> Unit,
    onVoice: () -> Unit,
) {
    val c = pu
    val text = draft.text
    val focus = remember { FocusRequester() }
    LaunchedEffect(focusNow) { if (focusNow) focus.requestFocus() }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(c.sunken)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp, top = 9.dp, bottom = 9.dp)) {
            if (text.isEmpty()) Text(placeholder, fontSize = 15.sp, color = c.textSub, maxLines = 1)
            BasicTextField(
                value = draft,
                onValueChange = onText,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .onFocusChanged { onFocus(it.isFocused) }
                    .semantics { contentDescription = placeholder },
                singleLine = true,
                textStyle = TextStyle(fontFamily = AppFont, fontSize = 15.sp, color = c.text),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
            )
        }
        IconBtn(PuIcons.Mic, tr("Voice input", "음성 입력"), onClick = onVoice, tint = c.textSub, modifier = Modifier.size(48.dp))
        if (stopInPill && text.isBlank()) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(c.dangerSoft)
                    .clickable(role = Role.Button, onClick = onStop)
                    .semantics { contentDescription = tr("Stop", "중단") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(PuIcons.Stop, null, tint = c.danger, modifier = Modifier.size(18.dp))
            }
        } else {
            SendCircle(onSend, enabled = text.isNotBlank(), size = 40.dp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.CardBody(card: DockCard, onResult: (String) -> Unit) {
    val c = pu
    when (card) {
        is DockCard.Confirm -> {
            val look = card.category.look(c)
            val copy = confirmCopy(card.category, card.summary)
            card.alarm?.let { ticket ->
                com.phoneuse.voice.AlarmVoiceEffect(ticket, copy, overlay = true) { yes ->
                    onResult(if (yes) OverlayUserGate.CONFIRM_YES else OverlayUserGate.CONFIRM_NO)
                }
            }
            CardHeader(look.icon, look.fg, look.soft, copy.kicker, copy.question)
            ConfirmDetails(copy)
            copy.note?.let { Text(it, fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub) }
            ButtonPair {
                PuButton(tr("Not now", "안 할래요"), { onResult(OverlayUserGate.CONFIRM_NO) }, Modifier.weight(1f), ButtonKind.OUTLINE)
                PuButton(
                    copy.allowLabel,
                    { onResult(OverlayUserGate.CONFIRM_YES) },
                    Modifier.weight(1f),
                    if (look.danger) ButtonKind.DANGER else ButtonKind.PRIMARY,
                )
            }
        }
        is DockCard.Ask -> {
            CardHeader(PuIcons.Question, c.accentText, c.accentSoft, null, card.question)
            OptionButtons(card.options, onResult)
        }
        is DockCard.HandOff -> Unit // Uses the compact handoff bar in place of the dock.
    }
}
