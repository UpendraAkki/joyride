package com.phoneuse.ui.setup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.app.AppGraph
import com.phoneuse.app.KeySetup
import com.phoneuse.app.SettingsStore
import com.phoneuse.i18n.tr
import com.phoneuse.stats.Fact
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Step
import com.phoneuse.stats.Via
import com.phoneuse.stats.Why
import com.phoneuse.ui.paywall.SkipKeyButton
import com.phoneuse.ui.theme.BigButton
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.EyeCursor
import com.phoneuse.ui.theme.EyeMood
import com.phoneuse.ui.theme.MonoStyle
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.AppFont
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.TextLink
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private const val AI_STUDIO_KEYS = "https://aistudio.google.com/apikey"

/** How long "saved" is shown before going on. */
private const val SAVED_SHOWN_MS = 2_200L

private const val TYPING_MS = 850

/** The person goes to copy the key; coming back with it copied is enough, it is then read without another tap. */
private fun openAiStudio(context: Context) {
    Stats.count(Step.KEY_STUDIO_OPENED)
    KeySetup.readOnReturn()
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AI_STUDIO_KEYS)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** What the page is about; its words and buttons glide only when this changes. */
private enum class KeyPage { OFFER, OWN, WORKING, CHECKING, SAVED, AGAIN }

/**
 * Getting the person's own free Gemini key, for the first run's page and the sheet over the app: the bot opens AI
 * Studio and walks there, the person signs in and taps Copy, and the bot puts the key into the box and saves it, in
 * plain sight. [onSaved] runs once the saved key was shown for a moment. [frame] places the words and the buttons.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeySteps(
    settings: SettingsStore,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
    onLater: (() -> Unit)? = null,
    onOtherAi: (() -> Unit)? = null,
    /** Where this is, for the counting. */
    via: Via = Via.SHEET,
    frame: StepFrame = { words, buttons -> Stacked(modifier, words, buttons) },
) {
    val c = pu
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by KeySetup.state.collectAsState()
    var own by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var starting by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val saved by rememberUpdatedState(onSaved)

    val page = when (state.phase) {
        KeySetup.Phase.IDLE -> if (own) KeyPage.OWN else KeyPage.OFFER
        KeySetup.Phase.RUNNING -> KeyPage.WORKING
        KeySetup.Phase.CHECKING -> KeyPage.CHECKING
        KeySetup.Phase.DONE -> KeyPage.SAVED
        // Their own key, typed or pasted here: back to the box with it, to put it right.
        KeySetup.Phase.NEED_PASTE, KeySetup.Phase.FAILED -> if (own) KeyPage.OWN else KeyPage.AGAIN
    }
    // Android lets only the window in front read what was copied: here that is the app's, or the sheet's own.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused, state.phase) {
        if (!focused) return@LaunchedEffect
        if (KeySetup.awaitingClipboard) {
            KeySetup.takeFromClipboard(context, settings)
        } else if (page == KeyPage.AGAIN && KeySetup.copiedSince(context)) {
            // They found their own way there and back.
            KeySetup.paste(context, settings)
        }
    }
    LaunchedEffect(Unit) { if (page == KeyPage.OFFER) Stats.count(Step.KEY_OFFERED, Fact.via(via)) }
    LaunchedEffect(page) {
        if (page != KeyPage.SAVED) return@LaunchedEffect
        draft = ""
        delay(SAVED_SHOWN_MS)
        KeySetup.dismiss()
        saved()
    }
    fun start() {
        problem = null
        ControlGate.whenOn {
            starting = true
            scope.launch {
                problem = KeySetup.start(context, settings)
                if (problem != null) Stats.count(Step.KEY_FAILED, Fact.why(Why.NOT_STARTED))
                starting = false
            }
        }
    }

    fun later() {
        Stats.count(Step.KEY_LATER, Fact.via(via))
        onLater?.invoke()
    }

    frame(
        {
            Swap(page, "keyWords") { shown ->
                val (title, line) = words(shown, state.message)
                Headline(title)
                Sub(line)
            }
            Spacer(Modifier.height(22.dp))
            KeyBox(
                preview = state.preview, page = page, draft = draft,
                onDraft = { draft = it.trim() }, onDone = { if (draft.isNotBlank()) KeySetup.takeTyped(draft, settings) },
            )
            Spacer(Modifier.height(18.dp))
            AnimatedVisibility(
                page != KeyPage.OWN,
                enter = expandVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeIn(Motion.fade()),
                exit = shrinkVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeOut(Motion.fadeOut()),
            ) {
                // Which of the three is going on now (3: all done).
                val at = when (page) {
                    KeyPage.OFFER, KeyPage.OWN -> -1
                    KeyPage.WORKING -> 0
                    KeyPage.AGAIN -> 1
                    KeyPage.CHECKING -> 2
                    KeyPage.SAVED -> 3
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    StepLine(1, tr("I open Google's page", "제가 Google 페이지를 열어요"), at)
                    StepLine(2, tr("You sign in to Google and tap Copy", "Google에 로그인하고 복사를 눌러 주세요"), at)
                    StepLine(3, tr("I bring it back here and save it", "제가 여기로 가져와 저장해요"), at)
                }
            }
            AnimatedVisibility(
                page == KeyPage.OFFER,
                enter = expandVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeIn(Motion.fade()),
                exit = shrinkVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeOut(Motion.fadeOut()),
            ) {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        tr(
                            "For people 18 and older. What's sent on Google's free tier may be read there and used to improve its products.",
                            "만 18세 이상만 쓸 수 있어요. 무료 등급으로 보낸 내용은 Google에서 읽거나 제품 개선에 쓸 수 있어요.",
                        ),
                        Modifier.padding(horizontal = 12.dp),
                        fontSize = 12.5.sp, lineHeight = 17.sp, color = c.textSub, textAlign = TextAlign.Center,
                    )
                    if (onOtherAi != null) TextLink(tr("Use ChatGPT, Claude or another AI", "ChatGPT, Claude 등 다른 AI 쓰기"), onOtherAi, color = c.accentText)
                }
            }
        },
        {
            problem?.let {
                Text(
                    it, Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 14.sp, lineHeight = 20.sp, color = c.danger, textAlign = TextAlign.Center,
                )
            }
            Swap(page, "keyButtons") { shown ->
                when (shown) {
                    KeyPage.OFFER -> {
                        BigButton(tr("Get my free key", "내 무료 키 받기"), ::start, loading = starting)
                        // Not without our server, or without control: the way they can go alone.
                        if (problem != null) TextLink(tr("Open AI Studio myself", "직접 AI Studio 열기"), { openAiStudio(context) }, color = c.accentText)
                        SkipKeyButton(Modifier.padding(top = 10.dp))
                        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.Center) {
                            TextLink(tr("I have a key", "키가 있어요"), {
                                Stats.count(Step.KEY_OWN, Fact.via(via))
                                own = true
                            })
                            if (onLater != null) TextLink(tr("Maybe later", "나중에 할게요"), ::later)
                        }
                    }
                    KeyPage.OWN -> {
                        // One button: it pastes while the box is empty, and saves what is in it.
                        BigButton(
                            if (draft.isBlank()) tr("Paste my key", "내 키 붙여넣기") else tr("Save my key", "내 키 저장"),
                            { if (draft.isBlank()) KeySetup.paste(context, settings) else KeySetup.takeTyped(draft, settings) },
                        )
                        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.Center) {
                            TextLink(tr("Get one for me instead", "대신 받아 주세요"), {
                                own = false
                                scope.launch { KeySetup.startOver(settings) }
                            })
                            TextLink(tr("Open AI Studio", "AI Studio 열기"), { openAiStudio(context) })
                        }
                    }
                    KeyPage.WORKING ->
                        PuButton(tr("Stop", "중단"), { KeySetup.stop() }, Modifier.fillMaxWidth(), kind = ButtonKind.OUTLINE, height = 54.dp, radius = 27.dp, fontSize = 16)
                    KeyPage.CHECKING, KeyPage.SAVED -> Unit
                    KeyPage.AGAIN -> {
                        BigButton(tr("Open AI Studio", "AI Studio 열기"), { openAiStudio(context) })
                        FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.Center) {
                            TextLink(tr("I copied it: paste", "복사했어요: 붙여넣기"), { KeySetup.paste(context, settings) }, color = c.accentText)
                            if (onLater != null) TextLink(tr("Maybe later", "나중에 할게요"), { scope.launch { KeySetup.dismiss() }; later() })
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun words(page: KeyPage, message: String?): Pair<String, String> = when (page) {
    KeyPage.OFFER -> tr("Keep me going, free", "무료로 계속 쓰세요") to tr(
        "Google lets everyone use its AI for free, with a fresh amount every day. You sign in to Google once, and I do the rest.",
        "Google은 누구나 매일 새로 채워지는 만큼 AI를 무료로 쓰게 해 줘요. Google에 한 번 로그인하면 나머지는 제가 해요.",
    )
    KeyPage.OWN -> tr("Put your key here", "키를 여기에 넣어 주세요") to (message ?: tr(
        "Any Gemini key from Google AI Studio works. It stays on this phone, encrypted.",
        "Google AI Studio의 Gemini 키면 돼요. 암호화해서 이 폰에만 저장해요.",
    ))
    KeyPage.WORKING -> tr("I'm on it", "받으러 가는 중") to workingLine()
    KeyPage.CHECKING -> tr("Got it, saving it now", "받았어요, 저장할게요") to tr("I'm checking with Google that it works.", "잘 되는지 Google에 확인하고 있어요.")
    KeyPage.SAVED -> tr("Saved. It's all yours", "저장했어요. 이제 내 키예요") to tr("From now on I run on your own key.", "이제부터 내 키로 움직여요.")
    KeyPage.AGAIN -> tr("Nearly there", "거의 다 왔어요") to message.orEmpty()
}

/** What the bot is doing in the browser right now, for someone who comes back to look. */
@Composable
private fun workingLine(): String {
    val steps by AppGraph.runner.liveSteps.collectAsState()
    return steps.lastOrNull()?.text ?: tr("Opening Google AI Studio…", "Google AI Studio를 여는 중…")
}

/** Where the key goes: empty, typed by the bot letter by letter, checked, and ticked; or a field to type it in. */
@Composable
private fun KeyBox(preview: String?, page: KeyPage, draft: String, onDraft: (String) -> Unit, onDone: () -> Unit) {
    val c = pu
    val shape = RoundedCornerShape(22.dp)
    val edge by animateColorAsState(
        when (page) {
            KeyPage.SAVED -> c.success
            KeyPage.AGAIN -> c.moneyBorder
            KeyPage.OFFER -> c.inputBorder
            else -> c.accent
        },
        tween(260), label = "keyEdge",
    )
    // Not found, or refused: a short shake of the head.
    val shake = remember { Animatable(1f) }
    LaunchedEffect(page) {
        if (page != KeyPage.AGAIN) return@LaunchedEffect
        shake.snapTo(0f)
        shake.animateTo(1f, tween(460, easing = LinearEasing))
    }
    val typed = remember(preview) { Animatable(0f) }
    LaunchedEffect(preview) { if (preview != null) typed.animateTo(preview.length.toFloat(), tween(TYPING_MS, easing = LinearEasing)) }
    val letters by remember(preview) { derivedStateOf { typed.value.toInt() } }

    Box(Modifier.fillMaxWidth().height(86.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .graphicsLayer {
                    val p = shake.value
                    translationX = sin(p * 3 * 2 * PI).toFloat() * (1f - p) * 9.dp.toPx()
                }
                .clip(shape)
                .background(c.surface)
                .border(if (page == KeyPage.OFFER) 1.dp else 2.dp, edge, shape)
                .padding(start = 18.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                val hint = tr("Your key goes here", "키가 들어갈 자리예요")
                when {
                    page == KeyPage.OWN -> {
                        val focus = remember { FocusRequester() }
                        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                        if (draft.isEmpty()) Text(hint, fontSize = 16.sp, color = c.textSub, maxLines = 1)
                        BasicTextField(
                            value = draft,
                            onValueChange = onDraft,
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = AppFont, color = c.text, fontSize = 16.sp),
                            cursorBrush = SolidColor(c.accent),
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { onDone() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = tr("Gemini API key", "Gemini API 키") },
                        )
                    }
                    preview != null -> Text(preview.take(letters), style = MonoStyle, fontSize = 16.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Clip)
                    else -> Text(hint, fontSize = 16.sp, color = c.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            AnimatedContent(
                page,
                transitionSpec = { (fadeIn(Motion.fade()) + scaleIn(Motion.Card, 0.4f)) togetherWith (fadeOut(Motion.fadeOut()) + scaleOut(Motion.Page, 0.4f)) },
                contentAlignment = Alignment.Center,
                label = "keySign",
            ) { shown ->
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    when (shown) {
                        KeyPage.CHECKING -> CircularProgressIndicator(Modifier.size(22.dp), color = c.accent, strokeWidth = 2.5.dp)
                        KeyPage.SAVED -> Box(
                            Modifier.size(32.dp).clip(CircleShape).background(c.success).semantics { contentDescription = tr("Saved", "저장됨") },
                            contentAlignment = Alignment.Center,
                        ) { Icon(PuIcons.Check, null, tint = c.surface, modifier = Modifier.size(20.dp)) }
                        KeyPage.OWN -> Unit
                        else -> Icon(PuIcons.Lock, null, tint = c.textSub, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        // The bot itself brings the key: it glides in, types, and is pleased when Google says yes.
        AnimatedVisibility(
            preview != null,
            Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = 36.dp),
            enter = slideInHorizontally(Motion.card(IntOffset.VisibilityThreshold)) { it * 2 } + fadeIn(Motion.fade()),
            exit = fadeOut(Motion.fadeOut()),
        ) {
            EyeCursor(if (page == KeyPage.SAVED) EyeMood.HAPPY else EyeMood.FOCUS, Modifier.size(58.dp), glow = c.dark)
        }
    }
}

/** One of the three steps; [at] is the one going on now. A finished one turns into a tick. */
@Composable
private fun StepLine(n: Int, text: String, at: Int) {
    val c = pu
    val done = at >= n
    val now = at == n - 1
    val fill by animateColorAsState(if (done) c.success else if (now) c.accent else c.sunken, tween(260), label = "stepFill")
    val ink by animateColorAsState(if (at == -1 || now) c.text else c.textSub, tween(260), label = "stepInk")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
            AnimatedContent(
                done,
                transitionSpec = { (fadeIn(Motion.fade()) + scaleIn(Motion.Card, 0.3f)) togetherWith fadeOut(Motion.fadeOut()) },
                contentAlignment = Alignment.Center,
                label = "stepSign",
            ) { ticked ->
                if (ticked) {
                    Icon(PuIcons.Check, tr("Done", "완료"), tint = c.surface, modifier = Modifier.size(18.dp))
                } else {
                    Text("$n", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (now) c.surface else c.text2)
                }
            }
        }
        Spacer(Modifier.width(13.dp))
        Text(text, Modifier.weight(1f), fontSize = 15.5.sp, lineHeight = 21.sp, fontWeight = if (now) FontWeight.SemiBold else FontWeight.Normal, color = ink)
    }
}

/**
 * The same steps as a sheet over any screen: opened by "Get my free key" anywhere in the app, and again when the key is
 * on its way back. The first run shows them on its own page instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeySheet() {
    val state by KeySetup.state.collectAsState()
    val asked by KeySetup.asked.collectAsState()
    val inline by KeySetup.inline.collectAsState()
    val scope = rememberCoroutineScope()
    val open = !inline && (asked || (state.phase != KeySetup.Phase.IDLE && state.phase != KeySetup.Phase.RUNNING))
    if (!open) return
    // The page under it lets go of the keyboard first: a sheet that opens while the keyboard is still closing is laid
    // out as if it were up, and was seen to close by itself at the next tap.
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) {
        focus.clearFocus()
        keyboard?.hide()
    }
    // A window of its own starts with the phone's text size, not with the one set in the app.
    val textSize = LocalDensity.current
    ModalBottomSheet(
        onDismissRequest = { scope.launch { KeySetup.dismiss() } },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = pu.bg,
        scrimColor = pu.scrim,
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(pu.inputBorder))
        },
    ) {
        CompositionLocalProvider(LocalDensity provides textSize) {
            KeySteps(
                AppGraph.settings, onSaved = {},
                Modifier.verticalScroll(rememberScrollState()).imePadding().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 28.dp),
                onLater = { scope.launch { KeySetup.dismiss() } },
            )
        }
    }
}

/** "Get my free key", beside a key field: opens [KeySheet]. */
@Composable
fun KeySetupButton(modifier: Modifier = Modifier) {
    val state by KeySetup.state.collectAsState()
    val busy = state.phase == KeySetup.Phase.RUNNING || state.phase == KeySetup.Phase.CHECKING
    BigButton(tr("Get my free key", "내 무료 키 받기"), { KeySetup.ask() }, modifier, loading = busy)
}
