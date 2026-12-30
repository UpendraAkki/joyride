package com.phoneuse.ui.settings

import com.phoneuse.understand.UnderstandScheduler
import com.phoneuse.understand.UnderstandText
import com.phoneuse.i18n.tr
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import com.phoneuse.app.ControlSpeed
import com.phoneuse.app.FontSize
import com.phoneuse.app.QuietHours
import com.phoneuse.app.ScreenContent
import com.phoneuse.app.UnfoldedLayout
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.BuildConfig
import com.phoneuse.agent.AnswerLength
import com.phoneuse.agent.ConfirmMode
import com.phoneuse.agent.Personalization
import com.phoneuse.app.AuthMode
import com.phoneuse.app.HostedPlan
import com.phoneuse.app.ReasoningEffort
import com.phoneuse.app.ModelProviders
import com.phoneuse.app.SettingsStore
import com.phoneuse.app.VoiceLanguage
import com.phoneuse.app.ThemeMode
import com.phoneuse.ui.chat.DeleteDialog
import com.phoneuse.ui.chat.EFFORT_OPTIONS
import com.phoneuse.ui.chat.FAST_MODE_LABEL
import com.phoneuse.ui.chat.REASONING_EFFORT_LABEL
import com.phoneuse.plans.PlanWords
import com.phoneuse.plans.Plans
import com.phoneuse.stats.Place
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Why
import com.phoneuse.ui.chat.modelDisplayName
import com.phoneuse.ui.setup.ControlGate
import com.phoneuse.ui.setup.NotificationGate
import com.phoneuse.ui.theme.pane
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.MonoStyle
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.AppFont
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.PuRadio
import com.phoneuse.ui.theme.PuSwitch
import com.phoneuse.ui.theme.Segmented
import com.phoneuse.ui.theme.TextLink
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.usage.UsageBar
import com.phoneuse.ui.usage.rememberUsageMeter
import com.phoneuse.usage.UsageWords
import com.phoneuse.voice.SpeechEngine
import com.phoneuse.voice.VoicePacks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Who the app talks to the model as. */
data class AccountInfo(
    val mode: AuthMode = AuthMode.CHATGPT,
    val chatGptSignedIn: Boolean = false,
    val email: String? = null,
    val hasApiKey: Boolean = false,
    /** The sign-in was granted the ChatGPT plan's scope; without it it is only an identity. */
    val planEnabled: Boolean = false,
    /** [AuthMode.COMPATIBLE]'s saved server; empty when none. */
    val compatibleBaseUrl: String = "",
    /** A model is chosen (or the server's one listed model is used); a compatible server has no default. */
    val hasModel: Boolean = true,
) {
    /** The drawer's line under 설정. */
    val summary: String
        get() = when (mode) {
            AuthMode.CHATGPT -> if (chatGptSignedIn) tr("Signed in to ChatGPT", "ChatGPT 로그인됨") + (email?.let { " · $it" } ?: "") else tr("Sign-in needed", "로그인이 필요해요")
            AuthMode.API_KEY -> if (hasApiKey) tr("Using API key", "API 키 사용 중") else tr("Enter an API key", "API 키를 넣어 주세요")
            AuthMode.CLAUDE, AuthMode.GROK, AuthMode.GEMINI -> ModelProviders.label(mode) + " · " +
                if (hasApiKey) tr("Using API key", "API 키 사용 중") else tr("Enter an API key", "API 키를 넣어 주세요")
            AuthMode.COMPATIBLE -> if (HostedPlan.isHosted(compatibleBaseUrl)) {
                when {
                    HostedPlan.usage.value?.plan == "pro" -> tr("Pro, on our AI", "프로, 우리 AI 사용 중")
                    (HostedPlan.usage.value?.packTasks ?: 0) > 0 -> tr("Your tasks, on our AI", "내 작업, 우리 AI 사용 중")
                    else -> tr("Free tasks on our AI", "우리 AI로 무료 작업 중")
                }
            } else ModelProviders.label(mode) + " · " + when {
                compatibleBaseUrl.isBlank() -> tr("Enter the server address", "서버 주소를 넣어 주세요")
                !hasModel -> tr("Choose a model", "모델을 골라 주세요")
                else -> com.phoneuse.app.CompatibleEndpoints.displayHost(compatibleBaseUrl)
            }
        }
}

val THEME_OPTIONS get() = listOf(ThemeMode.SYSTEM to tr("Follow system", "시스템 따라"), ThemeMode.LIGHT to tr("Light", "라이트"), ThemeMode.DARK to tr("Dark", "다크"))

enum class SettingsPage(internal val place: Place) {
    MAIN(Place.SETTINGS), AI(Place.YOUR_AI), MORE(Place.MORE_SETTINGS), PERMISSIONS(Place.PERMISSIONS),
    PRIVACY(Place.PRIVACY), LICENSES(Place.LICENSES)
}

/**
 * Settings: what people look for on one short page, and everything a person may never need under "More settings".
 * [resumeTick] changes whenever the activity resumes, so permission states are re-read after returning from Android's
 * settings.
 */
@Composable
fun SettingsScreen(
    settings: SettingsStore,
    http: OkHttpClient,
    account: AccountInfo,
    model: String,
    fast: Boolean,
    effort: ReasoningEffort,
    theme: ThemeMode,
    resumeTick: Int,
    webSearch: Boolean,
    memory: MemorySettings,
    onAccountChanged: () -> Unit,
    onOpenModelSheet: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenMemory: () -> Unit,
    /** Wipes everything; returns the line to show (what failed, if anything). */
    onDeleteAll: suspend () -> String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Board Connectors; [connectorsSummary] is its sub line (what is connected). */
    onOpenConnectors: () -> Unit = {},
    connectorsSummary: String = "",
    /** Board Digest (알림 요약). */
    onOpenDigest: () -> Unit = {},
    /** Board NudgeSettings (알아서 챙기기). */
    onOpenNudges: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    /** The page to open with ([SettingsPage.AI] when someone came to pick another AI). */
    start: SettingsPage = SettingsPage.MAIN,
    /** "대화 내보내기": writes the JSON to Downloads and returns the file name; throws when it could not. */
    onExport: suspend () -> String = { error("export unavailable") },
    /** How many conversations a retention of this many days would delete right now (asked before shortening). */
    countExpired: suspend (Int) -> Int = { 0 },
) {
    val c = pu
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var permissions by remember { mutableStateOf(Permissions.check(context)) }
    LaunchedEffect(resumeTick) { permissions = Permissions.check(context) }
    var themeDialog by remember { mutableStateOf(false) }
    var deleteAllDialog by remember { mutableStateOf(false) }
    var styleDialog by remember { mutableStateOf(false) }
    var aboutDialog by remember { mutableStateOf(false) }
    var choice by rememberSaveable { mutableStateOf<Choice?>(null) }
    var page by rememberSaveable { mutableStateOf(start) }
    var exporting by remember { mutableStateOf(false) }
    var diagnosticControls by remember { mutableStateOf(com.phoneuse.chat.diagnosticsEnabled(context)) }
    // A shorter retention that would delete conversations at once: (days, how many) until confirmed.
    var shorten by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val modelAuto by settings.modelAuto.collectAsState(true)
    val retention by settings.retentionDays.collectAsState(0)
    val confirmMode by settings.confirmMode.collectAsState(ConfirmMode.AUTO)
    var confirmDialog by rememberSaveable { mutableStateOf(false) }
    val riskJudge by settings.riskJudge.collectAsState(true)
    val understand by settings.understandNotifications.collectAsState(false)
    val assistAction by settings.assistAction.collectAsState(SettingsStore.DEFAULT_ASSIST_ACTION)
    val speed by settings.controlSpeed.collectAsState(ControlSpeed.NORMAL)
    val summaryMinute by settings.summaryMinute.collectAsState(SettingsStore.DEFAULT_SUMMARY_MINUTE)
    val quiet by settings.quietHours.collectAsState(QuietHours())
    val fontSize by settings.fontSize.collectAsState(FontSize.DEFAULT)
    val unfolded by settings.unfoldedLayout.collectAsState(UnfoldedLayout.SIDE_BY_SIDE)
    val voice by settings.voiceLanguage.collectAsState(SettingsStore.DEFAULT_VOICE_LANGUAGE)
    val voiceChanges by VoicePacks.changes.collectAsState()
    val voiceLanguages = remember(voice, voiceChanges) { VoicePacks.chosen() }
    val dictationWait by settings.dictationWaitSeconds.collectAsState(SettingsStore.DEFAULT_DICTATION_WAIT_SECONDS)
    val readAloud by settings.readAloud.collectAsState(false)
    val pilotOn by settings.pilot.collectAsState(true)
    val screenContent by settings.screenContent.collectAsState(ScreenContent.AUTO)

    val missing = permissions.count { !it.granted }
    // Kept while another page shows, so coming back is coming back to the same place.
    val mainScroll = rememberScrollState()
    BackHandler(enabled = page != SettingsPage.MAIN) { page = SettingsPage.MAIN }
    LaunchedEffect(page) { Stats.screen(page.place) }
    val ahead = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    AnimatedContent(
        page,
        modifier.fillMaxSize(),
        transitionSpec = {
            val way = if (targetState != SettingsPage.MAIN) ahead else -ahead
            val glide = Motion.page(IntOffset.VisibilityThreshold)
            (fadeIn(Motion.fade()) + slideInHorizontally(glide) { way * it / 5 }) togetherWith
                (fadeOut(Motion.fadeOut()) + slideOutHorizontally(glide) { -way * it / 8 })
        },
        label = "settings",
    ) { shown ->
        when (shown) {
            SettingsPage.PERMISSIONS -> Page(tr("Phone permissions", "폰 권한"), { page = SettingsPage.MAIN }) { PermissionRows(permissions) }
            SettingsPage.PRIVACY -> PrivacyPage { page = SettingsPage.MAIN }
            SettingsPage.LICENSES -> LicensesPage(onBack = { page = SettingsPage.MAIN }, modifier = Modifier)
            SettingsPage.MAIN -> Page(tr("Settings", "설정"), onBack, mainScroll) {
                AiCard(account, onOpenAi = { page = SettingsPage.AI }, onOpenUsage = onOpenUsage)

                // While no plans are on sale, only someone who has one sees this; nor is there more for a Pro that was given.
                val plan by HostedPlan.bought.collectAsState()
                val sales by HostedPlan.sales.collectAsState()
                val usage by HostedPlan.usage.collectAsState()
                if (plan != null || (sales == true && usage?.plan != "pro")) {
                    Section(tr("Plan", "요금제"))
                    Group {
                        SubRow(
                            plan?.let { PlanWords.name(it.product) } ?: tr("Do more with a plan", "요금제로 더 많이"),
                            plan?.let { PlanWords.goesOn(it) } ?: tr("As many shortcuts and routines as you like, or our AI with nothing to set up", "바로 하기와 루틴을 원하는 만큼, 또는 설정이 필요 없는 우리 AI"),
                            onClick = { Plans.open(Why.SETTINGS) },
                            first = true,
                        )
                    }
                }

                Section(tr("How I work for you", "일하는 방식"))
                Group {
                    ValueRow(
                        tr("Phone permissions", "폰 권한"),
                        if (missing == 0) tr("All allowed", "모두 허용") else tr("$missing needed", "${missing}개 필요"),
                        onClick = { page = SettingsPage.PERMISSIONS },
                        first = true,
                        sub = tr("What I may use on your phone", "폰에서 제가 쓸 수 있는 것"),
                        dot = if (missing == 0) c.success else c.accentText,
                    )
                    ValueRow(
                        tr("When I ask you first", "먼저 물어볼 때"),
                        label(CONFIRM_MODE_LABELS, confirmMode),
                        onClick = { confirmDialog = true },
                        sub = tr("Always for payments, installs and security", "결제, 설치, 보안은 항상 물어봐요"),
                    )
                    SubRow(tr("Tone and name", "말투와 호칭"), styleSummary(memory.personalization), onClick = { styleDialog = true })
                    SubRow(
                        tr("Tell me about you", "나에 대해 알려주기"),
                        memory.personalization.about.trim().ifEmpty { tr("Job, where you live, interests", "직업, 사는 곳, 관심사") },
                        onClick = { aboutDialog = true },
                    )
                    SubRow(tr("Proactive help", "알아서 챙기기"), tr("Tells you before you ask · briefing, leaving, replies, anniversaries", "물어보기 전에 먼저 알려줘요 · 브리핑, 출발, 답장, 기념일"), onClick = onOpenNudges)
                    SubRow(tr("Connectors", "커넥터"), connectorsSummary.ifEmpty { tr("Google, Notion, MCP servers", "Google, Notion, MCP 서버") }, onClick = onOpenConnectors)
                }

                Section(tr("Look and voice", "화면과 음성"))
                Group {
                    ValueRow(tr("Theme", "테마"), THEME_OPTIONS.first { it.first == theme }.second, onClick = { themeDialog = true }, first = true)
                    ValueRow(tr("Text size", "글자 크기"), label(FONT_LABELS, fontSize), onClick = { choice = Choice.FONT })
                    ValueRow(tr("Speak by voice", "음성으로 말하기"), voiceLanguagesLabel(voiceLanguages), onClick = { choice = Choice.VOICE })
                    SwitchRow(tr("Read answers aloud", "답 소리 내어 읽기"), tr("Reads answers and questions aloud. Quiet while the phone is on silent or vibrate.", "답과 질문을 읽어 줘요. 무음이나 진동일 때는 읽지 않아요."), readAloud) { v -> scope.launch { settings.setReadAloud(v) } }
                }

                Section(tr("Your data", "내 데이터"))
                Group {
                    SubRow(
                        tr("Manage memory", "메모리 관리"),
                        if (memory.enabled) tr("${memory.count} things remembered", "기억하고 있는 것 ${memory.count}개") else tr("Off · ${memory.count} things remembered", "꺼짐 · 기억하고 있는 것 ${memory.count}개"),
                        onClick = onOpenMemory,
                        first = true,
                    )
                    SubRow(tr("Storage and shortcuts", "저장 공간과 바로 하기"), tr("See what takes space, clear it, manage learned shortcuts", "무엇이 공간을 쓰는지 보고 비우기, 배운 바로 하기 관리"), onClick = onOpenStorage)
                    RowDivider(false)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable(role = Role.Button) { deleteAllDialog = true }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(tr("Delete all chats and memory", "모든 대화와 기억 삭제"), fontSize = 15.sp, color = c.danger)
                    }
                }

                Spacer(Modifier.height(18.dp))
                Group {
                    SubRow(tr("More settings", "더 많은 설정"), tr("Speed, side button, chat history, notifications", "속도, 측면 버튼, 대화 기록, 알림"), onClick = { page = SettingsPage.MORE }, first = true)
                    SubRow(tr("Privacy", "개인정보"), tr("What I read, what I send, what stays on your phone", "무엇을 읽고, 보내고, 폰에 두는지"), onClick = { page = SettingsPage.PRIVACY })
                    SubRow(tr("Open-source licenses", "오픈소스 라이선스"), tr("Libraries bundled in this app", "이 앱에 들어 있는 라이브러리"), onClick = { page = SettingsPage.LICENSES })
                }
                Text(
                    tr("Version", "버전") + " " + BuildConfig.VERSION_NAME, Modifier.fillMaxWidth().padding(top = 18.dp),
                    fontSize = 12.5.sp, color = c.textSub, textAlign = TextAlign.Center,
                )
            }
            SettingsPage.AI -> Page(tr("Your AI", "내 AI"), { page = SettingsPage.MAIN }) {
                AccountCard(settings, http, account, scope = scope, onAccountChanged = onAccountChanged)
                Section(tr("How it thinks", "생각하는 방식"))
                Group {
                    // An OpenAI-compatible server has no default to follow: until one is picked there is nothing to show.
                    val modelValue = when {
                        model.isBlank() -> tr("Choose", "골라 주세요")
                        modelAuto && account.mode != AuthMode.COMPATIBLE -> tr("Auto · ", "자동 · ") + modelDisplayName(model)
                        else -> modelDisplayName(model)
                    }
                    ValueRow(tr("Default model", "기본 모델"), modelValue, onClick = onOpenModelSheet, first = true)
                    if (ModelProviders.supportsFast(account.mode)) SwitchRow(FAST_MODE_LABEL, tr("Faster answers, uses your plan or credits faster", "답이 빨라지고 요금제나 크레딧을 더 빨리 써요"), fast) { v -> scope.launch { settings.setFastMode(v) } }
                    ValueRow(REASONING_EFFORT_LABEL, EFFORT_OPTIONS.first { it.first == effort }.second, onClick = onOpenModelSheet)
                    SwitchRow(tr("Web search", "웹 검색"), tr("Looks things up on the web when needed and shows sources", "필요하면 웹에서 찾아보고 출처를 보여줘요"), webSearch) { v -> scope.launch { settings.setWebSearch(v) } }
                    SwitchRow(tr("Free pilot for simple steps", "간단한 단계는 무료 파일럿으로"), tr("With a Gemini key, Google's free decision model takes the obvious taps. Faster and cheaper.", "Gemini 키가 있으면 구글의 무료 결정 모델이 뻔한 탭을 맡아요. 더 빠르고 저렴해요."), pilotOn) { v -> scope.launch { settings.setPilot(v) } }
                    ValueRow(tr("Screen content sent to the model", "모델에 보내는 화면 내용"), label(SCREEN_LABELS, screenContent), onClick = { choice = Choice.SCREEN })
                }
            }
            SettingsPage.MORE -> Page(tr("More settings", "더 많은 설정"), { page = SettingsPage.MAIN }) {
                Section(tr("Phone control", "폰 조작"))
                Group {
                    SwitchRow(
                        tr("AI safety check", "AI 안전 검사"),
                        tr("The AI judges from the screen whether a step pays, sends or deletes, and asks you then. Off: keyword checks only", "AI가 조작하면서 화면을 보고 결제·전송·삭제인지 직접 판단해 그때 확인을 받아요. 끄면 키워드 검사만 해요"),
                        riskJudge,
                        first = true,
                    ) { v -> scope.launch { settings.setRiskJudge(v) } }
                    ValueRow(tr("Press and hold side button", "측면 버튼 길게 누르기"), label(ASSIST_LABELS, assistAction), onClick = { choice = Choice.ASSIST })
                    ValueRow(tr("Control speed", "조작 속도"), label(SPEED_LABELS, speed), onClick = { choice = Choice.SPEED })
                    var pointOn by remember { mutableStateOf(com.phoneuse.service.PointPicker.allowed(context)) }
                    SwitchRow(
                        tr("Point and ask", "가리켜서 묻기"),
                        tr("In the assistant sheet, tap Point, then tap what you mean on screen", "어시스턴트 창에서 가리키기를 누르고 화면에서 말하려는 것을 눌러요"),
                        pointOn,
                    ) { v -> pointOn = v; com.phoneuse.service.PointPicker.allow(context, v) }
                    ValueRow(tr("On the unfolded screen", "펼친 화면에서"), label(UNFOLDED_LABELS, unfolded), onClick = { choice = Choice.UNFOLDED })
                }

                Section(tr("Memory and history", "기억과 기록"))
                Group {
                    SwitchRow(tr("Use memory", "기억 사용"), tr("Uses what it remembered when answering", "답할 때 기억해 둔 것을 참고해요"), memory.enabled, first = true) { v -> scope.launch { settings.setMemoryEnabled(v) } }
                    SwitchRow(
                        tr("Remember from chats automatically", "대화에서 자동으로 기억"),
                        tr("Saves new things you share, like family, places and tastes", "가족, 장소, 취향처럼 새로 알려준 것을 저장해요"),
                        memory.autoRemember,
                        enabled = memory.enabled,
                    ) { v -> scope.launch { settings.setAutoRemember(v) } }
                    ValueRow(tr("Keep chat history", "대화 기록 보관"), label(RETENTION_LABELS, retention), onClick = { choice = Choice.RETENTION })
                    ValueRow(
                        tr("Export chats", "대화 내보내기"),
                        if (exporting) tr("Saving…", "저장 중…") else "JSON",
                        onClick = {
                            if (exporting) return@ValueRow
                            exporting = true
                            scope.launch {
                                val message = try {
                                    val file = onExport()
                                    tr("Saved to Downloads · $file", "다운로드 폴더에 저장했어요 · $file")
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    tr("Couldn't export", "내보내지 못했어요")
                                } finally {
                                    exporting = false
                                }
                                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                            }
                        },
                    )
                }

                Section(tr("Notifications", "알림"))
                Group {
                    SubRow(tr("Notification summary", "알림 요약"), tr("Sorts incoming notifications into replies, money and parcels", "받은 알림을 답장 필요 · 돈 · 택배로 묶어 봐요"), onClick = onOpenDigest, first = true)
                    SwitchRow(UnderstandText.TITLE, UnderstandText.subtitle(account.mode), understand) { v ->
                        scope.launch { UnderstandScheduler.setEnabled(context, v) }
                    }
                    ValueRow(tr("Daily summary", "오늘 요약 받기"), summaryLabel(summaryMinute), onClick = { choice = Choice.SUMMARY }, mono = summaryMinute >= 0)
                    ValueRow(tr("Quiet hours", "방해하지 않는 시간"), quietLabel(quiet), onClick = { choice = Choice.QUIET }, mono = quiet.on)
                }

                Section(tr("Voice and testing", "음성과 진단"))
                Group {
                    ValueRow(tr("Dictation wait time", "받아쓰기 대기 시간"), label(DICTATION_WAIT_LABELS, dictationWait), onClick = { choice = Choice.DICTATION_WAIT }, first = true)
                    com.phoneuse.ui.voice.VoicePackSetting { title, sub, on, change -> SwitchRow(title, sub, on, onChange = change) }
                    com.phoneuse.voice.AlarmVoiceSetting { enabled, change ->
                        SwitchRow(tr("Voice approval for alarms", "알람 음성 승인"),
                            tr("Reads alarms aloud, then listens for “approve alarm” or “cancel” for 5 seconds. Anyone nearby could answer. Requires offline speech and the phone speaker.",
                                "알람을 읽고 5초간 ‘알람 승인’ 또는 ‘취소’를 들어요. 주변 사람도 답할 수 있어요. 기기 내 음성 인식과 휴대전화 스피커가 필요해요."), enabled, onChange = change)
                    }
                    SwitchRow(tr("Show diagnostic controls", "진단 도구 표시"),
                        tr("Record masked tool details for new steps and preview one run before saving.", "새 단계의 도구 정보를 가려서 기록하고 한 작업씩 미리 보고 저장해요."), diagnosticControls) {
                        com.phoneuse.chat.setDiagnostics(context, it)
                        diagnosticControls = it
                    }
                }
            }
        }
    }

    if (themeDialog) {
        AlertDialog(
            onDismissRequest = { themeDialog = false },
            containerColor = c.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text(tr("Theme", "테마"), fontSize = 18.sp, fontWeight = FontWeight.Medium, color = c.text) },
            text = {
                Column {
                    for ((mode, label) in THEME_OPTIONS) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(selected = mode == theme, role = Role.RadioButton) {
                                    scope.launch { settings.setThemeMode(mode) }
                                    themeDialog = false
                                }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PuRadio(mode == theme)
                            Spacer(Modifier.width(12.dp))
                            Text(label, fontSize = 15.sp, color = c.text)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { themeDialog = false }) { Text(tr("Close", "닫기"), color = c.text) }
            },
        )
    }
    choice?.let { open ->
        val close = { choice = null }
        when (open) {
            Choice.RETENTION -> ChoiceDialog(
                tr("Keep chat history", "대화 기록 보관"), RETENTION_LABELS, retention, close,
                note = tr("Chats older than this, counted from the last message, are cleared every day. Deleted chats can't be restored.", "마지막 대화 뒤로 이 기간이 지난 대화는 매일 정리돼요. 지운 대화는 되돌릴 수 없어요."),
            ) { v ->
                scope.launch {
                    val shorter = v > 0 && (retention <= 0 || v < retention)
                    val count = if (shorter) countExpired(v) else 0
                    if (count > 0) shorten = v to count else settings.setRetentionDays(v)
                }
            }
            Choice.ASSIST -> ChoiceDialog(
                tr("Press and hold side button", "측면 버튼 길게 누르기"), ASSIST_LABELS, assistAction, close,
                note = tr("‘Ideas for this screen’ sends the text on screen to a light model, which suggests things to do. Nothing happens before you press.", "‘이 화면으로 할 일’은 지금 화면의 글자를 가벼운 모델에 보내 할 만한 일을 골라 줘요. 누르기 전에는 아무것도 하지 않아요."),
            ) { v -> scope.launch { settings.setAssistAction(v) } }
            Choice.SPEED -> ChoiceDialog(
                tr("Control speed", "조작 속도"), SPEED_LABELS, speed, close,
                note = tr("How long it waits for the screen to change. If it keeps mis-tapping on a slow phone or app, try ‘Slow’.", "화면이 바뀌기를 기다리는 시간이에요. 느린 폰이나 앱에서 자꾸 헛누르면 ‘천천히’로 바꿔 보세요."),
            ) { v -> scope.launch { settings.setControlSpeed(v) } }
            Choice.SUMMARY -> ChoiceDialog(
                tr("Daily summary", "오늘 요약 받기"), SUMMARY_OPTIONS.map { it to summaryLabel(it) }, summaryMinute, close,
                note = tr("Counts the day's notifications as replies, money and parcels.", "하루 동안 온 알림을 답장 필요 · 돈 · 택배로 세어 알려줘요."),
            ) { v -> scope.launch { settings.setSummaryMinute(v) } }
            Choice.QUIET -> ChoiceDialog(
                tr("Quiet hours", "방해하지 않는 시간"), QUIET_OPTIONS.map { it to quietLabel(it) }, if (quiet.on) quiet else QUIET_OPTIONS.first(), close,
                note = tr("During this time, DoThis bot notifications arrive without sound or vibration.", "이 시간에는 DoThis bot 알림이 소리와 진동 없이 와요."),
            ) { v -> scope.launch { settings.setQuietHours(v) } }
            Choice.FONT -> ChoiceDialog(tr("Text size", "글자 크기"), FONT_LABELS, fontSize, close) { v -> scope.launch { settings.setFontSize(v) } }
            Choice.UNFOLDED -> ChoiceDialog(tr("On the unfolded screen", "펼친 화면에서"), UNFOLDED_LABELS, unfolded, close) { v -> scope.launch { settings.setUnfoldedLayout(v) } }
            Choice.VOICE -> VoiceLanguagesDialog(voiceLanguages, close) { codes ->
                scope.launch { settings.setVoiceLanguage(VoiceLanguage.SYSTEM) }
                VoicePacks.choose(codes)
                VoicePacks.downloadFor(codes)
            }
            Choice.DICTATION_WAIT -> ChoiceDialog(
                tr("Dictation wait time", "받아쓰기 대기 시간"), DICTATION_WAIT_LABELS, dictationWait, close,
                note = tr("How long the mic waits for your first word. In the chat box and the floating panel it also waits this long through a pause.", "마이크가 첫마디를 기다리는 시간이에요. 채팅 입력창과 플로팅 패널에서는 말하다 멈췄을 때도 이만큼 기다려요."),
            ) { seconds -> scope.launch { settings.setDictationWaitSeconds(seconds) } }
            Choice.SCREEN -> ChoiceDialog(
                tr("Screen content sent to the model", "모델에 보내는 화면 내용"), SCREEN_LABELS, screenContent, close,
                note = tr("With ‘Text only’, no screenshots are sent, just the text and structure of the screen. Screens made only of images get harder to handle.", "‘글자만’이면 화면 캡처는 보내지 않고 화면의 글자와 구조만 보내요. 그림으로만 된 화면은 다루기 어려워져요."),
            ) { v -> scope.launch { settings.setScreenContent(v) } }
        }
    }
    if (confirmDialog) {
        ChoiceDialog(
            tr("When I ask you first", "먼저 물어볼 때"), CONFIRM_MODE_LABELS, confirmMode, { confirmDialog = false },
            note = tr(
                "Whatever you pick, I ask before payments, installs and security changes, and you type passwords and card numbers yourself. Routines ask as in Strict, except a message you set to send without confirming.",
                "무엇을 고르든 결제, 설치, 보안 변경 전에는 물어보고, 비밀번호와 카드 번호는 직접 입력해요. 루틴은 ‘확인 없이 보내기’로 정한 메시지 말고는 엄격하게 물어봐요.",
            ),
            subs = CONFIRM_MODE_NOTES,
        ) { v -> scope.launch { settings.setConfirmMode(v) } }
    }
    shorten?.let { (days, count) ->
        AlertDialog(
            onDismissRequest = { shorten = null },
            containerColor = c.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text(tr("Delete $count chats?", "대화 ${count}개를 지울까요?"), fontSize = 18.sp, fontWeight = FontWeight.Medium, color = c.text) },
            text = {
                Text(
                    tr("Shortening the retention to ‘${label(RETENTION_LABELS, days)}’ deletes $count older chats right away. This can't be undone.", "보관 기간을 ‘${label(RETENTION_LABELS, days)}’로 줄이면 그보다 오래된 대화 ${count}개가 바로 지워져요. 되돌릴 수 없어요."),
                    fontSize = 14.sp, lineHeight = 20.sp, color = c.textSub,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    shorten = null
                    scope.launch { settings.setRetentionDays(days) }
                }) { Text(tr("Delete and change", "지우고 바꾸기"), color = c.danger, fontWeight = FontWeight.Medium, fontSize = 15.sp) }
            },
            dismissButton = {
                TextButton(onClick = { shorten = null }) { Text(tr("Cancel", "취소"), color = c.text, fontSize = 15.sp) }
            },
        )
    }
    if (deleteAllDialog) {
        DeleteDialog(
            title = tr("Delete all chats and memory?", "모든 대화와 기억을 지울까요?"),
            body = tr("Saved chats and messages, memories, app tips, 'About me', notification history, routines and usage will all be deleted. ", "저장된 대화와 메시지, 기억, 앱 조작 요령, '나에 대해', 알림 기록, 루틴과 사용량이 전부 지워져요. ") +
                tr("This can't be undone. Sign-ins for connected services stay (you can disconnect them on the Connections screen).", "되돌릴 수 없어요. 연결한 서비스의 로그인은 남아요(연결 화면에서 끊을 수 있어요)."),
            confirm = tr("Delete all", "모두 삭제"),
            onConfirm = {
                deleteAllDialog = false
                scope.launch {
                    val line = onDeleteAll()
                    Toast.makeText(context, line, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { deleteAllDialog = false },
        )
    }
    if (styleDialog) {
        StyleDialog(memory.personalization, onSave = { p -> scope.launch { settings.setPersonalization(p) } }, onDismiss = { styleDialog = false })
    }
    if (aboutDialog) {
        AboutDialog(memory.personalization.about, onSave = { text ->
            scope.launch { settings.setPersonalization(memory.personalization.copy(about = text)) }
        }, onDismiss = { aboutDialog = false })
    }
}

/** Settings "Confirmations" (see agent ConfirmPolicy): each mode's name, and its one line under it. */
private val CONFIRM_MODE_LABELS: List<Pair<ConfirmMode, String>>
    get() = listOf(
        ConfirmMode.AUTO to tr("Auto", "자동"),
        ConfirmMode.STRICT to tr("Strict", "엄격"),
        ConfirmMode.FULL_ACCESS to tr("Full Access", "전체 허용"),
    )

private val CONFIRM_MODE_NOTES: List<Pair<ConfirmMode, String>>
    get() = listOf(
        ConfirmMode.AUTO to tr("Asks before payments, installs and messages, and before deleting what you didn't ask for", "결제, 앱 설치, 메시지 전송, 그리고 요청하지 않은 삭제 전에 물어봐요"),
        ConfirmMode.STRICT to tr("Asks before anything that sends, deletes, pays or changes", "보내기, 삭제, 결제, 변경 전에는 모두 물어봐요"),
        ConfirmMode.FULL_ACCESS to tr("Never asks, except payments and installs", "결제와 앱 설치 말고는 묻지 않아요"),
    )

/** What the settings screen shows and changes about memory and personalization. */
data class MemorySettings(
    val enabled: Boolean = true,
    val autoRemember: Boolean = true,
    val count: Int = 0,
    val personalization: Personalization = Personalization(),
)

/** Board Settings' sub line, e.g. "‘지민님’ · 존댓말 · 짧게". */
fun styleSummary(p: Personalization): String =
    listOfNotNull(
        p.callName.trim().takeIf { it.isNotEmpty() }?.let { "‘$it’" },
        if (p.polite) tr("Formal", "존댓말") else tr("Casual", "반말"),
        p.length.label,
    ).joinToString(" · ")

@Composable
private fun SubRow(title: String, sub: String, onClick: () -> Unit, first: Boolean = false) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text)
            Text(sub, fontSize = 12.5.sp, color = c.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text("›", fontSize = 13.5.sp, color = c.textSub)
    }
}

@Composable
private fun DialogField(value: String, onChange: (String) -> Unit, placeholder: String, minHeight: Dp, singleLine: Boolean, label: String) {
    val c = pu
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .border(1.dp, c.inputBorder, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty()) Text(placeholder, fontSize = 15.sp, color = c.textSub)
        BasicTextField(
            value,
            onChange,
            singleLine = singleLine,
            textStyle = TextStyle(fontFamily = AppFont, fontSize = 15.sp, lineHeight = 22.sp, color = c.text),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

@Composable
private fun StyleDialog(initial: Personalization, onSave: (Personalization) -> Unit, onDismiss: () -> Unit) {
    val c = pu
    var name by rememberSaveable { mutableStateOf(initial.callName) }
    var polite by rememberSaveable { mutableStateOf(initial.polite) }
    var length by rememberSaveable { mutableStateOf(initial.length) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(22.dp),
        title = { Text(tr("Tone and name", "말투와 호칭"), fontSize = 18.sp, fontWeight = FontWeight.Medium, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Name to call you", "부를 이름"), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = c.textSub)
                DialogField(name, { name = it.take(30) }, tr("e.g. Alex", "예: 지민님"), 48.dp, singleLine = true, label = tr("Name to call you", "부를 이름"))
                Text(tr("Tone", "말투"), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = c.textSub)
                Segmented(listOf(true to tr("Formal", "존댓말"), false to tr("Casual", "반말")), polite, { polite = it })
                Text(tr("Answer length", "답 길이"), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = c.textSub)
                Segmented(AnswerLength.entries.map { it to it.label }, length, { length = it })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(initial.copy(callName = name.trim(), polite = polite, length = length))
                onDismiss()
            }) { Text(tr("Save", "저장"), color = c.text, fontWeight = FontWeight.Medium, fontSize = 15.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Cancel", "취소"), color = c.text, fontSize = 15.sp) }
        },
    )
}

@Composable
private fun AboutDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val c = pu
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(22.dp),
        title = { Text(tr("Tell me about you", "나에 대해 알려주기"), fontSize = 18.sp, fontWeight = FontWeight.Medium, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Always used when answering. Write only what you want me to know, like your job, where you live or your interests.", "답할 때 늘 참고해요. 직업, 사는 곳, 관심사처럼 알려주고 싶은 것만 써 주세요."), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub)
                DialogField(
                    text,
                    { text = it.take(Personalization.ABOUT_MAX) },
                    tr("e.g. I work as a developer in Seattle. I hike on weekends.", "예: 판교에서 개발자로 일해요. 주말엔 등산을 다녀요."),
                    140.dp,
                    singleLine = false,
                    label = tr("About you", "나에 대해"),
                )
                Text(
                    "${text.length} / ${Personalization.ABOUT_MAX}",
                    Modifier.fillMaxWidth(),
                    style = MonoStyle,
                    fontSize = 12.sp,
                    color = c.textSub,
                    textAlign = TextAlign.End,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(text.trim())
                onDismiss()
            }) { Text(tr("Save", "저장"), color = c.text, fontWeight = FontWeight.Medium, fontSize = 15.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(tr("Cancel", "취소"), color = c.text, fontSize = 15.sp) }
        },
    )
}


@Composable
private fun AccountCard(
    settings: SettingsStore,
    http: OkHttpClient,
    account: AccountInfo,
    scope: CoroutineScope,
    onAccountChanged: () -> Unit,
) {
    val c = pu
    val context = LocalContext.current
    var loginJob by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // The AI being looked at. Looking changes nothing: the one in use ([account].mode) stays until a key is saved,
    // a sign-in is done or "Use" is tapped, so a look at another one costs nobody their Pro or their free tasks.
    var shown by rememberSaveable(account.mode) { mutableStateOf(account.mode) }
    var keyText by remember(shown) { mutableStateOf("") }
    var keySaved by remember(shown) { mutableStateOf(false) }
    // What is kept for [shown], to tell a key that is there from one being typed.
    var keptKey by remember(shown) { mutableStateOf("") }
    var signingOut by remember { mutableStateOf(false) }
    var planWelcome by rememberSaveable { mutableStateOf(false) }
    val planStore = remember(settings) { com.phoneuse.auth.SettingsPlanStore(settings) }
    val savedAccounts by androidx.compose.runtime.produceState(emptyList<com.phoneuse.auth.PlanRegistration>(), account, loginJob) {
        // Off the main thread: reading them decrypts with the Keystore.
        value = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { planStore.registrations() } }.getOrDefault(value)
    }
    // Read again when the bot has just saved a key it fetched.
    val fetched by com.phoneuse.app.KeySetup.state.collectAsState()
    LaunchedEffect(shown, fetched.phase == com.phoneuse.app.KeySetup.Phase.DONE) {
        keptKey = settings.providerKey(shown).first()
        keyText = keptKey
        keySaved = false
    }
    val openUsage = {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(com.phoneuse.auth.PlanConfig.MANAGE_USAGE_URL))) }
        Unit
    }
    // [chosen] null registers a new account; [consent] asks the signed-in account for the plan permission again.
    val startSignIn: (com.phoneuse.auth.PlanRegistration?, Boolean) -> Unit = { chosen, consent ->
        error = null
        loginJob = scope.launch {
            try {
                val current = if (consent) planStore.load() else null
                val selected = current?.let { com.phoneuse.auth.PlanRegistration(it.clientId, it.subject, it.email) } ?: chosen
                val signed = com.phoneuse.auth.PlanLogin(http, planStore).login(selected, consent, current?.idToken) { url ->
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (e: ActivityNotFoundException) {
                        // Ends the sign-in now; otherwise it waits for a callback that can't come until the loopback times out.
                        throw com.phoneuse.auth.AuthException(tr("Couldn't open the browser", "브라우저를 열 수 없어요"))
                    }
                }
                // A run that started while the browser was up (a routine) doesn't go on under the new sign-in.
                if (account.chatGptSignedIn) com.phoneuse.app.AppGraph.runner.stop()
                // Signing in is the choice: now ChatGPT is the AI in use.
                settings.setAuthMode(AuthMode.CHATGPT)
                onAccountChanged()
                if (signed.canUsePlan && settings.claimPlanWelcome()) planWelcome = true
                Toast.makeText(context, tr("Signed in", "로그인했어요"), Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: com.phoneuse.auth.AuthException) {
                error = e.message ?: tr("Couldn't sign in. Please try again.", "로그인하지 못했어요. 다시 시도해 주세요.")
            } catch (e: Exception) {
                error = tr("Couldn't sign in. Please try again.", "로그인하지 못했어요. 다시 시도해 주세요.")
            } finally {
                loginJob = null
            }
        }
    }

    if (planWelcome) {
        AlertDialog(
            onDismissRequest = { planWelcome = false },
            containerColor = c.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text(tr("You're using your ChatGPT plan", "ChatGPT 요금제를 사용하고 있어요"), fontSize = 18.sp, fontWeight = FontWeight.Medium, color = c.text) },
            text = {
                Text(
                    tr("Eligible AI requests in this app use your ChatGPT plan. You can manage usage in ChatGPT settings. ", "이 앱의 AI 요청은 ChatGPT 요금제를 사용해요. 사용량은 ChatGPT 설정에서 관리할 수 있어요. ") + backgroundUseNote(),
                    fontSize = 14.sp, lineHeight = 20.sp, color = c.text2,
                )
            },
            confirmButton = { TextButton(onClick = { planWelcome = false }) { Text(tr("Got it", "확인"), color = c.text, fontSize = 15.sp) } },
            dismissButton = { TextButton(onClick = openUsage) { Text(tr("Manage usage", "사용량 관리"), color = c.textSub, fontSize = 15.sp) } },
        )
    }

    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .pane(shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val look: (AuthMode) -> Unit = { mode -> shown = mode }
        val use: (AuthMode) -> Unit = { mode ->
            scope.launch {
                // A run on the AI being left doesn't go on under the new one.
                com.phoneuse.app.AppGraph.runner.stop()
                settings.setAuthMode(mode)
                onAccountChanged()
            }
        }
        val looking = shown != account.mode
        // OpenAI on the first row, the other providers (each with its own API key) on the second.
        Segmented(
            listOf(AuthMode.CHATGPT to tr("ChatGPT subscription", "ChatGPT 구독"), AuthMode.API_KEY to tr("OpenAI API key", "OpenAI API 키")),
            shown,
            look,
        )
        Segmented(
            listOf(AuthMode.CLAUDE, AuthMode.GROK, AuthMode.GEMINI).map { it to ModelProviders.label(it) } +
                (AuthMode.COMPATIBLE to tr("Other", "기타")),
            shown,
            look,
        )
        if (looking) {
            Text(
                tr("Just looking: you're still on ", "둘러보는 중이에요. 지금 쓰는 AI: ") + ModelProviders.label(account.mode) +
                    tr(". Nothing changes until you save a key, sign in or tap Use.", ". 키를 저장하거나 로그인하거나 '사용'을 누르기 전에는 바뀌지 않아요."),
                fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
            )
        }
        when (shown) {
            AuthMode.CHATGPT -> {
                if (loginJob != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = c.text, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(tr("Approve in the browser on this phone, then return here. If access is denied, check the account and workspace.", "이 기기의 브라우저에서 승인 후 앱으로 돌아오세요. 접근이 거부되면 계정과 워크스페이스를 확인해 주세요."), Modifier.weight(1f), fontSize = 14.sp, color = c.text2)
                        PuButton(tr("Cancel", "취소"), { loginJob?.cancel() }, kind = ButtonKind.OUTLINE, height = 40.dp, radius = 12.dp, fontSize = 14)
                    }
                } else if (account.chatGptSignedIn) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("ChatGPT account", "ChatGPT 계정"), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.text)
                            Text(account.email ?: tr("Signed in", "로그인됨"), fontSize = 12.5.sp, color = c.textSub)
                            if (account.planEnabled) {
                                Text(
                                    tr("Using ChatGPT plan · Manage usage", "ChatGPT 요금제 사용 중 · 사용량 관리"),
                                    Modifier.clickable { openUsage() },
                                    fontSize = 12.5.sp, color = c.textSub, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                                )
                            }
                            Text(
                                tr("Use a different account", "다른 계정 사용"),
                                Modifier
                                    .clickable(enabled = !signingOut, role = Role.Button) {
                                        // Like Sign out, a run holding this sign-in stops. The sign-in itself stays
                                        // until the new one is done, and if that fails or is cancelled (PlanLogin).
                                        com.phoneuse.app.AppGraph.runner.stop()
                                        startSignIn(null, false)
                                    }
                                    .padding(vertical = 6.dp),
                                fontSize = 12.5.sp, color = c.textSub, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                            )
                        }
                        PuButton(tr("Sign out", "로그아웃"), {
                            signingOut = true
                            // Not tied to this screen: the revocation ends in bounded time and its outcome must reach the user.
                            scope.launch(NonCancellable) {
                                // A run still holding the old sign-in stops; its refresh no longer saves back
                                // over an emptied store either (PlanAuth).
                                com.phoneuse.app.AppGraph.runner.stop()
                                // The account's registration stays, so signing in again does not register it again.
                                val confirmed = com.phoneuse.auth.PlanAuth(planStore, com.phoneuse.auth.PlanTokenClient(http)).signOut()
                                signingOut = false
                                onAccountChanged()
                                if (!confirmed) {
                                    val notice = tr(
                                        "Signed out on this phone, but OpenAI didn't confirm it ended the session. You can disconnect the app in ChatGPT Settings.",
                                        "이 폰에서는 로그아웃했지만 OpenAI에서 세션 종료를 확인하지 못했어요. ChatGPT 설정에서 앱 연결을 해제할 수 있어요.",
                                    )
                                    error = notice
                                    Toast.makeText(context, notice, Toast.LENGTH_LONG).show()
                                }
                            }
                        }, kind = ButtonKind.OUTLINE, height = 40.dp, radius = 12.dp, enabled = !signingOut, loading = signingOut, fontSize = 14)
                    }
                    if (!account.planEnabled) {
                        // Declined or not granted: the sign-in stays, and the choice is this or an API key above.
                        Text(
                            tr("ChatGPT plan use isn't allowed for this sign-in. Allow it, or choose an API key above.", "이 로그인은 ChatGPT 요금제 사용이 허용되지 않았어요. 허용하거나 위에서 API 키를 선택해 주세요."),
                            fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
                        )
                        PuButton(tr("Allow ChatGPT plan use", "ChatGPT 요금제 사용 허용"), { startSignIn(null, true) }, Modifier.fillMaxWidth(), enabled = !signingOut)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(tr("ChatGPT account", "ChatGPT 계정"), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.text)
                        Text(tr("Use your ChatGPT plan: the AI requests of this app use the usage included in your ChatGPT plan, managed in ChatGPT settings. You sign in in the browser.", "ChatGPT 요금제 사용: 이 앱의 AI 요청은 ChatGPT 요금제에 포함된 사용량을 쓰고, ChatGPT 설정에서 관리해요. 브라우저에서 로그인해요.") + " " + backgroundUseNote(), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub)
                    }
                    // A saved account signs in under its own registration; any other account registers its own.
                    for (saved in savedAccounts) {
                        PuButton(tr("Continue with ChatGPT", "ChatGPT로 계속하기") + " · " + saved.label(savedAccounts), { startSignIn(saved, false) }, Modifier.fillMaxWidth())
                    }
                    if (savedAccounts.isEmpty()) {
                        PuButton(tr("Continue with ChatGPT", "ChatGPT로 계속하기"), { startSignIn(null, false) }, Modifier.fillMaxWidth())
                    } else {
                        PuButton(tr("Use a different ChatGPT account", "다른 ChatGPT 계정 사용"), { startSignIn(null, false) }, Modifier.fillMaxWidth(), kind = ButtonKind.OUTLINE)
                    }
                    // The consent page says this for every app registered through the open-source flow.
                    Text(
                        tr("This app registers itself with OpenAI the first time you sign in, so OpenAI's consent page may say it hasn't verified this app. Continue only if you trust it.", "이 앱은 처음 로그인할 때 OpenAI에 직접 등록해서, OpenAI 동의 화면에 이 앱이 검증되지 않았다고 나올 수 있어요. 믿을 수 있는 경우에만 계속해 주세요."),
                        fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
                    )
                }
                if (looking && account.chatGptSignedIn && account.planEnabled && loginJob == null) {
                    PuButton(tr("Use my ChatGPT plan", "내 ChatGPT 요금제 사용"), { use(AuthMode.CHATGPT) }, Modifier.fillMaxWidth(), enabled = !signingOut)
                }
                error?.let { Text(it, fontSize = 12.5.sp, color = c.danger) }
            }
            AuthMode.COMPATIBLE -> {
                // On our AI (the free tries): the way to free, unlimited tasks is the person's own key; the bot fetches it.
                val ours = HostedPlan.isHosted(account.compatibleBaseUrl)
                val hosted = ours && !looking
                var other by remember { mutableStateOf(false) }
                if (looking && account.compatibleBaseUrl.isNotBlank()) {
                    // What is kept here is not in use: one tap goes back to it, and nothing was lost by looking away.
                    PuButton(
                        if (ours) tr("Use our AI", "우리 AI 사용") else tr("Use ", "사용: ") + com.phoneuse.app.CompatibleEndpoints.displayHost(account.compatibleBaseUrl),
                        { use(AuthMode.COMPATIBLE) }, Modifier.fillMaxWidth(),
                    )
                }
                if (hosted) {
                    Text(
                        tr("You're on our AI. Tasks on your own free Gemini key are free, always.", "지금은 우리 AI를 쓰고 있어요. 내 무료 Gemini 키로 하는 작업은 언제나 무료예요."),
                        fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
                    )
                    com.phoneuse.ui.setup.KeySetupButton()
                    if (!other) TextLink(tr("Connect another server", "다른 서버 연결하기"), { other = true })
                }
                if (!hosted || other) CompatibleServerFields(settings, account, scope, onAccountChanged)
            }
            AuthMode.API_KEY, AuthMode.CLAUDE, AuthMode.GROK, AuthMode.GEMINI -> {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val title = if (shown == AuthMode.API_KEY) tr("OpenAI API key", "OpenAI API 키") else ModelProviders.label(shown) + tr(" API key", " API 키")
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.text)
                    Text(tr("The key is stored encrypted on this device.", "키는 기기 안에 암호화해서 저장해요."), fontSize = 12.5.sp, color = c.textSub)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val fieldShape = RoundedCornerShape(14.dp)
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(fieldShape)
                            .border(1.dp, c.inputBorder, fieldShape)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (keyText.isEmpty()) Text(ModelProviders.keyHint(shown), fontSize = 15.sp, color = c.textSub)
                        BasicTextField(
                            keyText,
                            { keyText = it; keySaved = false },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                            textStyle = TextStyle(fontFamily = AppFont, fontSize = 15.sp, color = c.text),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    PuButton(if (keySaved) tr("Saved", "저장됨") else tr("Save", "저장"), {
                        scope.launch {
                            val entered = keyText.trim()
                            val mode = shown
                            settings.setProviderKey(mode, entered)
                            keptKey = settings.providerKey(mode).first()
                            keySaved = keptKey == entered && keyText.trim() == entered
                            // Saving a key is the choice. An emptied field only removes the key.
                            if (keySaved && entered.isNotEmpty() && account.mode != mode) {
                                com.phoneuse.app.AppGraph.runner.stop()
                                settings.setAuthMode(mode)
                            }
                            if (!keySaved) android.widget.Toast.makeText(context,
                                tr("Could not verify the saved key", "저장한 키를 확인하지 못했어요"), android.widget.Toast.LENGTH_SHORT).show()
                            onAccountChanged()
                        }
                    }, height = 44.dp, radius = 12.dp, fontSize = 14)
                }
                // No Gemini key yet: the bot can fetch one (the person signs in and taps Copy).
                if (shown == AuthMode.GEMINI && keyText.isBlank()) com.phoneuse.ui.setup.KeySetupButton()
                if (looking && keptKey.isNotBlank() && keyText.trim() == keptKey) {
                    PuButton(tr("Use ", "사용: ") + ModelProviders.label(shown), { use(shown) }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Settings for [AuthMode.COMPATIBLE]: a known server or any address, and its key (none for a local server). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CompatibleServerFields(settings: SettingsStore, account: AccountInfo, scope: CoroutineScope, onAccountChanged: () -> Unit) {
    val c = pu
    // Our own server (the free tasks) is not an address to look at or change.
    var urlText by remember { mutableStateOf(account.compatibleBaseUrl.takeUnless(com.phoneuse.app.HostedPlan::isHosted).orEmpty()) }
    var keyText by remember(account.mode) { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    var urlError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val kept = settings.compatibleBaseUrl.first()
        if (HostedPlan.isHosted(kept)) return@LaunchedEffect
        urlText = kept
        keyText = settings.providerKey(AuthMode.COMPATIBLE).first()
    }
    val preset = com.phoneuse.app.CompatibleEndpoints.PRESETS.firstOrNull { it.baseUrl == urlText.trim() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(tr("OpenAI-compatible API", "OpenAI 호환 API"), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.text)
        Text(
            tr(
                "Any server with an OpenAI-style API: pick one below or enter its address. The model must support tool calling. If it can't read images, set what is sent to the model to text only.",
                "OpenAI 방식 API를 쓰는 곳이면 연결할 수 있어요. 아래에서 고르거나 주소를 넣어 주세요. 모델이 도구 호출을 지원해야 해요. 이미지를 못 읽는 모델이면 '모델에 보내는 화면 내용'을 텍스트만으로 바꿔 주세요.",
            ),
            fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
        )
    }
    val (hosted, onPhone) = com.phoneuse.app.CompatibleEndpoints.PRESETS.partition { it.needsKey }
    for ((title, group) in listOf(tr("Online services", "온라인 서비스") to hosted, tr("On this phone", "이 폰에서 실행") to onPhone)) {
        Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = c.textSub)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (p in group) {
                val on = p == preset
                val chipShape = RoundedCornerShape(10.dp)
                Text(
                    p.name,
                    Modifier
                        .clip(chipShape)
                        .background(if (on) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                        .border(1.dp, if (on) c.accentBorder else c.inputBorder, chipShape)
                        .clickable(role = Role.Button) {
                            if (urlText != p.baseUrl) keyText = ""
                            urlText = p.baseUrl
                            saved = false
                            urlError = null
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    fontSize = 13.5.sp, color = if (on) c.accentText else c.text2,
                )
            }
        }
    }
    CompatibleField(urlText, { if (urlText != it) keyText = ""; urlText = it; saved = false; urlError = null }, "https://…/v1", secret = false)
    CompatibleField(
        keyText, { keyText = it; saved = false },
        if (preset?.needsKey == false) tr("API key (leave empty for a local server)", "API 키 (로컬 서버는 비워 두세요)") else tr("API key", "API 키"),
        secret = true,
    )
    urlError?.let { Text(it, fontSize = 12.5.sp, color = c.danger) }
    PuButton(if (saved) tr("Saved", "저장됨") else tr("Save", "저장"), {
        when (val parsed = com.phoneuse.app.CompatibleEndpoints.parse(urlText)) {
            is com.phoneuse.app.CompatibleEndpoints.Parsed.Ok -> scope.launch {
                val entered = keyText.trim()
                settings.saveCompatibleServer(parsed.baseUrl, entered)
                if (settings.compatibleCredentials() != (parsed.baseUrl to entered)) {
                    urlError = tr("Could not read back the saved server and key. Save again.", "저장한 서버와 키를 다시 읽지 못했어요. 다시 저장해 주세요.")
                    return@launch
                }
                urlText = parsed.baseUrl
                saved = true
                // Saving a server is the choice (looking at this tab was not).
                if (account.mode != AuthMode.COMPATIBLE) {
                    com.phoneuse.app.AppGraph.runner.stop()
                    settings.setAuthMode(AuthMode.COMPATIBLE)
                }
                onAccountChanged()
            }
            com.phoneuse.app.CompatibleEndpoints.Parsed.NeedsHttps -> urlError = tr(
                "Plain http works only for a server on this phone (localhost). Use https for other servers.",
                "http 주소는 이 폰 안의 서버(localhost)만 쓸 수 있어요. 다른 서버는 https 주소를 넣어 주세요.",
            )
            com.phoneuse.app.CompatibleEndpoints.Parsed.Invalid -> urlError =
                tr("Enter the server address, e.g. https://openrouter.ai/api/v1", "서버 주소를 넣어 주세요. 예: https://openrouter.ai/api/v1")
        }
    }, Modifier.fillMaxWidth(), height = 44.dp, radius = 12.dp, fontSize = 14)
    if (account.compatibleBaseUrl.isNotBlank() && !account.hasModel) {
        Text(
            tr("Next, choose a model from the model menu on the chat screen.", "이제 대화 화면의 모델 메뉴에서 모델을 골라 주세요."),
            fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
        )
    }
}

@Composable
private fun CompatibleField(value: String, onChange: (String) -> Unit, placeholder: String, secret: Boolean) {
    val c = pu
    val fieldShape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(fieldShape)
            .border(1.dp, c.inputBorder, fieldShape)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(placeholder, fontSize = 15.sp, color = c.textSub, maxLines = 1)
        BasicTextField(
            value,
            onChange,
            singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Uri, autoCorrectEnabled = false),
            textStyle = TextStyle(fontFamily = AppFont, fontSize = 15.sp, color = c.text),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The AI the bot thinks with, in a person's words, how much of it is used, and the one thing worth doing about it. */
@Composable
private fun AiCard(account: AccountInfo, onOpenAi: () -> Unit, onOpenUsage: () -> Unit) {
    val c = pu
    val hosted = account.mode == AuthMode.COMPATIBLE && HostedPlan.isHosted(account.compatibleBaseUrl)
    val ready = when (account.mode) {
        AuthMode.CHATGPT -> account.chatGptSignedIn && account.planEnabled
        AuthMode.COMPATIBLE -> account.compatibleBaseUrl.isNotBlank() && account.hasModel
        else -> account.hasApiKey
    }
    // Nothing chosen yet: the first tasks run on ours by themselves.
    val fresh = !ready && com.phoneuse.app.AppGraph.settings.noAiChosen.collectAsState(false).value
    val usage by HostedPlan.usage.collectAsState()
    val pro = hosted && usage?.plan == "pro"
    // Pro needs no key, until its month is used up.
    val key = !ready || (hosted && (!pro || usage?.let { it.used >= it.limit } == true))
    val (title, sub) = when {
        pro -> tr("Pro on our AI", "우리 AI로 프로") to tr("Nothing to set up. Just tell me what you need.", "설정할 건 없어요. 필요한 걸 말해 주세요.")
        fresh -> tr("Free tasks on our AI", "우리 AI로 무료 작업") to tr("Nothing to set up for the first ones. After that, your own free Gemini key keeps me going.", "처음 몇 번은 설정 없이 바로 돼요. 그다음은 내 무료 Gemini 키로 계속할 수 있어요.")
        !ready -> tr("No AI connected yet", "아직 연결한 AI가 없어요") to tr("I need one to think with. A free Gemini key does it.", "생각할 때 쓸 AI가 필요해요. 무료 Gemini 키면 충분해요.")
        hosted && (usage?.packTasks ?: 0) > 0 -> tr("Your tasks on our AI", "우리 AI로 내 작업") to tr("Nothing to set up. Just tell me what you need.", "설정할 건 없어요. 필요한 걸 말해 주세요.")
        hosted -> tr("Free tasks on our AI", "우리 AI로 무료 작업") to tr("With your own free Gemini key I can keep going.", "내 무료 Gemini 키를 넣으면 계속할 수 있어요.")
        account.mode == AuthMode.CHATGPT -> tr("Your ChatGPT plan", "내 ChatGPT 요금제") to (account.email ?: tr("Signed in", "로그인됨"))
        account.mode == AuthMode.COMPATIBLE -> tr("Your own server", "내 서버") to com.phoneuse.app.CompatibleEndpoints.displayHost(account.compatibleBaseUrl)
        else -> tr("Your own key", "내 키") + " · " + ModelProviders.label(account.mode) to tr("The key is stored encrypted on this device.", "키는 기기 안에 암호화해서 저장해요.")
    }
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).pane(shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = c.text)
            Text(sub, fontSize = 13.5.sp, lineHeight = 19.sp, color = c.textSub)
        }
        if (ready || fresh) UsageSummary(onOpenUsage)
        if (key) com.phoneuse.ui.setup.KeySetupButton()
        TextLink(
            if (key) tr("Use ChatGPT, Claude or another AI", "ChatGPT, Claude 등 다른 AI 쓰기") else tr("Change my AI", "AI 바꾸기"),
            onOpenAi, Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/** How much is used, with the bar; a tap opens Usage. */
@Composable
private fun UsageSummary(onOpenUsage: () -> Unit) {
    val c = pu
    val meter = rememberUsageMeter()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = tr("View usage", "사용량 보기"), onClick = onOpenUsage)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(meter?.let { UsageWords.title(it) } ?: tr("Usage", "사용량"), Modifier.weight(1f), fontSize = 14.sp, color = c.text)
            Text("›", fontSize = 13.5.sp, color = c.textSub)
        }
        if (meter?.fraction != null) UsageBar(meter, Modifier.fillMaxWidth(), height = 8.dp)
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        Modifier.padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 6.dp),
        fontSize = 12.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = pu.textSub,
    )
}

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().pane(shape),
        content = content,
    )
}

@Composable
private fun RowDivider(first: Boolean) {
    if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(pu.lineSoft))
}

/** A row with its current value on the right; [sub] goes under the title, [dot] before the value, [mono] for times. */
@Composable
private fun ValueRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    first: Boolean = false,
    sub: String? = null,
    dot: Color? = null,
    mono: Boolean = false,
) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text)
            if (sub != null) Text(sub, fontSize = 12.5.sp, color = c.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(dot))
            Spacer(Modifier.width(6.dp))
        }
        Text(value, style = if (mono) MonoStyle else TextStyle.Default, fontSize = 13.5.sp, color = c.textSub)
        Text(" ›", fontSize = 13.5.sp, color = c.textSub)
    }
}

/** Said wherever the ChatGPT plan is offered: a routine runs on its own schedule, with nobody tapping. */
private fun backgroundUseNote(): String =
    tr("Routines can also run in the background and use your plan without you tapping anything.", "루틴은 백그라운드에서도 실행되어 직접 누르지 않아도 요금제를 사용할 수 있어요.")

/** One settings page: the title with the way back, and its groups below. */
@Composable
private fun Page(title: String, onBack: () -> Unit, scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom))) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(PuIcons.Back, tr("Back", "뒤로"), onBack)
            Text(title, Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.Medium, color = pu.text, textAlign = TextAlign.Center)
            Spacer(Modifier.width(44.dp))
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
            content = content,
        )
    }
}

/** The privacy policy, and above it the switch for counting steps. The first run opens it too. */
@Composable
internal fun PrivacyPage(onBack: () -> Unit) {
    val context = LocalContext.current
    Page(tr("Privacy", "개인정보"), onBack) {
        if (Stats.available) {
            val allowed by Stats.allowed.collectAsState()
            Group {
                SwitchRow(
                    tr("Share usage counts to help improve the app", "사용 횟수를 공유해 앱 개선 돕기"),
                    tr("Like “first task done”, so I can get better. Never your screen or your words.", "“첫 작업 완료” 같은 단계예요. 더 나아지는 데 써요. 화면이나 하신 말은 절대 세지 않아요."),
                    checked = allowed == true, first = true,
                ) { Stats.allow(context, it) }
            }
            Spacer(Modifier.height(10.dp))
        }
        PrivacyText()
    }
}

/** Each permission with what it is for and the way to grant it. */
@Composable
private fun PermissionRows(permissions: List<PermissionStatus>) {
    val context = LocalContext.current
    // Accessibility opens only after Google Play's prominent disclosure (ControlSheet).
    Group {
        permissions.forEachIndexed { i, p ->
            PermissionRow(p, first = i == 0) {
                when {
                    p.key == PermissionKey.ACCESSIBILITY && !p.granted -> ControlGate.whenOn { }
                    p.key == PermissionKey.NOTIFICATION_ACCESS -> NotificationGate.ask(context) { Permissions.open(context, p.key) }
                    else -> Permissions.open(context, p.key)
                }
            }
        }
    }
    // Some payment and banking apps refuse to open while the bot is on: one tap switches it off for now.
    val on by com.phoneuse.service.PhoneUseAccessibilityService.connected.collectAsState()
    if (on) {
        Spacer(Modifier.height(10.dp))
        Group {
            SubRow(
                tr("A payment app won't open?", "결제 앱이 안 열리나요?"),
                tr("Some refuse to work while I'm switched on. Tap to switch me off for now; switch me on again here afterwards.", "제가 켜져 있으면 안 열리는 앱이 있어요. 누르면 잠시 꺼져요. 끝나면 여기서 다시 켜 주세요."),
                { com.phoneuse.service.PayBreak.pause(context) },
                first = true,
            )
        }
    }
}

/**
 * A choice list in a dialog: picking one saves it and closes; [note] explains the setting under the title, and
 * [subs] gives an option a line of its own under its label.
 */
@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onDismiss: () -> Unit,
    note: String? = null,
    subs: List<Pair<T, String>> = emptyList(),
    onSelect: (T) -> Unit,
) {
    val c = pu
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(22.dp),
        title = { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = c.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (note != null) {
                    Text(note, Modifier.padding(bottom = 8.dp), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub)
                }
                for ((value, label) in options) {
                    val sub = subs.firstOrNull { it.first == value }?.second
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .then(if (sub == null) Modifier.height(48.dp) else Modifier.heightIn(min = 56.dp))
                            .clip(RoundedCornerShape(12.dp))
                            .selectable(selected = value == selected, role = Role.RadioButton) {
                                onSelect(value)
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp, vertical = if (sub == null) 0.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PuRadio(value == selected)
                        Spacer(Modifier.width(12.dp))
                        if (sub == null) {
                            Text(label, fontSize = 15.sp, color = c.text)
                        } else {
                            Column {
                                Text(label, fontSize = 15.sp, color = c.text)
                                Text(sub, fontSize = 12.5.sp, lineHeight = 17.sp, color = c.textSub)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(tr("Close", "닫기"), color = c.text) }
        },
    )
}

/**
 * The languages they speak: any, told apart while they speak, or only the ones picked. Save says what the voices still
 * missing would take, and gets them.
 */
@Composable
private fun VoiceLanguagesDialog(selected: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    val c = pu
    var picked by remember { mutableStateOf(selected) }
    val rows = remember { voiceLanguageRows(selected) }
    val size = if (SpeechEngine.available) VoicePacks.megabytesFor(picked) else 0
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(22.dp),
        title = { Text(tr("Languages you speak", "말하는 언어"), fontSize = 18.sp, fontWeight = FontWeight.Medium, color = c.text) },
        text = {
            LazyColumn {
                items(rows, key = { it.first }) { (code, name) ->
                    val on = if (code.isEmpty()) picked.isEmpty() else code in picked
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                            .toggleable(on, role = Role.Checkbox) { picked = if (code.isEmpty()) emptyList() else if (on) picked - code else picked + code }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PuRadio(on)
                        Spacer(Modifier.width(12.dp))
                        Text(name, Modifier.weight(1f), fontSize = 15.sp, color = c.text)
                        // For someone who reads their own language more easily than the app's.
                        val own = if (code.isEmpty()) name else remember(code) { VoicePacks.ownNameOf(code) }
                        if (!own.equals(name, ignoreCase = true)) Text(own, fontSize = 14.sp, color = c.textSub)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(picked); onDismiss() }) {
                Text(if (size > 0) tr("Save and get $size MB", "저장하고 ${size}MB 받기") else tr("Save", "저장"), color = c.text)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel", "취소"), color = c.textSub) } },
    )
}

@Composable
private fun SwitchRow(
    title: String,
    sub: String,
    checked: Boolean,
    first: Boolean = false,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text)
            Text(sub, fontSize = 12.5.sp, lineHeight = 17.5.sp, color = c.textSub)
        }
        Spacer(Modifier.width(14.dp))
        PuSwitch(checked, onChange, title, enabled = enabled)
    }
}

@Composable
private fun PermissionRow(p: PermissionStatus, first: Boolean, onOpen: () -> Unit) {
    val c = pu
    RowDivider(first)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (p.granted) PuIcons.Check else PuIcons.Alert,
                contentDescription = if (p.granted) tr("Allowed", "허용됨") else tr("Needed", "필요"),
                tint = if (p.granted) c.success else c.accentText,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(p.title, fontSize = 15.sp, color = c.text)
                Text(
                    if (p.granted) tr("Allowed · ${p.purpose}", "허용됨 · ${p.purpose}") else p.purpose,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = c.textSub,
                )
            }
            Spacer(Modifier.width(8.dp))
            PuButton(tr("Open", "열기"), onOpen, kind = if (p.granted) ButtonKind.OUTLINE else ButtonKind.PRIMARY, height = 36.dp, radius = 12.dp, fontSize = 13)
        }
        val hint = p.hint
        if (hint != null && (!p.granted || p.key == PermissionKey.ASSISTANT)) {
            Text(
                hint,
                Modifier
                    .padding(start = 28.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.sunken)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = c.text2,
            )
        }
    }
}
