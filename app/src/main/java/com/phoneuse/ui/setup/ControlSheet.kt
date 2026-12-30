package com.phoneuse.ui.setup

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.phoneuse.app.AppGraph
import com.phoneuse.i18n.tr
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.stats.Fact
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Step
import com.phoneuse.stats.Via
import com.phoneuse.ui.MainActivity
import com.phoneuse.ui.theme.BigButton
import com.phoneuse.ui.theme.DisplayStyle
import com.phoneuse.ui.theme.UnderStyle
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.TextLink
import com.phoneuse.ui.theme.pane
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What needs control (the Accessibility service) goes through here: [whenOn] does it at once when control is on, and
 * otherwise asks for control first ([ControlSheet]) and does it as soon as the switch is flipped, without another tap.
 */
object ControlGate {
    /** Something waiting for control. */
    class Wish(val then: () -> Unit)

    /** The first run asks on a page of its own ([SetupScreen]), so the sheet stays away while it is up. */
    val inline = MutableStateFlow(false)

    private val _wish = MutableStateFlow<Wish?>(null)
    val wish: StateFlow<Wish?> = _wish.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var comeBack: Job? = null

    fun whenOn(then: () -> Unit) {
        if (PhoneUseAccessibilityService.connected.value) then() else _wish.value = Wish(then)
    }

    fun dismiss() {
        _wish.value = null
    }

    /**
     * Opens Android's Accessibility settings, and brings the app back by itself once control is on: the person never
     * has to find the way back.
     */
    fun openSettings(context: Context) {
        val app = context.applicationContext
        openAccessibilitySettings(context)
        comeBack?.cancel()
        comeBack = scope.launch {
            withTimeoutOrNull(COME_BACK_MS) { PhoneUseAccessibilityService.connected.first { it } } ?: return@launch
            // A moment to see the switch turn on.
            delay(350)
            if (!AppGraph.uiVisible.value) runCatching { MainActivity.front(PhoneUseAccessibilityService.instance ?: app) }
        }
    }

    private const val COME_BACK_MS = 5 * 60_000L
}

/** Opens Android's Accessibility settings, where the user turns this app's control on. */
fun openAccessibilitySettings(context: Context) {
    // Android scrolls to this app's row and flashes it where it knows these extras; elsewhere they do nothing.
    val row = ComponentName(context, PhoneUseAccessibilityService::class.java).flattenToString()
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra(ROW_KEY, row)
        .putExtra(":settings:show_fragment_args", Bundle().apply { putString(ROW_KEY, row) })
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

private const val ROW_KEY = ":settings:fragment_args_key"

/** This app's page in Android's settings, where "Allow restricted settings" is. */
private fun openAppInfo(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/**
 * Whether the app was installed from a file (a download, not a store). Android 13 and up then blocks its Accessibility
 * switch until the person allows it on the app's info page, so the way through is shown without being asked for.
 */
private fun installedFromFile(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
    val source = runCatching { context.packageManager.getInstallSourceInfo(context.packageName).packageSource }.getOrNull() ?: return false
    return source == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE || source == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE
}

/** Asks for control when something needs it ([ControlGate]), over any screen of the app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlSheet() {
    val wish by ControlGate.wish.collectAsState()
    val inline by ControlGate.inline.collectAsState()
    val current = wish?.takeUnless { inline } ?: return
    val connected by PhoneUseAccessibilityService.connected.collectAsState()
    LaunchedEffect(current, connected) {
        if (!connected) return@LaunchedEffect
        delay(DONE_SHOWN_MS)
        ControlGate.dismiss()
        runCatching { current.then() }
    }
    // A window of its own starts with the phone's text size, not with the one set in the app.
    val textSize = LocalDensity.current
    ModalBottomSheet(
        onDismissRequest = ControlGate::dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = pu.surface,
        scrimColor = pu.scrim,
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(pu.inputBorder))
        },
    ) {
        CompositionLocalProvider(LocalDensity provides textSize) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 28.dp),
            ) {
                ControlSteps(connected, onLater = ControlGate::dismiss)
            }
        }
    }
}

/** How long "control is on" stays before going on with what was asked. */
private const val DONE_SHOWN_MS = 1_100L

/**
 * Where a step's words and buttons go. A sheet stacks them ([Stacked]); a page of the first run keeps the buttons at the
 * bottom, always in reach, while the words scroll above them.
 */
internal typealias StepFrame = @Composable (words: @Composable ColumnScope.() -> Unit, buttons: @Composable ColumnScope.() -> Unit) -> Unit

/** Words, then buttons, in one column. */
@Composable
internal fun Stacked(modifier: Modifier, words: @Composable ColumnScope.() -> Unit, buttons: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        words()
        Spacer(Modifier.height(20.dp))
        buttons()
    }
}

/** A part of a step that becomes the next: it fades over while its height glides along. */
@Composable
internal fun <T> Swap(state: T, label: String, content: @Composable ColumnScope.(T) -> Unit) {
    AnimatedContent(
        state,
        Modifier.fillMaxWidth(),
        transitionSpec = {
            (fadeIn(Motion.fade()) togetherWith fadeOut(Motion.fadeOut())) using
                SizeTransform(clip = false) { _, _ -> Motion.card(IntSize.VisibilityThreshold) }
        },
        contentAlignment = Alignment.TopCenter,
        label = label,
    ) { shown ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { content(shown) }
    }
}

/** Where asking for control stands: asked, gone to Android's settings and back without it, held up there by Android. */
internal enum class ControlPhase { ASK, TRIED, BLOCKED, FREED, DONE }

/**
 * Turning control on, for the sheet and the first run's page: Android's own steps drawn, what control is used for
 * (Google Play's prominent disclosure, with a clear yes), and the way to the switch. An app from a file is let through
 * by Android in two goes: only once it has refused is the extra step shown. [top] stands over the title.
 */
@Composable
internal fun ControlSteps(
    connected: Boolean,
    modifier: Modifier = Modifier,
    onLater: (() -> Unit)? = null,
    /** Where this is, for the counting. */
    via: Via = Via.SHEET,
    seconds: (() -> Float)? = null,
    cursor: () -> Boolean = { true },
    clipHeight: Dp = 330.dp,
    /** On a small phone: fewer words, so that the drawn steps are seen whole. */
    compact: Boolean = false,
    /** Whether the button stays in sight while the words scroll: then what is agreed to is said in short right over it. */
    brief: Boolean = false,
    window: Modifier = Modifier,
    top: @Composable ColumnScope.() -> Unit = {},
    frame: StepFrame = { words, buttons -> Stacked(modifier, words, buttons) },
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { if (!connected) Stats.count(Step.CONTROL_ASKED, Fact.via(via)) }
    var asked by rememberSaveable { mutableStateOf(ControlPhase.ASK) }
    // Whether they are away in Android's settings now, on the way to the switch or to the app's own page.
    var away by rememberSaveable { mutableStateOf(false) }
    val fromFile = remember { installedFromFile(context) }
    val phase = if (connected) ControlPhase.DONE else asked
    fun open() {
        Stats.count(if (asked == ControlPhase.ASK) Step.CONTROL_AGREED else Step.CONTROL_REOPENED, Fact.via(via))
        away = true
        ControlGate.openSettings(context)
    }
    fun blocked() {
        asked = ControlPhase.BLOCKED
        Stats.count(Step.CONTROL_HELP, Fact.via(via))
    }
    // Back from Android with the switch still off. An app from a file was most likely refused there, so the way past
    // that comes by itself instead of waiting to be found.
    val owner = remember(context) { lifecycleOf(context) }
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME || !away || PhoneUseAccessibilityService.connected.value) return@LifecycleEventObserver
            away = false
            when (asked) {
                ControlPhase.ASK, ControlPhase.TRIED -> if (fromFile) blocked() else asked = ControlPhase.TRIED
                ControlPhase.BLOCKED -> asked = ControlPhase.FREED
                else -> Unit
            }
        }
        owner?.lifecycle?.addObserver(watch)
        onDispose { owner?.lifecycle?.removeObserver(watch) }
    }
    val still = rememberStill()
    val steps = if (phase == ControlPhase.BLOCKED) Steps.ALLOW else Steps.SWITCH
    val clip = rememberSettingsSteps(steps)
    val clock = seconds?.takeIf { phase == ControlPhase.ASK } ?: rememberSeconds(phase, clip.ends)
    val told = remember { BringIntoViewRequester() }
    frame(
        {
            top()
            Swap(phase, "controlWords") { shown ->
                val (title, line) = controlWords(shown)
                Headline(title, size = if (compact) 30 else 34)
                Sub(if (compact && shown == ControlPhase.ASK) tr("A minute or two, only once.", "1~2분이면 되고, 한 번만 하면 돼요.") else line)
            }
            if (phase != ControlPhase.DONE) {
                Spacer(Modifier.height(if (compact) 14.dp else 20.dp))
                StepsClip(clip, clock, still, { phase != ControlPhase.ASK || cursor() }, clipHeight, window = window)
            }
            if (phase == ControlPhase.ASK) {
                Spacer(Modifier.height(20.dp))
                Disclosure(Modifier.bringIntoViewRequester(told))
            }
        },
        {
            Swap(phase, "controlButtons") { shown ->
                when (shown) {
                    ControlPhase.DONE -> return@Swap
                    ControlPhase.ASK -> {
                        if (brief) InShort(told)
                        BigButton(tr("Agree and open Settings", "동의하고 설정 열기"), ::open)
                    }
                    ControlPhase.TRIED, ControlPhase.FREED -> BigButton(tr("Open Settings", "설정 열기"), ::open)
                    ControlPhase.BLOCKED -> BigButton(tr("Open App info", "앱 정보 열기"), {
                        away = true
                        openAppInfo(context)
                    })
                }
                if (shown == ControlPhase.TRIED) TextLink(tr("Greyed out, or “Restricted setting”?", "회색이거나 ‘제한된 설정’이라고 나오나요?"), ::blocked, Modifier.padding(top = 2.dp), color = pu.text)
                if (onLater != null) {
                    TextLink(
                        tr("Not now", "나중에"),
                        {
                            Stats.count(Step.CONTROL_LATER, Fact.via(via))
                            onLater()
                        },
                        Modifier.padding(top = 2.dp),
                    )
                }
            }
        },
    )
}

private fun controlWords(phase: ControlPhase): Pair<String, String> = when (phase) {
    ControlPhase.ASK -> tr("One switch first", "먼저 스위치 하나만요") to
        tr("Android wants you to turn me on yourself. A minute or two, only once.", "Android에서는 직접 저를 켜 주셔야 해요. 1~2분이면 되고, 한 번만 하면 돼요.")
    ControlPhase.TRIED -> tr("Almost there", "거의 다 됐어요") to tr(
        "Find DoThis bot in the list (it may be under Downloaded or Installed apps), switch it on and tap Allow. I'll bring you right back.",
        "목록에서 DoThis bot을 찾아(다운로드한 앱 또는 설치된 앱 안에 있을 수 있어요) 켜고 허용을 누르세요. 바로 여기로 다시 모셔 올게요.",
    )
    ControlPhase.BLOCKED -> tr("One more yes", "한 번만 더 허용해 주세요") to
        tr("Android asks this once for apps that don't come from a store.", "스토어 밖에서 받은 앱은 Android가 한 번 더 물어봐요.")
    ControlPhase.FREED -> tr("Now the switch", "이제 스위치예요") to tr("Open Settings again and turn me on.", "설정을 다시 열고 저를 켜 주세요.")
    ControlPhase.DONE -> tr("That's it!", "다 됐어요!") to tr("I can tap, type and scroll for you now.", "이제 대신 누르고, 입력하고, 스크롤할 수 있어요.")
}

/** Whether the person turned animations off: what plays by itself is then a few still pictures. */
@Composable
internal fun rememberStill(): Boolean {
    val context = LocalContext.current
    return remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** Seconds since [key] came, counted up to [until]: after that nothing is drawn again. */
@Composable
internal fun rememberSeconds(key: Any?, until: Float): () -> Float {
    val at = remember(key) { mutableFloatStateOf(0f) }
    LaunchedEffect(at, until) {
        var last = withFrameNanos { it }
        while (at.floatValue < until) {
            withFrameNanos {
                at.floatValue += ((it - last) / 1e9f).coerceAtMost(.05f)
                last = it
            }
        }
    }
    return { at.floatValue }
}

/** The activity these steps are shown in, to know when the person comes back to it. */
private fun lifecycleOf(context: Context): androidx.lifecycle.LifecycleOwner? {
    var at: Context? = context
    while (at != null) {
        if (at is androidx.lifecycle.LifecycleOwner) return at
        at = (at as? android.content.ContextWrapper)?.baseContext
    }
    return null
}

@Composable
internal fun Headline(text: String, modifier: Modifier = Modifier, center: Boolean = false, size: Int = 34) {
    Text(text, modifier.fillMaxWidth().semantics { heading() }, style = DisplayStyle, fontSize = size.sp, lineHeight = (size * 1.15f).sp, color = pu.text, textAlign = if (center) TextAlign.Center else TextAlign.Start)
}

@Composable
internal fun Sub(text: String, modifier: Modifier = Modifier, center: Boolean = false) {
    Text(text, modifier.fillMaxWidth().padding(top = 8.dp), style = UnderStyle, fontSize = 17.sp, lineHeight = 24.sp, color = pu.textSub, textAlign = if (center) TextAlign.Center else TextAlign.Start)
}

/** [Disclosure] in two sentences, over the button that agrees to it; a tap goes to the whole of it. */
@Composable
private fun InShort(whole: BringIntoViewRequester) {
    val c = pu
    val scope = rememberCoroutineScope()
    // Its first lines, and room over them for the status bar the page scrolls under.
    val shown = with(LocalDensity.current) { Rect(0f, -72.dp.toPx(), 1f, 240.dp.toPx()) }
    Text(
        buildAnnotatedString {
            append(tr("When you ask, I read your screen and tap for you. What I read goes to the AI you chose.", "부탁하실 때 화면을 읽고 대신 눌러요. 읽은 내용은 선택한 AI로 보내요."))
            append(" ")
            withStyle(SpanStyle(color = c.accentText)) { append(tr("Details", "자세히")) }
        },
        Modifier.clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button) { scope.launch { whole.bringIntoView(shown) } }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        style = UnderStyle, fontSize = 14.sp, lineHeight = 19.sp, color = c.text, textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(6.dp))
}

/** What control is used for: what is read, when, where it goes, and what always waits for the person. */
@Composable
private fun Disclosure(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().pane(RoundedCornerShape(26.dp)).padding(horizontal = 18.dp, vertical = 5.dp)) {
        Told(tr("I read the screen and tap for you", "화면을 읽고 대신 눌러요"), tr("With Android's Accessibility service, I read what's on your screen (text, buttons, a screenshot when needed) and tap, type, scroll and open apps for you.", "Android 접근성 서비스로 화면 내용(글자, 버튼, 필요할 때 스크린샷)을 읽고, 대신 누르고 입력하고 스크롤하고 앱을 열어요."))
        Told(tr("Only while I'm working", "일하는 동안에만요"), tr("Only while a task you started, or a routine you set up, is running, and when you ask about the screen you're on or show me how something is done.", "직접 시작한 작업이나 설정한 루틴이 실행되는 동안, 그리고 보고 있는 화면에 대해 묻거나 방법을 보여 줄 때만요."))
        Told(tr("It goes to the AI you chose", "선택한 AI로 보내요"), tr("What I read goes to the AI you chose, to decide each step. It is never sold or used for ads.", "읽은 내용은 각 단계를 정하려고 선택한 AI로 보내요. 팔거나 광고에 쓰지 않아요."))
        Told(tr("Payments wait for your tap", "결제는 직접 누르셔야 해요"), tr("Payments and security changes always wait for your tap. Messages wait for your yes, unless you choose Full Access or let a routine send its own message. I also ask before I delete anything you didn't clearly ask for.", "결제와 보안 설정은 항상 직접 눌러야 해요. 메시지는 전체 허용을 고르거나 루틴이 정해 둔 메시지를 보내게 한 경우가 아니면 먼저 물어봐요. 분명하게 시키지 않은 삭제도 먼저 물어봐요."))
    }
}

@Composable
private fun Told(title: String, text: String) {
    val c = pu
    Column(Modifier.padding(vertical = 11.dp)) {
        Text(title, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = c.text)
        Text(text, Modifier.padding(top = 2.dp), fontSize = 14.5.sp, lineHeight = 21.sp, color = c.textSub)
    }
}

/** The same disclosure as a dialog, for the assistant window over other apps, which can't show [ControlSheet]. */
@Composable
fun AccessibilityDisclosure(onAgree: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        containerColor = pu.surface,
        title = { Text(tr("One switch first", "먼저 스위치 하나만요"), style = DisplayStyle, fontSize = 24.sp, color = pu.text) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Disclosure() } },
        confirmButton = { TextButton(onClick = onAgree) { Text(tr("Agree and open Settings", "동의하고 설정 열기"), color = pu.accentText) } },
        dismissButton = { TextButton(onClick = onDecline) { Text(tr("Not now", "나중에"), color = pu.textSub) } },
    )
}
