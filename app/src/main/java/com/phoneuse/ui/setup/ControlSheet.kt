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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.phoneuse.ui.theme.EyeCursor
import com.phoneuse.ui.theme.EyeMood
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.PuSwitch
import com.phoneuse.ui.theme.TextLink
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
    val current = wish ?: return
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

/**
 * Turning control on, for the sheet and the first run: a picture of the switch to look for, what control is used for
 * (Google Play's prominent disclosure, with a clear yes), the way to the switch, and help when Android blocks it.
 */
@Composable
internal fun ControlSteps(
    connected: Boolean,
    modifier: Modifier = Modifier,
    onLater: (() -> Unit)? = null,
    /** Where this is, for the counting. */
    via: Via = Via.SHEET,
    frame: StepFrame = { words, buttons -> Stacked(modifier, words, buttons) },
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { if (!connected) Stats.count(Step.CONTROL_ASKED, Fact.via(via)) }
    var tried by rememberSaveable { mutableStateOf(false) }
    val fromFile = remember { installedFromFile(context) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    fun open() {
        Stats.count(if (tried) Step.CONTROL_REOPENED else Step.CONTROL_AGREED, Fact.via(via))
        tried = true
        ControlGate.openSettings(context)
    }
    // Back from Android's settings with the switch still off: it was most likely greyed out, so the way past that
    // opens by itself instead of waiting to be found.
    val owner = remember(context) { lifecycleOf(context) }
    androidx.compose.runtime.DisposableEffect(owner) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && tried && !blocked && !PhoneUseAccessibilityService.connected.value) {
                blocked = true
                Stats.count(Step.CONTROL_HELP, Fact.via(via))
            }
        }
        owner?.lifecycle?.addObserver(watch)
        onDispose { owner?.lifecycle?.removeObserver(watch) }
    }
    val phase = if (connected) ControlPhase.DONE else if (tried) ControlPhase.TRIED else ControlPhase.ASK
    frame(
        {
            SwitchDemo(done = connected, Modifier.padding(top = 10.dp))
            Spacer(Modifier.height(18.dp))
            Swap(phase, "controlWords") { shown ->
                when (shown) {
                    ControlPhase.DONE -> {
                        Headline(tr("That's it!", "다 됐어요!"))
                        Sub(tr("I can tap, type and scroll for you now.", "이제 대신 누르고, 입력하고, 스크롤할 수 있어요."))
                    }
                    ControlPhase.ASK -> {
                        Headline(tr("Lend me your fingertips", "손끝을 잠깐 빌려주세요"))
                        Sub(tr(
                            "To tap, type and scroll for you, DoThis bot uses Android's Accessibility service. You switch it on once.",
                            "대신 누르고 입력하고 스크롤하려고 DoThis bot은 Android 접근성 서비스를 써요. 한 번만 켜면 돼요.",
                        ))
                        Spacer(Modifier.height(16.dp))
                        Disclosure()
                    }
                    ControlPhase.TRIED -> {
                        Headline(tr("Almost there", "거의 다 됐어요"))
                        Sub(tr(
                            "Find DoThis bot in the list (it may be under Downloaded or Installed apps), switch it on and tap Allow. I'll bring you right back.",
                            "목록에서 DoThis bot을 찾아(다운로드한 앱 또는 설치된 앱 안에 있을 수 있어요) 켜고 허용을 누르세요. 바로 여기로 다시 모셔 올게요.",
                        ))
                        Spacer(Modifier.height(18.dp))
                        BlockedHelp(
                            open = blocked || fromFile,
                            onToggle = {
                                blocked = !blocked
                                if (blocked) Stats.count(Step.CONTROL_HELP, Fact.via(via))
                            },
                            fixed = fromFile,
                        )
                    }
                }
            }
        },
        {
            Swap(phase, "controlButtons") { shown ->
                if (shown == ControlPhase.DONE) return@Swap
                BigButton(if (shown == ControlPhase.ASK) tr("Agree and open Settings", "동의하고 설정 열기") else tr("Open Settings", "설정 열기"), ::open)
                if (onLater != null) {
                    TextLink(
                        tr("Not now", "나중에"),
                        {
                            Stats.count(Step.CONTROL_LATER, Fact.via(via))
                            onLater()
                        },
                        Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
    )
}

private enum class ControlPhase { ASK, TRIED, DONE }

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
internal fun Headline(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = DisplayStyle, fontSize = 26.sp, lineHeight = 32.sp, color = pu.text, textAlign = TextAlign.Center)
}

@Composable
internal fun Sub(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(top = 8.dp), fontSize = 15.5.sp, lineHeight = 22.sp, color = pu.textSub, textAlign = TextAlign.Center)
}

/** What control is used for: what is read, when, where it goes, and what always waits for the person. */
@Composable
private fun Disclosure() {
    val c = pu
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(c.sunken).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        Told(tr("With Android's Accessibility service, I read what's on your screen (text, buttons, a screenshot when needed) and tap, type, scroll and open apps for you.", "Android 접근성 서비스로 화면 내용(글자, 버튼, 필요할 때 스크린샷)을 읽고, 대신 누르고 입력하고 스크롤하고 앱을 열어요."))
        Told(tr("Only while a task you started, or a routine you set up, is running, and when you ask about the screen you're on or show me how something is done.", "직접 시작한 작업이나 설정한 루틴이 실행되는 동안, 그리고 보고 있는 화면에 대해 묻거나 방법을 보여 줄 때만요."))
        Told(tr("What I read goes to the AI you chose, to decide each step. It is never sold or used for ads.", "읽은 내용은 각 단계를 정하려고 선택한 AI로 보내요. 팔거나 광고에 쓰지 않아요."))
        Told(tr("Payments and security changes always wait for your tap. Messages wait for your yes, unless you choose Full Access or let a routine send its own message. I also ask before I delete anything you didn't clearly ask for.", "결제와 보안 설정은 항상 직접 눌러야 해요. 메시지는 전체 허용을 고르거나 루틴이 정해 둔 메시지를 보내게 한 경우가 아니면 먼저 물어봐요. 분명하게 시키지 않은 삭제도 먼저 물어봐요."))
    }
}

@Composable
private fun Told(text: String) {
    val c = pu
    Row {
        Icon(PuIcons.Check, null, tint = c.accent, modifier = Modifier.padding(top = 2.dp).size(17.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, Modifier.weight(1f), fontSize = 14.sp, lineHeight = 20.sp, color = c.text2)
    }
}

/** The way past Android's "Restricted setting" for an app that came from a file. */
@Composable
private fun BlockedHelp(open: Boolean, onToggle: () -> Unit, fixed: Boolean) {
    val c = pu
    val context = LocalContext.current
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, c.line, shape)) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (fixed) Modifier else Modifier.clickable(role = Role.Button, onClick = onToggle))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tr("Greyed out, or “Restricted setting”?", "회색이거나 ‘제한된 설정’이라고 나오나요?"), Modifier.weight(1f), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = c.text)
            if (!fixed) Icon(if (open) PuIcons.ChevronUp else PuIcons.ChevronDown, null, tint = c.textSub, modifier = Modifier.size(16.dp))
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeIn(Motion.fade()),
            exit = shrinkVertically(Motion.card(IntSize.VisibilityThreshold)) + fadeOut(Motion.fadeOut()),
        ) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Android does this for apps that didn't come from a store. Once:", "스토어 밖에서 받은 앱은 Android가 한 번 막아요. 한 번만 이렇게 하세요:"), fontSize = 14.sp, lineHeight = 20.sp, color = c.textSub)
                Numbered(1, tr("Tap DoThis bot in the list, then OK on Android's message.", "목록에서 DoThis bot을 누르고, Android 안내에서 확인을 누르세요."))
                Numbered(2, tr("Open App info, tap ⋮ at the top right, then Allow restricted settings.", "앱 정보를 열고, 오른쪽 위 ⋮를 누른 뒤 ‘제한된 설정 허용’을 누르세요."))
                Numbered(3, tr("Open Settings again and switch me on.", "설정을 다시 열고 저를 켜 주세요."))
                PuButton(tr("Open App info", "앱 정보 열기"), { openAppInfo(context) }, Modifier.fillMaxWidth(), kind = com.phoneuse.ui.theme.ButtonKind.OUTLINE, radius = 24.dp)
            }
        }
    }
}

@Composable
private fun Numbered(n: Int, text: String) {
    val c = pu
    Row {
        Box(Modifier.size(22.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Text("$n", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.accentText)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, Modifier.weight(1f).padding(top = 1.dp), fontSize = 14.sp, lineHeight = 20.sp, color = c.text2)
    }
}

/**
 * A picture of what to do: the app's row in Android's list, and the cursor gliding over to flip its switch. It plays
 * a few times and rests; once control is really on ([done]) the switch stays on and the cursor is happy.
 */
@Composable
fun SwitchDemo(done: Boolean, modifier: Modifier = Modifier) {
    // It is a picture of one phone: it doesn't turn round for Arabic, and large text would burst it.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f)) {
        SwitchStory(done, modifier)
    }
}

@Composable
private fun SwitchStory(done: Boolean, modifier: Modifier) {
    val c = pu
    val glide = remember { Animatable(0f) }
    val press = remember { Animatable(0f) }
    var on by remember { mutableStateOf(done) }
    LaunchedEffect(done) {
        if (done) {
            on = true
            glide.animateTo(1f, Motion.Soft)
            return@LaunchedEffect
        }
        repeat(DEMO_TIMES) { round ->
            on = false
            delay(if (round == 0) 500 else 900)
            glide.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
            press.animateTo(1f, tween(110))
            on = true
            press.animateTo(0f, Motion.Card)
            delay(1300)
            if (round < DEMO_TIMES - 1) glide.animateTo(0f, tween(700, easing = FastOutSlowInEasing))
        }
    }
    val rowShape = RoundedCornerShape(22.dp)
    val edge by animateColorAsState(if (on) c.accentBorder else c.line, tween(260), label = "rowEdge")
    Box(modifier.fillMaxWidth().height(112.dp).clearAndSetSemantics { }) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(72.dp)
                .clip(rowShape)
                .background(c.bg)
                .border(1.dp, edge, rowShape)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(c.accent), contentAlignment = Alignment.Center) {
                EyeCursor(EyeMood.IDLE, Modifier.size(30.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text("DoThis bot", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1)
                Text(if (on) tr("On", "켜짐") else tr("Off", "꺼짐"), fontSize = 13.sp, color = c.textSub)
            }
            PuSwitch(on, {}, "", enabled = false)
        }
        // Its tip lands on the switch: the row's height and end padding are fixed, so the place is too.
        EyeCursor(
            if (on) EyeMood.HAPPY else EyeMood.FOCUS,
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 14.dp, y = 28.dp)
                .size(64.dp)
                .graphicsLayer {
                    val g = glide.value
                    translationX = -(1f - g) * 150.dp.toPx()
                    // A small arc on the way, so it glides rather than slides.
                    translationY = (1f - g) * 34.dp.toPx() - 26.dp.toPx() * g * (1f - g)
                },
            press = { press.value },
            glow = c.dark,
        )
    }
}

private const val DEMO_TIMES = 3

/** The same disclosure as a dialog, for the assistant window over other apps, which can't show [ControlSheet]. */
@Composable
fun AccessibilityDisclosure(onAgree: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        containerColor = pu.surface,
        title = { Text(tr("Lend me your fingertips", "손끝을 잠깐 빌려주세요"), style = DisplayStyle, fontSize = 22.sp, color = pu.text) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Disclosure() } },
        confirmButton = { TextButton(onClick = onAgree) { Text(tr("Agree and open Settings", "동의하고 설정 열기"), color = pu.accentText) } },
        dismissButton = { TextButton(onClick = onDecline) { Text(tr("Not now", "나중에"), color = pu.textSub) } },
    )
}
