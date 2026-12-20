package com.phoneuse.ui.chat

import androidx.activity.compose.BackHandler
import com.phoneuse.i18n.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.chat.Conversation
import com.phoneuse.proactive.NudgeAction
import com.phoneuse.proactive.NudgeLog
import com.phoneuse.proactive.SentNudge
import com.phoneuse.today.TodayTile
import com.phoneuse.today.TodayKind
import com.phoneuse.today.TodayLayout
import com.phoneuse.ui.home.NudgeCards
import com.phoneuse.ui.theme.MonoStyle
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.theme.DisplayStyle
import com.phoneuse.ui.theme.Mood
import com.phoneuse.ui.theme.SunsetBrush
import com.phoneuse.ui.theme.Toon
import com.phoneuse.ui.theme.ToonLilac
import com.phoneuse.ui.theme.ToonSky
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import java.time.ZoneId

/** A home quick action: tapping it puts [prompt] into the input. */
data class QuickAction(
    val label: String,
    val prompt: String,
    val icon: () -> ImageVector,
    val accent: Boolean = false,
    /** Board UnfoldedHome's one-row label. */
    val short: String = label,
)

val QUICK_ACTIONS get() = listOf(
    QuickAction(tr("Find nearby", "근처 찾기"), tr("Find a pharmacy that's open nearby", "근처에 문 연 약국 찾아줘"), { PuIcons.Pin }, accent = true, short = tr("Nearby", "근처")),
    QuickAction(tr("When to go?", "언제 나가?"), tr("I'm meeting at Gangnam Station at 7. When should I leave?", "7시에 강남역 약속인데 언제 나가야 돼?"), { PuIcons.Route }, short = tr("Directions", "길찾기")),
    QuickAction(tr("Find photos", "사진 찾기"), tr("Sort today's photos into folders by date", "오늘 찍은 사진 날짜별 폴더로 정리해줘"), { PuIcons.Photo }, short = tr("Photos", "사진")),
    QuickAction(tr("Sum up alerts", "알림 요약"), tr("Summarize my unread notifications", "안 읽은 알림 요약해줘"), { PuIcons.Lines }, short = tr("Alerts", "알림")),
    QuickAction(tr("Add event", "일정 넣기"), tr("Add a dentist appointment tomorrow at 3 PM", "내일 오후 3시 치과 일정 넣어줘"), { PuIcons.Calendar }, short = tr("Events", "일정")),
    QuickAction(tr("Tidy files", "파일 정리"), tr("Tidy up my Downloads folder", "다운로드 폴더 정리해줘"), { PuIcons.Folder }, short = tr("Files", "파일")),
)

/** From this width the home takes board UnfoldedHome's layout (the unfolded two-pane chat column). */
private val WIDE_HOME = 520.dp

/**
 * Board Main (and UnfoldedHome when wide): date line, title, the nudge cards, the "오늘 챙길 것" tiles, 바로 해보기, and
 * the latest conversation.
 */
@Composable
fun HomeContent(
    savedLayout: TodayLayout?,
    layoutReady: Boolean,
    onLayoutChange: (TodayLayout, (TodayLayout) -> TodayLayout) -> Unit,
    editing: Boolean,
    onEditingChange: (Boolean) -> Unit,
    latest: Conversation?,
    onQuickAction: (QuickAction) -> Unit,
    onContinue: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** Live content for the tiles in the layout. Placed tiles can also display an empty state. */
    tiles: List<TodayTile> = emptyList(),
    tileActions: TodayTileActions = TodayTileActions(),
    /** The nudge log ("알아서 챙기기"); the pending, unexpired ones show as cards above the tiles. */
    nudgeLog: List<SentNudge> = emptyList(),
    onNudgeAction: (SentNudge, NudgeAction) -> Unit = { _, _ -> },
    onNudgeClose: (SentNudge) -> Unit = {},
) {
    val c = pu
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
                    .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (wide) 18.dp else 22.dp),
            ) content@{
                // The home asks one thing. Widgets show only once someone has added them.
                if (!editing) HomeHello()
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
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // On the free trial: three real tasks that show what it can do, instead of the usual suggestions.
                    val trial = com.phoneuse.app.HostedPlan.usage.collectAsState().value?.plan == "trial" ||
                        (com.phoneuse.app.HostedPlan.usage.collectAsState().value == null && com.phoneuse.app.HostedPlan.token(androidx.compose.ui.platform.LocalContext.current) != null)
                    if (trial) {
                        Text(tr("Try these 3, on us", "이 3가지를 무료로 해 보세요"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.textSub)
                    }
                    (if (trial) DEMOS else SUGGESTIONS).forEachIndexed { i, qa -> SuggestionRow(qa, SUGGESTION_TILES[i % SUGGESTION_TILES.size]) { onQuickAction(qa) } }
                    // Point mode: the cursor floats over any app; drag it onto something and ask.
                    val pointContext = androidx.compose.ui.platform.LocalContext.current
                    var pointConsent by remember { mutableStateOf(false) }
                    fun startPoint() {
                        (pointContext as? android.app.Activity)?.moveTaskToBack(true)
                        com.phoneuse.service.PointMode.start(pointContext)
                    }
                    SuggestionRow(
                        QuickAction(tr("Point at anything and ask", "아무거나 가리키고 묻기"), "", { PuIcons.Question }),
                        Brush.verticalGradient(listOf(Color(0xFF37ABFF), Color(0xFF206DF3))),
                    ) {
                        when {
                            com.phoneuse.service.PhoneUseAccessibilityService.instance == null ->
                                android.widget.Toast.makeText(pointContext, tr("Turn on DoThis bot in Accessibility first", "먼저 접근성에서 DoThis bot을 켜 주세요"), android.widget.Toast.LENGTH_LONG).show()
                            com.phoneuse.service.PointPicker.allowed(pointContext) -> startPoint()
                            else -> pointConsent = true
                        }
                    }
                    if (pointConsent) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { pointConsent = false },
                            title = { Text(tr("Allow point and ask?", "가리켜서 묻기를 허용할까요?")) },
                            text = {
                                Text(tr(
                                    "My cursor floats over your apps. Use your phone as usual, drag me onto anything and ask. When you ask, the screen's text (and a picture when the thing has no words) goes to your AI with your question. Nothing is read until you ask. You can turn this off in Settings.",
                                    "제 커서가 앱 위에 떠 있어요. 평소처럼 쓰다가 저를 끌어다 놓고 물어보세요. 물어볼 때만 화면 글자(글자가 없으면 사진)가 질문과 함께 AI로 가요. 묻기 전에는 아무것도 읽지 않아요. 설정에서 끌 수 있어요.",
                                ))
                            },
                            confirmButton = {
                                androidx.compose.material3.TextButton(onClick = {
                                    pointConsent = false
                                    com.phoneuse.service.PointPicker.allow(pointContext, true)
                                    startPoint()
                                }) { Text(tr("Allow", "허용")) }
                            },
                            dismissButton = { androidx.compose.material3.TextButton(onClick = { pointConsent = false }) { Text(tr("Not now", "나중에")) } },
                        )
                    }
                    // "Show me once": the person does a task, the agent can then repeat it, many times or on a routine.
                    val teachContext = androidx.compose.ui.platform.LocalContext.current
                    SuggestionRow(
                        QuickAction(tr("Show me a task, I'll repeat it", "한 번 보여 주면 반복할게요"), "", { PuIcons.Bolt }),
                        Brush.verticalGradient(listOf(Color(0xFFFF4451), Color(0xFFED0055))),
                    ) {
                        if (com.phoneuse.service.PhoneUseAccessibilityService.instance == null) {
                            android.widget.Toast.makeText(teachContext, tr("Turn on DoThis bot in Accessibility first", "먼저 접근성에서 DoThis bot을 켜 주세요"), android.widget.Toast.LENGTH_LONG).show()
                        } else {
                            com.phoneuse.service.RecordingOverlay.start(teachContext)
                        }
                    }
                }
                if (layoutReady && !hasBoard) {
                    Text(
                        tr("+ Add a Today widget", "+ 오늘 위젯 추가"),
                        Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { picker = true }.padding(horizontal = 6.dp, vertical = 8.dp),
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.textSub,
                    )
                }

                if (latest != null) {
                    Column {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clickable(role = Role.Button) { onContinue(latest.id) }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                buildAnnotatedString {
                                    withStyle(androidx.compose.ui.text.SpanStyle(color = c.textSub)) { append(tr("Continue · ", "이어서 · ")) }
                                    append(latest.title.ifBlank { tr("New chat", "새 대화") })
                                },
                                Modifier.weight(1f),
                                fontSize = 14.sp,
                                color = c.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(relativeDay(latest.updatedAt, now, zone), style = MonoStyle, fontSize = 12.5.sp, color = c.textSub)
                        }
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

/** Three things to try, each a whole errand the bot does on the phone. */
/**
 * The trial's three demo tasks: each crosses apps, decides something on its own, and ends with something useful,
 * so the person sees in a minute what the agent can do. None sends, buys or deletes anything.
 */
private val DEMOS get() = listOf(
    QuickAction(
        tr("Find a café I can walk to, open now", "지금 열린, 걸어갈 수 있는 카페 찾기"),
        tr(
            "Find a well-rated café I can walk to that's open right now. Compare a few, pick the best one for working on a laptop, tell me why in one line, and start walking directions to it.",
            "지금 열려 있고 걸어갈 수 있는 평점 좋은 카페를 찾아줘. 몇 곳을 비교해서 노트북 작업하기 가장 좋은 곳을 골라 이유를 한 줄로 말해 주고, 그곳까지 도보 길안내를 시작해줘.",
        ),
        { PuIcons.Pin },
    ),
    QuickAction(
        tr("Why is my phone slow? Find out", "폰이 느린 이유 찾아 보기"),
        tr(
            "My phone feels slow and full. Look at storage and battery in Settings, find what's actually causing it, and give me the three safest things to clear, with how much each frees up. Don't delete anything.",
            "폰이 느리고 꽉 찬 느낌이야. 설정에서 저장공간과 배터리를 보고 진짜 원인을 찾아서, 가장 안전하게 지울 수 있는 3가지를 각각 얼마나 확보되는지와 함께 알려줘. 아무것도 지우지는 마.",
        ),
        { PuIcons.Bolt },
    ),
    QuickAction(
        tr("Rain tomorrow? Wake me earlier", "내일 비 오면 더 일찍 깨우기"),
        tr(
            "Check tomorrow morning's weather where I am. If it's going to rain, set a new alarm 15 minutes before my earliest alarm tomorrow and label it 'Rain, leave early'. If not, just tell me the forecast.",
            "내일 아침 여기 날씨를 확인해줘. 비가 오면 내일 가장 이른 알람보다 15분 먼저 새 알람을 맞추고 이름을 '비, 일찍 출발'로 해줘. 비가 안 오면 예보만 알려줘.",
        ),
        { PuIcons.Calendar },
    ),
)

private val SUGGESTIONS get() = listOf(
    QuickAction(tr("Plan my weekend", "주말 계획 짜기"), tr("Find something fun to do near me this weekend and put the best one in my calendar", "이번 주말 근처에서 할 만한 걸 찾아서 제일 좋은 걸 캘린더에 넣어줘"), { PuIcons.Pin }),
    QuickAction(tr("Catch me up", "밀린 알림 정리"), tr("Go through my unread notifications and tell me only what matters", "안 읽은 알림을 살펴보고 중요한 것만 알려줘"), { PuIcons.Lines }),
    QuickAction(tr("Find a cheap ride home", "싼 귀갓길 찾기"), tr("Compare the cheapest and fastest way to get home from here right now", "지금 여기서 집까지 가장 싸고 빠른 방법을 비교해줘"), { PuIcons.Route }),
)

/** Each suggestion sits on one of the logo sheet's colours. */
private val SUGGESTION_TILES = listOf(Color(0xFF347AFF), Color(0xFF5C4CDB), Color(0xFF14BD79)).map { Brush.verticalGradient(listOf(it, it)) }

/** Peeky says hi, and the one question the home asks. */
@Composable
private fun HomeHello() {
    val c = pu
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // Like Joyride's "Let's ride!": the cursor says hi in its dark pill.
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.phoneuse.ui.theme.MascotMood(Mood.HELLO, Modifier.size(96.dp), label = tr("DoThis bot saying hi", "인사하는 DoThis bot"))
            com.phoneuse.ui.theme.CursorBubble(tr("Hey! What should I do?", "안녕하세요! 뭘 해 드릴까요?"), Modifier.padding(start = 2.dp, bottom = 14.dp))
        }
        Text(
            tr("Say it or type it. I'll do it on your phone while you watch.", "말하거나 입력하세요. 보시는 동안 폰에서 해 드릴게요."),
            Modifier.padding(top = 14.dp, start = 24.dp, end = 24.dp),
            fontSize = 15.sp, lineHeight = 21.sp, color = c.textSub, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SuggestionRow(qa: QuickAction, tile: Brush, onClick: () -> Unit) {
    val c = pu
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .clickable(role = Role.Button, onClickLabel = tr("Put this in the input", "입력창에 넣기"), onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(tile), contentAlignment = Alignment.Center) {
            Icon(qa.icon(), null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Text(qa.label, Modifier.weight(1f).padding(horizontal = 14.dp), fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        Icon(PuIcons.ChevronRight, null, tint = c.textSub, modifier = Modifier.size(18.dp))
    }
}
