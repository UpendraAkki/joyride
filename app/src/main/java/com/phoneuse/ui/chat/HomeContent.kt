package com.phoneuse.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.i18n.tr
import com.phoneuse.stats.Task
import com.phoneuse.proactive.NudgeAction
import com.phoneuse.proactive.NudgeLog
import com.phoneuse.proactive.SentNudge
import com.phoneuse.today.TodayKind
import com.phoneuse.today.TodayLayout
import com.phoneuse.today.TodayTile
import com.phoneuse.ui.home.NudgeCards
import com.phoneuse.ui.theme.DisplayStyle
import com.phoneuse.ui.theme.EyeCursor
import com.phoneuse.ui.theme.EyeMood
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.enter
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.theme.squeeze
import com.phoneuse.ui.usage.rememberUsageMeter
import com.phoneuse.usage.UsageMeter
import kotlinx.coroutines.delay
import java.time.ZoneId

/** Something to tap on the home: [prompt] is what the bot is asked, [note] says beforehand what it will do. */
data class QuickAction(
    val label: String,
    val prompt: String,
    val icon: () -> ImageVector,
    val accent: Boolean = false,
    /** Board UnfoldedHome's one-row label. */
    val short: String = label,
    val note: String = "",
    /** Its name in the counting. */
    val counted: Task = Task.OWN,
)

/** Which of our suggestions [prompt] is, for the counting; anything a person asks in their own words is only [Task.OWN]. */
internal fun suggested(prompt: String): Task = (DEMOS + SUGGESTIONS).firstOrNull { it.prompt == prompt.trim() }?.counted ?: Task.OWN

/** From this width the home takes board UnfoldedHome's layout (the unfolded two-pane chat column). */
private val WIDE_HOME = 520.dp

/** About how tall the home is without the face: the question, its line and the three tasks. */
private val HOME_WORDS = 392.dp

/**
 * The home asks one thing: what should the bot do? A headline, three tasks that start with one tap, and below them
 * (in ChatScreen) the big Live button. Nudges and Today widgets show only for someone who uses them.
 */
@Composable
fun HomeContent(
    savedLayout: TodayLayout?,
    layoutReady: Boolean,
    onLayoutChange: (TodayLayout, (TodayLayout) -> TodayLayout) -> Unit,
    editing: Boolean,
    onEditingChange: (Boolean) -> Unit,
    /** Starts the tapped task at once. */
    onRun: (QuickAction) -> Unit,
    modifier: Modifier = Modifier,
    /** Live content for the tiles in the layout. Placed tiles can also display an empty state. */
    tiles: List<TodayTile> = emptyList(),
    tileActions: TodayTileActions = TodayTileActions(),
    /** The nudge log ("알아서 챙기기"); the pending, unexpired ones show as cards above the tiles. */
    nudgeLog: List<SentNudge> = emptyList(),
    onNudgeAction: (SentNudge, NudgeAction) -> Unit = { _, _ -> },
    onNudgeClose: (SentNudge) -> Unit = {},
    /** The drawer's "Today widgets" was tapped: opens the widget picker, then [onPickerOpened]. */
    openPicker: Boolean = false,
    onPickerOpened: () -> Unit = {},
) {
    val zone = remember { ZoneId.systemDefault() }
    var picker by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<TodayKind?>(null) }
    var revealKind by remember { mutableStateOf<TodayKind?>(null) }
    fun edit(kind: TodayKind?) {
        if (!layoutReady) return
        selected = kind
        onEditingChange(true)
    }
    fun done() {
        selected = null
        revealKind = null
        onEditingChange(false)
    }
    BackHandler(enabled = editing && !picker, onBack = ::done)
    LaunchedEffect(openPicker, layoutReady) {
        if (openPicker && layoutReady) {
            onPickerOpened()
            picker = true
        }
    }
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000L - value % 60_000L)
        }
    }
    BoxWithConstraints(modifier) {
        val wide = maxWidth >= WIDE_HOME
        val initial = remember(wide) { TodayLayout.default(wide) }
        val layout = savedLayout ?: initial
        val scroll = rememberScrollState()
        // On a short screen, or with large text, the tasks matter more than the face.
        val face = (maxHeight - HOME_WORDS * LocalDensity.current.fontScale.coerceAtLeast(1f)).coerceAtMost(100.dp).let { if (it < 56.dp) 0.dp else it }
        if (picker && layoutReady) {
            TodayWidgetPicker(layout, onDismiss = { picker = false }) { kind, width ->
                picker = false
                if (layout.slots.none { it.kind == kind }) {
                    onLayoutChange(initial) { current ->
                        if (current.slots.any { it.kind == kind }) current else current.put(kind, width)
                    }
                }
                edit(kind)
                revealKind = kind
            }
        }

        // Keep the same board and scroll container under the finger as a hold enters editing.
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .weight(1f).fillMaxWidth()
                    .verticalScroll(scroll)
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) content@{
                if (!editing) HomeHello(face)
                val hasBoard = savedLayout != null && savedLayout.slots.isNotEmpty()
                if (editing || hasBoard) {
                    TodayHomeHeader(
                        date = homeDateLine(now, zone), editing = editing, ready = layoutReady,
                        onEdit = { edit(null) }, onAdd = { picker = true },
                    )
                }

                val nudges = remember(nudgeLog, now) { NudgeLog.active(nudgeLog, now) }
                if (nudges.isNotEmpty()) NudgeCards(nudges, now, onNudgeAction, onNudgeClose)

                if (layoutReady && (editing || hasBoard)) {
                    TodayWidgetBoard(
                        tiles = tiles, actions = tileActions, layout = layout, scrollState = scroll,
                        editing = editing, selected = selected,
                        onSelect = { selected = it }, onStartEditing = ::edit,
                        onPlace = { before, after ->
                            onLayoutChange(initial) { it.applyPlacement(before, after) }
                        },
                        revealKind = revealKind, onRevealed = { revealKind = null },
                    )
                }

                if (editing) return@content
                // On the free tasks: three that show what the bot can do on any phone.
                val trial = rememberUsageMeter()?.plan == UsageMeter.Plan.FREE_TASKS
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    (if (trial) DEMOS else SUGGESTIONS).forEachIndexed { i, qa ->
                        TaskCard(qa, TASK_COLORS[i % TASK_COLORS.size], Modifier.enter(i + 3)) { onRun(qa) }
                    }
                }
            }
            if (editing && layoutReady) {
                TodayEditorFooter(
                    selected = selected,
                    onRemove = { kind ->
                        onLayoutChange(initial) { it.remove(kind) }
                        selected = null
                    },
                    onAdd = { picker = true },
                    onDone = ::done,
                )
            }
        }
    }
}

/**
 * The three first tasks: each is a problem nearly everyone with a phone has, stays inside Android's own settings (so
 * it works on a phone with nothing set up, and is quick), and ends with something useful, so a person sees in a
 * minute what the bot can do. None sends, buys, deletes or changes anything without being asked. Written the way a
 * person would ask, since the words show in the chat.
 */
internal val DEMOS get() = listOf(
    QuickAction(
        tr("Why is my phone slow?", "폰이 왜 느릴까?"),
        tr(
            "Why is my phone slow? Look at storage and battery in Settings, find the cause, and give me the three safest things to clear and how much each frees up. Don't delete anything.",
            "폰이 왜 느릴까? 설정에서 저장공간과 배터리를 보고 원인을 찾아서, 가장 안전하게 지울 수 있는 3가지와 각각 얼마나 확보되는지 알려줘. 아무것도 지우지는 마.",
        ),
        { PuIcons.Phone },
        note = tr("Checks storage and battery, finds the cause", "저장공간과 배터리를 보고 원인을 찾아요"),
        counted = Task.SLOW_PHONE,
    ),
    QuickAction(
        tr("What's draining my battery?", "배터리가 왜 빨리 닳을까?"),
        tr(
            "What's draining my battery? Look at battery usage in Settings, tell me the three apps that used the most since the last charge, and the one change that would help most. Don't change anything.",
            "배터리가 왜 빨리 닳을까? 설정에서 배터리 사용량을 보고, 마지막 충전 뒤 가장 많이 쓴 앱 3개와 가장 도움이 될 한 가지 변경을 알려줘. 아무것도 바꾸지는 마.",
        ),
        { PuIcons.Bolt },
        note = tr("Finds what drains it most", "가장 많이 닳게 하는 걸 찾아요"),
        counted = Task.BATTERY,
    ),
    QuickAction(
        tr("Stop the alerts that nag me", "귀찮은 알림 끄기"),
        tr(
            "Which apps send me the most notifications? Look at the notification settings, show me the five that send the most, and ask me which ones to turn off. Don't turn anything off before I answer.",
            "어떤 앱이 알림을 가장 많이 보내? 알림 설정을 보고 가장 많이 보내는 앱 5개를 보여 주고, 어떤 걸 끌지 물어봐. 내가 답하기 전에는 아무것도 끄지 마.",
        ),
        { PuIcons.Lines },
        note = tr("Finds the noisiest apps, asks before silencing", "가장 시끄러운 앱을 찾고, 끄기 전에 물어봐요"),
        counted = Task.ALERTS,
    ),
)

internal val SUGGESTIONS get() = listOf(
    QuickAction(
        tr("Catch me up", "밀린 알림 정리"),
        tr("Go through my unread notifications and tell me only what matters", "안 읽은 알림을 살펴보고 중요한 것만 알려줘"),
        { PuIcons.Lines }, note = tr("Reads your alerts, tells you what matters", "알림을 읽고 중요한 것만 알려 드려요"),
        counted = Task.CATCH_UP,
    ),
    QuickAction(
        tr("Plan my weekend", "주말 계획 짜기"),
        tr("Find something fun to do near me this weekend and put the best one in my calendar", "이번 주말 근처에서 할 만한 걸 찾아서 제일 좋은 걸 캘린더에 넣어줘"),
        { PuIcons.Calendar }, note = tr("Finds something nearby, adds it to your calendar", "근처에서 찾아 캘린더에 넣어요"),
        counted = Task.WEEKEND,
    ),
    QuickAction(
        tr("Find a cheap ride home", "싼 귀갓길 찾기"),
        tr("Compare the cheapest and fastest way to get home from here right now", "지금 여기서 집까지 가장 싸고 빠른 방법을 비교해줘"),
        { PuIcons.Route }, note = tr("Compares price and time from where you are", "지금 위치에서 가격과 시간을 비교해요"),
        counted = Task.RIDE_HOME,
    ),
)

/** Each task sits on one of the logo sheet's colours. */
internal val TASK_COLORS = listOf(Color(0xFF347AFF), Color(0xFF5C4CDB), Color(0xFF0F9D63))

/** The cursor says hi, and the one question the home asks. */
@Composable
private fun HomeHello(face: Dp) {
    val c = pu
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (face > 0.dp) EyeCursor(EyeMood.IDLE, Modifier.enter(0, rise = 28.dp).size(face), glow = c.dark, label = tr("DoThis bot saying hi", "인사하는 DoThis bot"))
        Text(
            tr("What can I do for you?", "뭘 해 드릴까요?"),
            Modifier.enter(1).padding(top = 10.dp).semantics { heading() },
            style = DisplayStyle, fontSize = 31.sp, lineHeight = 37.sp, color = c.text, textAlign = TextAlign.Center,
        )
        Text(
            tr("Tap one and watch me do it, or just tell me.", "하나를 누르면 바로 해 드려요. 말로 시켜도 돼요."),
            Modifier.enter(2).padding(top = 6.dp, start = 20.dp, end = 20.dp),
            fontSize = 15.5.sp, lineHeight = 22.sp, color = c.textSub, textAlign = TextAlign.Center,
        )
    }
}

/** One task to start: what it is, what the bot will do, and a play sign that says a tap is all it takes. */
@Composable
internal fun TaskCard(qa: QuickAction, tile: Color, modifier: Modifier = Modifier, busy: Boolean = false, onClick: () -> Unit) {
    val c = pu
    val shape = RoundedCornerShape(24.dp)
    val touch = remember { MutableInteractionSource() }
    Row(
        modifier
            .fillMaxWidth()
            .squeeze(touch)
            .heightIn(min = 76.dp)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .clickable(touch, LocalIndication.current, role = Role.Button, onClickLabel = tr("Start this task", "이 작업 시작"), onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(50.dp).clip(RoundedCornerShape(17.dp)).background(tile), contentAlignment = Alignment.Center) {
            Icon(qa.icon(), null, tint = Color.White, modifier = Modifier.size(25.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(qa.label, fontSize = 16.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = c.text)
            if (qa.note.isNotEmpty()) Text(qa.note, Modifier.padding(top = 2.dp), fontSize = 13.5.sp, lineHeight = 18.sp, color = c.textSub)
        }
        Box(Modifier.size(34.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = c.accent, strokeWidth = 2.dp)
            else Icon(PuIcons.Play, null, tint = c.accent, modifier = Modifier.size(17.dp))
        }
    }
}
