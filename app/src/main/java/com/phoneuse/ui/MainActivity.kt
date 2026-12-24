package com.phoneuse.ui

import com.phoneuse.understand.UnderstandScheduler
import com.phoneuse.understand.UnderstandText
import com.phoneuse.i18n.tr
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.phoneuse.app.AppGraph
import com.phoneuse.app.KeySetup
import com.phoneuse.app.ModelProviders
import com.phoneuse.app.ReasoningEffort
import com.phoneuse.app.SettingsStore
import com.phoneuse.today.TodayLayout
import com.phoneuse.app.ThemeMode
import com.phoneuse.live.LiveVoice
import com.phoneuse.ui.chat.ChatPaneLayout
import com.phoneuse.ui.chat.ChatPaneState
import com.phoneuse.ui.cards.CardStateStore
import com.phoneuse.ui.cards.CardUiState
import com.phoneuse.ui.cards.LocalCardStates
import androidx.compose.runtime.CompositionLocalProvider
import com.phoneuse.ui.chat.ChatScreen
import com.phoneuse.ui.chat.ChatViewModel
import com.phoneuse.ui.chat.ConversationDraft
import com.phoneuse.ui.chat.ConversationDrafts
import com.phoneuse.ui.chat.appendSpeech
import com.phoneuse.ui.chat.rememberAttachActions
import com.phoneuse.ui.chat.rememberConversationDraft
import com.phoneuse.ui.chat.rememberPointStart
import com.phoneuse.ui.chat.DrawerContent
import com.phoneuse.ui.chat.DrawerTool
import com.phoneuse.ui.chat.ModelChoices
import com.phoneuse.ui.chat.ModelSheet
import com.phoneuse.ui.chat.asChatRunner
import com.phoneuse.ui.settings.AccountInfo
import com.phoneuse.ui.settings.SettingsPage
import com.phoneuse.ui.settings.SettingsScreen
import com.phoneuse.ui.connectors.ConnectorsScreen
import com.phoneuse.ui.settings.MemorySettings
import com.phoneuse.ui.memory.MemoryScreen
import com.phoneuse.memory.Confidence
import com.phoneuse.memory.Memory
import com.phoneuse.memory.MemoryKind
import com.phoneuse.notify.AppScreen
import com.phoneuse.plans.Plans
import com.phoneuse.stats.Place
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Step
import com.phoneuse.stats.Why
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.phoneuse.agent.Personalization
import com.phoneuse.ui.digest.DigestScreen
import com.phoneuse.ui.usage.UsageScreen
import com.phoneuse.ui.cards.rememberCardActionRunner
import com.phoneuse.ui.fold.FlexScreen
import com.phoneuse.ui.fold.FoldLayoutPolicy
import com.phoneuse.ui.fold.FoldMode
import com.phoneuse.ui.fold.ResultPane
import com.phoneuse.ui.fold.rememberMultiWindow
import com.phoneuse.ui.fold.rememberPosture
import com.phoneuse.ui.routines.RoutinesScreen
import com.phoneuse.proactive.ProactiveSystem
import com.phoneuse.ui.home.runNudgeAction
import com.phoneuse.ui.settings.NudgeSettingsScreen
import com.phoneuse.ui.setup.ControlGate
import com.phoneuse.ui.paywall.PlansOverlay
import com.phoneuse.ui.setup.ControlSheet
import com.phoneuse.ui.setup.KeySheet
import com.phoneuse.ui.setup.SetupScreen
import com.phoneuse.ui.theme.Motion
import com.phoneuse.ui.theme.PhoneUseTheme
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.isDark
import com.phoneuse.ui.theme.pu
import com.phoneuse.widget.WidgetLinks
import com.phoneuse.widget.WidgetPrompt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.sp

/** The app's screens. [depth] is how far from the chat a screen is: going deeper slides one way, coming back the other. */
private enum class Screen(val depth: Int, val place: Place) {
    CHAT(0, Place.CHAT), SETTINGS(1, Place.SETTINGS), USAGE(2, Place.USAGE), MEMORY(2, Place.MEMORY),
    CONNECTORS(2, Place.CONNECTORS), DIGEST(2, Place.DIGEST), ROUTINES(1, Place.ROUTINES), NUDGES(2, Place.NUDGES),
    STORAGE(2, Place.STORAGE)
}

/** Keeps where a screen was (its scroll, its page) while the person looks into something they opened from it. */
@Composable
private fun SaveableStateHolder.Keep(shown: Screen, content: @Composable () -> Unit) =
    if (shown == Screen.CHAT) content() else SaveableStateProvider(shown, content)

/** One screen gliding in for another: a short slide with a fade, both screens moving the same way. */
private fun AnimatedContentTransitionScope<Screen>.screenChange(): ContentTransform {
    val way = if (targetState.depth >= initialState.depth) 1 else -1
    val glide = Motion.page(IntOffset.VisibilityThreshold)
    return (fadeIn(Motion.fade()) + slideInHorizontally(glide) { way * it / 7 }) togetherWith
        (fadeOut(Motion.fadeOut()) + slideOutHorizontally(glide) { -way * it / 14 })
}

/** How long a first answer is looked at before the phone asks about notifications. */
private const val ASK_AFTER_MS = 1_500L

/** Width from which the conversation list stays on screen (unfolded Fold, tablets). */
private val WIDE = FoldLayoutPolicy.WIDE_DP.dp

/** The conversation list as a rail (two-pane, and very wide screens beside the result pane). */
private val LIST_RAIL = 300.dp

class MainActivity : ComponentActivity() {
    /** Bumped on every resume so screens re-read state changed in system settings. */
    private var resumeTick by mutableIntStateOf(0)

    /** A conversation to show, from [open]'s intent; cleared once the chat has switched to it. */
    private var openRequest by mutableStateOf<OpenRequest?>(null)

    /** A screen a notification opens (usage, today, …); cleared once shown. */
    private var screenRequest by mutableStateOf<AppScreen?>(null)

    /** A nudge notification tapped: its id and button index (ProactiveSystem.OPEN_HOME for the body). */
    private var nudgeRequest by mutableStateOf<Pair<String, Int>?>(null)

    /** A home-screen widget's prompt (ask bar, quick action), verified; cleared once the chat started it. */
    private var promptRequest by mutableStateOf<WidgetPrompt?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openRequest = conversationOf(intent)
        if (savedInstanceState == null) nudgeRequest = nudgeOf(intent)
        if (savedInstanceState == null) screenRequest = screenOf(intent)
        if (savedInstanceState == null) promptRequest = WidgetLinks.promptOf(this, intent)
        if (savedInstanceState == null) com.phoneuse.share.TaskLinks.taskOf(intent)?.let { com.phoneuse.share.TaskLinks.pending.value = it }
        // The theme is read off the main thread (AppGraph); hold the first frame until it is known, so the
        // screen never flashes the other theme. The window background (values/values-night) shows meanwhile.
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (AppGraph.themeMode.value == null || AppGraph.fontSize.value == null) return false
                    content.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
            },
        )
        setContent {
            val loaded by AppGraph.themeMode.collectAsState()
            val theme = loaded ?: return@setContent
            val dark = isDark(theme)
            val fontSizeLoaded by AppGraph.fontSize.collectAsState()
            val fontSize = fontSizeLoaded ?: com.phoneuse.app.FontSize.DEFAULT
            DisposableEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            PhoneUseTheme(dark, fontSize.scale) {
                // Card state by card, above every layout: a card keeps its selection when it moves between
                // the chat, the unfolded result pane and flex mode.
                // A new install starts in the guided first run; null while the setting is still being read.
                val setupScope = rememberCoroutineScope()
                val setupDone by remember { AppGraph.settings.setupDone.map<Boolean, Boolean?> { it } }.collectAsState(initial = null)
                when (setupDone) {
                    null -> Unit
                    false -> {
                        fun finish(then: AppScreen? = null) {
                            // The first task's own chat was asked to open when it ended; the home comes first.
                            openRequest = null
                            screenRequest = then
                            setupScope.launch { AppGraph.settings.setSetupDone() }
                        }
                        SetupScreen(
                            AppGraph.settings,
                            onDone = { finish() },
                            onTalk = {
                                finish()
                                LiveVoice.turnOn(this)
                            },
                            onOtherAi = { finish(AppScreen.AI) },
                        )
                    }
                    else -> AppRoot(theme, resumeTick, openRequest, nudgeRequest, { nudgeRequest = null }, screenRequest, { screenRequest = null }, promptRequest, { promptRequest = null }) { openRequest = null }
                }
                // "Get my free key", over any screen: what will happen, then the key arriving.
                KeySheet()
                // Turning control on, when something that was tapped needs it.
                ControlSheet()
                // The plans, above all of these.
                PlansOverlay()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        conversationOf(intent)?.let { openRequest = it }
        nudgeOf(intent)?.let { nudgeRequest = it }
        screenOf(intent)?.let { screenRequest = it }
        WidgetLinks.promptOf(this, intent)?.let { promptRequest = it }
        com.phoneuse.share.TaskLinks.taskOf(intent)?.let { com.phoneuse.share.TaskLinks.pending.value = it }
    }

    override fun onStart() {
        super.onStart()
        AppGraph.uiVisible.value = true
    }

    override fun onResume() {
        super.onResume()
        inFront = java.lang.ref.WeakReference(this)
        lastResumedAt = SystemClock.elapsedRealtime()
        resumeTick++
        // Maybe back from the page where a plan is paid.
        Plans.resumed(this)
    }

    override fun onPause() {
        inFront = null
        super.onPause()
    }

    override fun onStop() {
        AppGraph.uiVisible.value = false
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        focused = hasFocus
        // Back from fetching a key: Android lets only the focused app read the clipboard, so it is read now.
        if (hasFocus && KeySetup.awaitingClipboard) KeySetup.takeFromClipboard(this)
    }

    // MainActivity is exported (the launcher); extras count only with our own signature (LaunchToken).
    private fun conversationOf(intent: Intent?): OpenRequest? {
        val id = intent?.getLongExtra(EXTRA_CONVERSATION, -1L)?.takeIf { it >= 0 } ?: return null
        if (!LaunchToken.of(this).verify(LaunchToken.conversation(id), intent.getStringExtra(LaunchToken.EXTRA))) return null
        return OpenRequest(id, intent.getBooleanExtra(EXTRA_REVEAL, false))
    }

    private fun screenOf(intent: Intent?): AppScreen? {
        val name = intent?.getStringExtra(EXTRA_SCREEN) ?: return null
        if (!LaunchToken.of(this).verify(LaunchToken.screen(name), intent.getStringExtra(LaunchToken.EXTRA))) return null
        return AppScreen.entries.firstOrNull { it.name == name }
    }

    private fun nudgeOf(intent: Intent?): Pair<String, Int>? {
        val id = intent?.getStringExtra(ProactiveSystem.EXTRA_NUDGE) ?: return null
        val action = intent.getIntExtra(ProactiveSystem.EXTRA_NUDGE_ACTION, ProactiveSystem.OPEN_HOME)
        if (!LaunchToken.of(this).verify(LaunchToken.nudge(id, action), intent.getStringExtra(LaunchToken.EXTRA))) return null
        return id to action
    }

    companion object {
        const val EXTRA_CONVERSATION = "com.phoneuse.extra.CONVERSATION"
        private const val EXTRA_REVEAL = "com.phoneuse.extra.REVEAL"
        private const val EXTRA_SCREEN = "com.phoneuse.extra.SCREEN"

        /** Whether the app's window has focus: only then may it read the clipboard. */
        @Volatile
        var focused: Boolean = false
            private set

        /** elapsedRealtime of the last onResume; the return-to-chat fallback checks it. */
        @Volatile
        var lastResumedAt: Long = 0L
            private set

        /** The one that is in front now, if any. */
        @Volatile
        private var inFront: java.lang.ref.WeakReference<MainActivity>? = null

        /** Tells [late], which registered too late to hear of it itself, that the app is in front; nothing if it isn't. */
        fun tellIfInFront(late: android.app.Application.ActivityLifecycleCallbacks) {
            val there = inFront?.get() ?: return
            android.os.Handler(android.os.Looper.getMainLooper()).post { if (inFront?.get() === there) late.onActivityResumed(there) }
        }

        /**
         * Brings the chat to the front showing [conversationId] (after a run that operated another app).
         * Callable from the accessibility service or the application context.
         */
        fun open(context: Context, conversationId: Long) {
            context.startActivity(openIntent(context, conversationId))
        }

        /** Brings the app back to the front as it was left (after a trip to Android's settings, or the key set-up). */
        fun front(context: Context) {
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            )
        }

        /** Like [front], but whatever was opened over the app in its own task goes: a payment page (plans/WebShop). */
        fun closeTab(context: Context) {
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            )
        }

        /**
         * The intent [open] starts; also used by the result notification's tap. Its data URI is the
         * conversation's own, so two notifications' PendingIntents never merge; the token signs the id.
         * [reveal]: scroll to the start of the newest answer (a result notification), not to its end.
         */
        fun openIntent(context: Context, conversationId: Long, reveal: Boolean = false): Intent =
            Intent(context, MainActivity::class.java)
                .setData(Uri.parse(LaunchTargets.uri(LaunchTargets.Kind.CONVERSATION, conversationId.toString())))
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
                .putExtra(EXTRA_CONVERSATION, conversationId)
                .putExtra(EXTRA_REVEAL, reveal)
                .putExtra(LaunchToken.EXTRA, LaunchToken.of(context).sign(LaunchToken.conversation(conversationId)))

        /** Opens the app on [screen] (a notification's tap); signed like a conversation, since the activity is exported. */
        fun screenIntent(context: Context, screen: AppScreen): Intent =
            Intent(context, MainActivity::class.java)
                .setData(Uri.parse(LaunchTargets.uri(LaunchTargets.Kind.SCREEN, screen.name.lowercase())))
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
                .putExtra(EXTRA_SCREEN, screen.name)
                .putExtra(LaunchToken.EXTRA, LaunchToken.of(context).sign(LaunchToken.screen(screen.name)))
    }
}

/** A conversation to open; [reveal] shows the start of its newest answer. */
private data class OpenRequest(val id: Long, val reveal: Boolean)

internal suspend fun loadAccount(settings: SettingsStore): AccountInfo {
    val plan = com.phoneuse.auth.SettingsPlanStore(settings).load()
    val mode = settings.authMode.first()
    return AccountInfo(
        mode = mode,
        chatGptSignedIn = plan != null,
        email = plan?.email,
        hasApiKey = settings.providerKey(mode).first().isNotBlank(),
        planEnabled = plan?.canUsePlan == true,
        compatibleBaseUrl = settings.compatibleBaseUrl.first(),
        hasModel = settings.model.first().isNotBlank(),
    )
}

@Composable
private fun AppRoot(
    theme: ThemeMode,
    resumeTick: Int,
    openRequest: OpenRequest?,
    nudgeRequest: Pair<String, Int>?,
    onNudgeHandled: () -> Unit,
    screenRequest: AppScreen?,
    onScreenHandled: () -> Unit,
    promptRequest: WidgetPrompt?,
    onPromptHandled: () -> Unit,
    onOpenHandled: () -> Unit,
) {
    val c = pu
    val settings = AppGraph.settings
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var todayLayout by remember(settings) { mutableStateOf<TodayLayout?>(null) }
    var todayLayoutReady by remember(settings) { mutableStateOf(false) }
    LaunchedEffect(settings) {
        settings.todayLayout.collect {
            todayLayout = it
            todayLayoutReady = true
        }
    }
    // Memory actions from the UI: a failure (disk full, locked DB) shows a toast instead of crashing the app.
    fun memoryAction(block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: com.phoneuse.memory.SecretInMemoryException) {
                // A password, card or ID number: say why it was not kept.
                Toast.makeText(context, e.message, Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, tr("Couldn't change the memory", "기억을 바꾸지 못했어요"), Toast.LENGTH_SHORT).show()
            }
        }
    }
    val vm = remember {
        // What the user types to start a conversation is the only source of the repeated-ask nudge.
        ChatViewModel(
            AppGraph.chats, AppGraph.runner.asChatRunner(), scope,
            onTypedAsk = { text, id -> ProactiveSystem.get(context).typed(text, id) },
            onDraftMoved = ConversationDrafts::move,
            onDeleted = {
                ConversationDrafts.forget(it)
                ProactiveSystem.get(context).conversationsGone(it)
            },
        )
    }

    // Keep the open conversation across activity recreation.
    // Also a new chat being followed (sent, not yet created), so its run stays stoppable from here.
    var savedCurrent by rememberSaveable { mutableStateOf<Long?>(null) }
    var savedFollowing by rememberSaveable { mutableStateOf(false) }
    var savedStale by rememberSaveable { mutableStateOf<Long?>(null) }
    var savedMoveDraft by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm) {
        val restore = savedCurrent
        if (restore != null) vm.select(restore) else if (savedFollowing) vm.resumeFollowing(savedStale, savedMoveDraft)
        launch {
            vm.followingNew.collect {
                savedFollowing = it
                savedStale = vm.followStale
                savedMoveDraft = vm.moveDraftOnFollow
            }
        }
        vm.current.collect {
            savedCurrent = it
            AppGraph.shownConversation = it
        }
    }

    var screen by rememberSaveable { mutableStateOf(Screen.CHAT) }
    var settingsStart by rememberSaveable { mutableStateOf(SettingsPage.MAIN) }
    // What each screen was showing, until the person is back in the chat.
    val pages = rememberSaveableStateHolder()
    LaunchedEffect(screen) {
        if (screen != Screen.CHAT) return@LaunchedEffect
        settingsStart = SettingsPage.MAIN
        for (s in Screen.entries) if (s != Screen.CHAT) pages.removeState(s)
    }
    // Where the memory screen was opened from (the chat's memory chips or settings); back returns there.
    var memoryFrom by rememberSaveable { mutableStateOf(Screen.SETTINGS) }
    // Where usage was opened from (settings or the home's pill); back returns there.
    var usageFrom by rememberSaveable { mutableStateOf(Screen.SETTINGS) }
    fun openUsage(from: Screen) {
        usageFrom = from
        screen = Screen.USAGE
    }
    // Where the digest was opened from (settings or the home tile); back returns there.
    var digestFrom by rememberSaveable { mutableStateOf(Screen.SETTINGS) }
    fun openDigest(from: Screen) {
        digestFrom = from
        screen = Screen.DIGEST
    }
    fun openMemory(from: Screen) {
        memoryFrom = from
        screen = Screen.MEMORY
    }
    // Coming back after a run that operated another app: show that conversation.
    // The chat pane's scroll state; a result notification asks it to show the answer's start.
    val chatPaneState = remember(vm) { ChatPaneState() }
    LaunchedEffect(openRequest) {
        val request = openRequest ?: return@LaunchedEffect
        vm.select(request.id)
        if (request.reveal) chatPaneState.reveal = request.id
        screen = Screen.CHAT
        onOpenHandled()
    }
    // A notification's own screen: usage alerts open Usage, the daily summary Today (the home screen), and so on.
    LaunchedEffect(screenRequest) {
        val target = screenRequest ?: return@LaunchedEffect
        onScreenHandled()
        when (target) {
            AppScreen.HOME -> {
                vm.newChat()
                screen = Screen.CHAT
            }
            AppScreen.DIGEST -> openDigest(Screen.CHAT)
            AppScreen.ROUTINES -> screen = Screen.ROUTINES
            AppScreen.SETTINGS -> screen = Screen.SETTINGS
            AppScreen.AI -> {
                settingsStart = SettingsPage.AI
                screen = Screen.SETTINGS
            }
        }
    }
    // A nudge notification: its body shows the home screen (where its card is), a button does what the card's would.
    LaunchedEffect(nudgeRequest) {
        val (id, index) = nudgeRequest ?: return@LaunchedEffect
        onNudgeHandled()
        screen = Screen.CHAT
        val action = ProactiveSystem.get(context).log.get(id)?.nudge?.actions?.getOrNull(index)
        if (action == null) {
            // The body was tapped: the user looked, which counts as opened (not toward the back-off).
            ProactiveSystem.get(context).opened(id)
            vm.newChat()
        } else {
            runNudgeAction(context, id, action) { vm.startCardPrompt(it) }
        }
    }
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var accountVersion by remember { mutableIntStateOf(0) }
    // Settings' 커넥터 line: what is connected.
    val connectorServers by AppGraph.connectors.store.servers.collectAsState()
    val connectorGoogle by AppGraph.connectors.store.google.collectAsState()
    LaunchedEffect(Unit) {
        try {
            AppGraph.connectors.store.load()
        } catch (e: Exception) {
            android.util.Log.w("PhoneUse", "loading connectors failed", e)
        }
    }
    val connectorsSummary = (listOfNotNull("Google".takeIf { connectorGoogle?.connected == true }) + connectorServers.filter { it.enabled }.map { it.name })
        .takeIf { it.isNotEmpty() }?.joinToString(" · ", postfix = tr(" connected", " 연결됨")).orEmpty()

    val model by settings.model.collectAsState(SettingsStore.DEFAULT_MODEL)
    val modelAuto by settings.modelAuto.collectAsState(true)
    val fast by settings.fastMode.collectAsState(SettingsStore.DEFAULT_FAST_MODE)
    val effort by settings.reasoningEffort.collectAsState(ReasoningEffort.MEDIUM)
    val authMode by settings.authMode.collectAsState(null)
    // The chosen provider's presets and, with its key, the models its own endpoint lists.
    val modelChoices by produceState(ModelChoices(), authMode, accountVersion) {
        val mode = authMode ?: return@produceState
        val base = ModelChoices(
            presets = ModelProviders.presets(mode), defaultModel = ModelProviders.defaultModel(mode),
            fastSupported = ModelProviders.supportsFast(mode),
            autoSupported = mode != com.phoneuse.app.AuthMode.COMPATIBLE,
        )
        value = base
        // The plan sign-in lists the account's own models.
        val key = if (mode == com.phoneuse.app.AuthMode.CHATGPT) {
            val plan = com.phoneuse.auth.SettingsPlanStore(settings).load() ?: return@produceState
            value = value.copy(planUsage = plan.canUsePlan)
            try {
                com.phoneuse.auth.PlanAuth(com.phoneuse.auth.SettingsPlanStore(settings), com.phoneuse.auth.PlanTokenClient(AppGraph.http))
                    .headers().getValue("Authorization").removePrefix("Bearer ")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                plan.accessToken
            }
        } else {
            settings.providerKey(mode).first()
        }
        // A compatible server is reached by its address; a local one may take no key.
        val baseUrl = if (mode == com.phoneuse.app.AuthMode.COMPATIBLE) settings.compatibleBaseUrl.first() else ""
        if (if (mode == com.phoneuse.app.AuthMode.COMPATIBLE) baseUrl.isBlank() else key.isBlank()) return@produceState
        val shown = value
        value = try {
            val listed = ModelProviders.listModels(mode, key, AppGraph.http, baseUrl)
            // A newer model of the default's family becomes the default, unless one was picked.
            settings.rememberListedModels(mode, listed)
            shown.copy(listed = listed, defaultModel = ModelProviders.upgrades(mode, listed).first ?: shown.defaultModel)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            shown.copy(listError = tr("Couldn't load the model list: ", "모델 목록을 불러오지 못했어요: ") + (e.message ?: e.javaClass.simpleName).take(120))
        }
    }
    val webSearch by settings.webSearch.collectAsState(true)
    val memoryOn by settings.memoryEnabled.collectAsState(true)
    val autoRemember by settings.autoRemember.collectAsState(true)
    val personalization by settings.personalization.collectAsState(Personalization())
    // Null until the first read, so "기억했어요" lines do not flash as undone.
    val memories by remember { AppGraph.memories.observe() }.collectAsState(null)
    // Read through State: the chat pane below is remembered once, so a plain value would stay the first (empty)
    // list and the Undo and Restore lines would never change after a tap.
    val memoryIds by remember { derivedStateOf { memories?.mapTo(HashSet()) { it.id } } }
    val memoryTexts by remember { derivedStateOf { memories?.mapTo(HashSet()) { it.text } } }
    // Settings "펼친 화면에서: 대화만" keeps the result pane (and flex mode's card) away.
    val unfoldedLayout by settings.unfoldedLayout.collectAsState(com.phoneuse.app.UnfoldedLayout.SIDE_BY_SIDE)
    val account by produceState(AccountInfo(), accountVersion, resumeTick, authMode) {
        // Off the main thread: reading the sign-in decrypts with the Keystore.
        value = runCatching { withContext(Dispatchers.Default) { loadAccount(settings) } }.getOrDefault(value)
    }
    val conversations by vm.conversations.collectAsState()
    val current by vm.current.collectAsState()
    // Inputs of the fold layouts (FoldLayoutPolicy).
    val messages by vm.messages.collectAsState()
    val runningHere by vm.runningHere.collectAsState()
    val asking by vm.cardHere.collectAsState()
    val liveSteps by vm.liveSteps.collectAsState()
    val resultCard = remember(messages) { FoldLayoutPolicy.resultCard(messages) }
    val streaming by vm.streamingText.collectAsState()
    // Card states belong to the conversation on screen (a new store per conversation, remembered, so a discarded
    // composition changes nothing); every layout below shares it, so a card keeps its state across them.
    val cardStates = remember(current) { CardStateStore { CardUiState() } }
    CompositionLocalProvider(LocalCardStates provides cardStates) {
    // Scroll position and attach sheet of the chat (chatPaneState above), kept while flex mode shows no chat.
    val posture = rememberPosture()
    val multiWindow = rememberMultiWindow()
    val onResultAction = rememberCardActionRunner { text ->
        if (!vm.sendCardPrompt(text)) Toast.makeText(context, tr("You can do that when the current task finishes", "지금 작업이 끝나면 할 수 있어요"), Toast.LENGTH_SHORT).show()
    }

    // Asked once, when the first task from here has ended and its answer is on screen: "tell me when it's done" means
    // something then, and nothing stands in the way before.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        Stats.count(if (yes) Step.NOTIFICATIONS_ALLOWED else Step.NOTIFICATIONS_REFUSED)
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || settings.notificationsAsked.first()) return@LaunchedEffect
        AppGraph.runner.running.first { it }
        AppGraph.runner.running.first { !it }
        AppGraph.uiVisible.first { it }
        delay(ASK_AFTER_MS)
        settings.markNotificationsAsked()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Notification analysis is off until asked for; the first time notification access is on, offer it and say what it sends.
    var understandNotice by remember { mutableStateOf(false) }
    LaunchedEffect(resumeTick) {
        understandNotice = UnderstandText.showNotice(com.phoneuse.phone.PhoneUseNotificationListener.enabled(context), settings.understandNoticeShown.first())
    }
    if (understandNotice) {
        val done = { on: Boolean ->
            understandNotice = false
            scope.launch {
                settings.markUnderstandNoticeShown()
                if (on) UnderstandScheduler.setEnabled(context, true)
            }
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { done(false) },
            containerColor = pu.surface,
            title = { androidx.compose.material3.Text(UnderstandText.NOTICE_TITLE, color = pu.text) },
            text = { androidx.compose.material3.Text(UnderstandText.subtitle(authMode ?: com.phoneuse.app.AuthMode.CHATGPT), color = pu.text2) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { done(true) }) { androidx.compose.material3.Text(UnderstandText.TURN_ON, color = pu.text) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { done(false) }) { androidx.compose.material3.Text(UnderstandText.NOT_NOW, color = pu.textSub) } },
        )
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    BackHandler(enabled = screen == Screen.SETTINGS) { screen = Screen.CHAT }
    BackHandler(enabled = screen == Screen.USAGE) { screen = usageFrom }
    BackHandler(enabled = screen == Screen.MEMORY) { screen = memoryFrom }
    BackHandler(enabled = screen == Screen.CONNECTORS) { screen = Screen.SETTINGS }
    BackHandler(enabled = screen == Screen.DIGEST) { screen = digestFrom }
    BackHandler(enabled = screen == Screen.ROUTINES) { screen = Screen.CHAT }
    BackHandler(enabled = screen == Screen.NUDGES) { screen = Screen.SETTINGS }
    BackHandler(enabled = screen == Screen.STORAGE) { screen = Screen.SETTINGS }
    val routineList by remember { com.phoneuse.routine.RoutineSystem.get(context).store.routines }.collectAsState()

    val draftState = rememberConversationDraft(current)
    // A home-screen widget's prompt: started like text from the composer (typed) or a card button (chips, tiles),
    // so every confirmation still applies. While a run is going it waits in the composer instead.
    LaunchedEffect(promptRequest) {
        val p = promptRequest ?: return@LaunchedEffect
        onPromptHandled()
        Stats.count(Step.WIDGET_USED)
        screen = Screen.CHAT
        val started = when {
            !p.typed -> vm.startCardPrompt(p.text)
            p.conversationId != null -> {
                vm.select(p.conversationId)
                vm.send(p.text)
            }
            else -> vm.startTyped(p.text)
        }
        if (!started) {
            if (p.typed) ConversationDrafts.state(vm.current.value).value = TextFieldValue(p.text)
            Toast.makeText(context, tr("You can do that when the current task finishes", "지금 작업이 끝나면 할 수 있어요"), Toast.LENGTH_SHORT).show()
        }
    }
    val plansOpen by remember { Plans.state.map { it.open } }.collectAsState(false)
    // Which page people are on. Settings says its own, with the pages inside it, and so do the plans over it all.
    LaunchedEffect(screen, current == null, plansOpen) {
        if (!plansOpen && screen != Screen.SETTINGS) Stats.screen(if (screen == Screen.CHAT && current == null) Place.HOME else screen.place)
    }
    LaunchedEffect(Unit) {
        com.phoneuse.app.HostedPlan.refresh(context)
        // Quietly: owned subscriptions go to our server again (a renewal extends the plan only then) and any not yet
        // acknowledged is acknowledged, so a payment confirmed after the plans were closed is not refunded by Google.
        com.phoneuse.app.PlayBilling.checkOnStart(context)
    }
    // "Do this every day" under a finished task: the routines page takes the draft and opens its builder.
    val keepRoutine by com.phoneuse.ui.chat.KeepOffer.routine.collectAsState()
    LaunchedEffect(keepRoutine) { if (keepRoutine != null) screen = Screen.ROUTINES }
    // A task the person just showed ("Show me a task"): save it, repeat it now, or put it on a routine.
    val taught by com.phoneuse.service.RecordingOverlay.finished.collectAsState()
    val teachScope = rememberCoroutineScope()
    taught?.let { steps ->
        com.phoneuse.ui.chat.TeachSheet(steps, onDismiss = { com.phoneuse.service.RecordingOverlay.finished.value = null }) { choice ->
            // Free saves up to 3 named shortcuts; past that the plans open and the shown task stays, ready to save.
            val keeps = choice is com.phoneuse.ui.chat.TeachChoice.Save || choice is com.phoneuse.ui.chat.TeachChoice.Routine
            if (keeps && !com.phoneuse.app.HostedPlan.mayAddShortcut(context, choice.name)) {
                Plans.open(Why.SHORTCUTS)
                return@TeachSheet
            }
            if (keeps) com.phoneuse.app.HostedPlan.shortcutSaved(context, choice.name)
            Stats.count(if (keeps) Step.SHORTCUT_SAVED else Step.SHORTCUT_REPEATED)
            com.phoneuse.service.RecordingOverlay.finished.value = null
            teachScope.launch {
                val (actions, outline) = com.phoneuse.service.UserRecorder.route(steps)
                AppGraph.memories.addRoute(choice.name, actions.toString(), 0, outline)
                val secret = if (com.phoneuse.service.UserRecorder.sawSecret) tr(" When a password is needed, hand that part to me.", " 비밀번호가 필요하면 나에게 넘겨줘.") else ""
                screen = Screen.CHAT
                when (choice) {
                    is com.phoneuse.ui.chat.TeachChoice.Save ->
                        Toast.makeText(context, tr("Saved. Say “${choice.name}” any time", "저장했어요. 언제든 “${choice.name}”라고 하세요"), Toast.LENGTH_LONG).show()
                    is com.phoneuse.ui.chat.TeachChoice.Repeat -> {
                        vm.newChat()
                        vm.startTyped(tr(
                            "Repeat my shortcut “${choice.name}” ${choice.times} times.$secret",
                            "내 바로 하기 “${choice.name}”를 ${choice.times}번 반복해줘.$secret",
                        ))
                    }
                    is com.phoneuse.ui.chat.TeachChoice.Routine -> {
                        vm.newChat()
                        val text = tr("Make a routine that runs my shortcut “${choice.name}” ", "내 바로 하기 “${choice.name}”를 실행하는 루틴 만들어줘: ")
                        ConversationDrafts.state(null).value = TextFieldValue(text, androidx.compose.ui.text.TextRange(text.length))
                        Toast.makeText(context, tr("Say when it should run, then send", "언제 실행할지 적고 보내세요"), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
    // A shared task link: into a new chat's composer, never run until the person taps Send.
    val sharedTask by com.phoneuse.share.TaskLinks.pending.collectAsState()
    LaunchedEffect(sharedTask) {
        val t = sharedTask ?: return@LaunchedEffect
        com.phoneuse.share.TaskLinks.pending.value = null
        Stats.count(Step.TASK_LINK_OPENED)
        screen = Screen.CHAT
        vm.newChat()
        ConversationDrafts.state(null).value = TextFieldValue(t, androidx.compose.ui.text.TextRange(t.length))
        Toast.makeText(context, tr("Shared task added. Check it, then tap send", "공유된 작업을 넣었어요. 확인하고 보내기를 누르세요"), Toast.LENGTH_LONG).show()
    }
    // The picker and import scope survive even when a fold layout temporarily has no chat pane.
    val attach = rememberAttachActions(vm, chatPaneState)
    // New chat can start on Today itself, where the conversation id is already null.
    var homeSession by rememberSaveable { mutableIntStateOf(0) }
    fun newChat() {
        homeSession++
        vm.newChat()
    }
    // The drawer's "Today widgets": the home opens its picker once it is on screen.
    var widgetPicker by remember { mutableStateOf(false) }
    val startPointing = rememberPointStart()
    val chatPane = remember(vm, attach) {
        movableContentOf { showMenu: Boolean, modifier: Modifier, layout: ChatPaneLayout, composer: Pair<Long?, ConversationDraft> ->
            val (owner, ownerDraft) = composer
            ChatScreen(
                vm = vm,
                homeSession = homeSession,
                onNewChat = ::newChat,
                todayLayout = todayLayout,
                todayLayoutReady = todayLayoutReady,
                onChangeTodayLayout = { initial, change ->
                    scope.launch {
                        try {
                            settings.updateTodayLayout(initial, change)
                        } catch (_: java.io.IOException) {
                            Toast.makeText(context, tr("Couldn't save the Today layout", "오늘 화면 배치를 저장하지 못했어요"), Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                current = owner,
                attach = attach,
                showMenuButton = showMenu,
                onMenu = { scope.launch { drawerState.open() } },
                onOpenUsage = { openUsage(Screen.CHAT) },
                input = ownerDraft.value,
                onInput = { ownerDraft.value = it },
                onAppendSpeech = { ownerDraft.value = ownerDraft.value.appendSpeech(it) },
                modifier = modifier,
                memoryIds = memoryIds,
                onForgetMemory = { memoryId -> memoryAction { AppGraph.memories.delete(memoryId) } },
                memoryTexts = memoryTexts,
                onRestoreMemory = { forgotten ->
                    memoryAction {
                        AppGraph.memories.restore(
                            Memory(
                                id = forgotten.id,
                                text = forgotten.text,
                                kind = runCatching { MemoryKind.valueOf(forgotten.kind) }.getOrDefault(MemoryKind.ME),
                                confidence = runCatching { Confidence.valueOf(forgotten.confidence) }.getOrDefault(Confidence.SURE),
                                conversationId = forgotten.conversationId,
                                origin = forgotten.origin,
                                date = forgotten.date,
                                due = forgotten.due,
                                createdAt = 0L,
                                updatedAt = 0L,
                            ),
                        )
                    }
                },
                onOpenMemory = { openMemory(Screen.CHAT) },
                layout = layout,
                paneState = chatPaneState,
                onOpenDigest = { openDigest(Screen.CHAT) },
                openWidgetPicker = widgetPicker,
                onWidgetPickerOpened = { widgetPicker = false },
            )
        }
    }

    val topInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

    BoxWithConstraints(Modifier.fillMaxSize().background(c.bg)) {
        val wide = maxWidth >= WIDE
        val chatColumn = FoldLayoutPolicy.chatColumnDp(maxWidth.value.toInt()).dp
        val fold = FoldLayoutPolicy.decide(
            widthDp = maxWidth.value.toInt(),
            posture = posture,
            multiWindow = multiWindow,
            hasCard = resultCard != null && unfoldedLayout == com.phoneuse.app.UnfoldedLayout.SIDE_BY_SIDE,
            runningHere = runningHere,
            asking = asking != null,
        )
        // The list is in the drawer on the phone layout, the progress layout and the result pane without a rail.
        val hasDrawer = when (fold.mode) {
            FoldMode.PHONE, FoldMode.SPLIT_PROGRESS -> true
            FoldMode.RESULT_PANE -> !fold.listRail
            FoldMode.TWO_PANE, FoldMode.FLEX -> false
        }
        // Back closes the drawer only where the drawer exists; unfolding with it open just closes it.
        BackHandler(enabled = screen == Screen.CHAT && hasDrawer && drawerState.isOpen) { scope.launch { drawerState.close() } }
        LaunchedEffect(hasDrawer) {
            if (!hasDrawer && drawerState.isOpen) drawerState.snapTo(DrawerValue.Closed)
        }

        @Composable
        fun drawer(modifier: Modifier) = DrawerContent(
            conversations = conversations,
            current = current,
            accountLine = account.summary,
            onNewChat = {
                newChat()
                scope.launch { drawerState.close() }
            },
            onSelect = {
                vm.select(it)
                scope.launch { drawerState.close() }
            },
            onDelete = { vm.delete(it) },
            onSettings = {
                screen = Screen.SETTINGS
                scope.launch { drawerState.close() }
            },
            modifier = modifier,
            tools = listOf(
                DrawerTool(tr("Routines", "루틴"), PuIcons.Calendar, routineList.count { it.enabled }) {
                    screen = Screen.ROUTINES
                    scope.launch { drawerState.close() }
                },
                DrawerTool(tr("Show me a task", "작업 보여 주기"), PuIcons.Copy) {
                    scope.launch { drawerState.close() }
                    ControlGate.whenOn { com.phoneuse.service.RecordingOverlay.start(context) }
                },
                DrawerTool(tr("Point and ask", "가리켜서 묻기"), PuIcons.Question) {
                    scope.launch { drawerState.close() }
                    startPointing()
                },
                DrawerTool(tr("Today widgets", "오늘 위젯"), PuIcons.Lines) {
                    scope.launch { drawerState.close() }
                    newChat()
                    widgetPicker = true
                },
            ),
        )

        @Composable
        fun settingsPane(modifier: Modifier) = SettingsScreen(
            settings = settings,
            http = AppGraph.http,
            account = account,
            model = model,
            fast = fast,
            effort = effort,
            theme = theme,
            resumeTick = resumeTick,
            webSearch = webSearch,
            memory = MemorySettings(memoryOn, autoRemember, memories?.size ?: 0, personalization),
            onAccountChanged = { accountVersion++ },
            onOpenModelSheet = { sheetOpen = true },
            onOpenUsage = { openUsage(Screen.SETTINGS) },
            onOpenMemory = { openMemory(Screen.SETTINGS) },
            onDeleteAll = {
                // The chat leaves the deleted conversation and any run stops; FullWipe deletes everything else
                // (and the conversations again, in case the screen's own delete raced a new one).
                // The run is stopped and waited for first, and the wipe runs in the process scope (AppGraph.wipeAll).
                vm.newChat()
                com.phoneuse.app.FullWipe.resultText(AppGraph.wipeAll(context))
            },
            onBack = { screen = Screen.CHAT },
            modifier = modifier,
            onOpenConnectors = { screen = Screen.CONNECTORS },
            connectorsSummary = connectorsSummary,
            onOpenDigest = { openDigest(Screen.SETTINGS) },
            onOpenNudges = { screen = Screen.NUDGES },
            onOpenStorage = { screen = Screen.STORAGE },
            start = settingsStart,
            onExport = { com.phoneuse.chat.ChatExport.saveToDownloads(context, AppGraph.chats) },
            countExpired = { days -> AppGraph.expiredConversations(days) },
        )

        AnimatedContent(screen, Modifier.fillMaxSize(), transitionSpec = { screenChange() }, label = "screen") { shown -> pages.Keep(shown) { when (shown) {
            Screen.ROUTINES -> Box(Modifier.fillMaxSize().windowInsetsPadding(topInsets), contentAlignment = Alignment.TopCenter) {
                RoutinesScreen(
                    onBack = { screen = Screen.CHAT },
                    // The sentence goes to a new chat, where make_routine shows the preview card to save.
                    onMakeFromSentence = { text ->
                        val started = vm.startTyped(tr("Make a routine: $text", "루틴 만들어줘: $text"))
                        if (started) {
                            screen = Screen.CHAT
                        } else {
                            Toast.makeText(context, tr("You can do that when the current task finishes", "지금 작업이 끝나면 할 수 있어요"), Toast.LENGTH_SHORT).show()
                        }
                        started
                    },
                    onOpenConversation = { id ->
                        vm.select(id)
                        screen = Screen.CHAT
                    },
                    resumeTick = resumeTick,
                    modifier = Modifier.widthIn(max = 640.dp),
                )
            }
            Screen.NUDGES -> Box(Modifier.fillMaxSize().windowInsetsPadding(topInsets), contentAlignment = Alignment.TopCenter) {
                NudgeSettingsScreen(onBack = { screen = Screen.SETTINGS }, modifier = Modifier.widthIn(max = 640.dp))
            }
            Screen.STORAGE -> Box(Modifier.fillMaxSize().windowInsetsPadding(topInsets), contentAlignment = Alignment.TopCenter) {
                com.phoneuse.ui.settings.StorageScreen(onBack = { screen = Screen.SETTINGS }, modifier = Modifier.widthIn(max = 640.dp))
            }
            Screen.CONNECTORS -> Box(Modifier.fillMaxSize().windowInsetsPadding(topInsets), contentAlignment = Alignment.TopCenter) {
                ConnectorsScreen(
                    connectors = AppGraph.connectors,
                    resumeTick = resumeTick,
                    onBack = { screen = Screen.SETTINGS },
                    modifier = Modifier.widthIn(max = 640.dp),
                )
            }
            Screen.SETTINGS -> Box(Modifier.fillMaxSize().windowInsetsPadding(topInsets), contentAlignment = Alignment.TopCenter) {
                settingsPane(Modifier.widthIn(max = 640.dp))
            }
            Screen.DIGEST -> Box(Modifier.fillMaxSize().windowInsetsPadding(topInsets), contentAlignment = Alignment.TopCenter) {
                DigestScreen(
                    onBack = { screen = digestFrom },
                    // 답장 쓰기 and the rest start a new conversation, shown in the chat.
                    onPrompt = { text -> vm.startCardPrompt(text).also { started -> if (started) screen = Screen.CHAT } },
                    resumeTick = resumeTick,
                    modifier = Modifier.widthIn(max = 640.dp),
                )
            }
            // Board UnfoldedSettings: wide screens keep the settings list beside the memory pane.
            Screen.MEMORY -> if (wide) {
                Row(Modifier.fillMaxSize().windowInsetsPadding(topInsets)) {
                    Box(Modifier.width(360.dp).fillMaxHeight()) { settingsPane(Modifier.fillMaxWidth()) }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
                    MemoryScreen(
                        store = AppGraph.memories,
                        memoryOn = memoryOn,
                        onMemoryOn = { v -> scope.launch { settings.setMemoryEnabled(v) } },
                        onBack = null,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        wide = true,
                    )
                }
            } else {
                Box(Modifier.fillMaxSize().windowInsetsPadding(topInsets), contentAlignment = Alignment.TopCenter) {
                    MemoryScreen(
                        store = AppGraph.memories,
                        memoryOn = memoryOn,
                        onMemoryOn = { v -> scope.launch { settings.setMemoryEnabled(v) } },
                        onBack = { screen = memoryFrom },
                        modifier = Modifier.widthIn(max = 640.dp),
                    )
                }
            }
            Screen.USAGE -> Box(Modifier.fillMaxSize().windowInsetsPadding(topInsets), contentAlignment = Alignment.TopCenter) {
                UsageScreen(
                    settings = settings,
                    usage = AppGraph.usage,
                    onBack = { screen = usageFrom },
                    modifier = Modifier.widthIn(max = 640.dp),
                )
            }
            Screen.CHAT -> {
                val card = resultCard
                @Composable
                fun withDrawer(content: @Composable () -> Unit) = ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = drawerState.isOpen,
                    scrimColor = c.scrim,
                    drawerContent = {
                        ModalDrawerSheet(
                            drawerState = drawerState,
                            modifier = Modifier.width(318.dp),
                            drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
                            drawerContainerColor = c.surface,
                            windowInsets = WindowInsets(0, 0, 0, 0),
                        ) {
                            drawer(Modifier.fillMaxWidth())
                        }
                    },
                    content = content,
                )
                when {
                    fold.mode == FoldMode.TWO_PANE -> Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(LIST_RAIL).fillMaxHeight().background(c.surface)) {
                            drawer(Modifier.fillMaxWidth())
                        }
                        Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
                        Box(Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(topInsets), contentAlignment = Alignment.TopCenter) {
                            chatPane(false, Modifier.widthIn(max = 560.dp), ChatPaneLayout.NORMAL, current to draftState)
                        }
                    }
                    // Board UnfoldedFlex: the whole screen; opening the device flat again returns to the chat.
                    fold.mode == FoldMode.FLEX && card != null -> FlexScreen(
                        pane = card,
                        // While the agent answers here, its live text; otherwise the newest reply.
                        reply = FoldLayoutPolicy.flexReply(messages, runningHere, streaming),
                        outdated = FoldLayoutPolicy.cardIsOutdated(messages, card),
                        onAction = onResultAction,
                        runningHere = runningHere,
                        liveSteps = liveSteps,
                        onVoice = { spoken ->
                            if (!vm.send(spoken)) Toast.makeText(context, tr("You can speak when the task in the other chat finishes", "다른 대화의 작업이 끝나면 말할 수 있어요"), Toast.LENGTH_SHORT).show()
                        },
                        onStop = { vm.stop() },
                        modifier = Modifier.fillMaxSize().windowInsetsPadding(topInsets),
                    )
                    // Board Unfolded / UnfoldedPhotos: the chat, then the conversation's last card large.
                    fold.mode == FoldMode.RESULT_PANE && card != null -> {
                        @Composable
                        fun panes() = Row(Modifier.fillMaxSize()) {
                            if (fold.listRail) {
                                Box(Modifier.width(LIST_RAIL).fillMaxHeight().background(c.surface)) {
                                    drawer(Modifier.fillMaxWidth())
                                }
                                Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
                            }
                            Box(Modifier.width(chatColumn).fillMaxHeight().windowInsetsPadding(topInsets)) {
                                chatPane(!fold.listRail, Modifier.fillMaxSize(), ChatPaneLayout.BESIDE_RESULT, current to draftState)
                            }
                            Box(Modifier.width(1.dp).fillMaxHeight().background(c.line))
                            ResultPane(card, onResultAction, Modifier.weight(1f).fillMaxHeight().windowInsetsPadding(topInsets))
                        }
                        if (fold.listRail) panes() else withDrawer { panes() }
                    }
                    else -> withDrawer {
                        Box(Modifier.fillMaxSize().background(c.bg).windowInsetsPadding(topInsets)) {
                            // Board UnfoldedSplit: a small window beside the app being operated shows the progress only.
                            val layout = if (fold.mode == FoldMode.SPLIT_PROGRESS) ChatPaneLayout.PROGRESS else ChatPaneLayout.NORMAL
                            chatPane(true, Modifier.fillMaxSize(), layout, current to draftState)
                        }
                    }
                }
            }
        } } }
    }

    var crash by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        crash = withContext(Dispatchers.IO) { com.phoneuse.app.CrashLog.read(context) }
        if (crash != null) Stats.count(Step.APP_STOPPED)
    }
    crash?.let { note ->
        fun close() {
            com.phoneuse.app.CrashLog.clear(context)
            crash = null
        }
        AlertDialog(
            onDismissRequest = ::close,
            containerColor = c.surface,
            title = { Text(tr("Sorry, I stopped last time", "지난번에 갑자기 멈췄어요. 죄송해요"), fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = c.text) },
            text = {
                Text(
                    tr(
                        "A short report helps fix it: your phone's model and where in my code it broke. No chats, and nothing from your screen.",
                        "짧은 보고서를 보내 주시면 고치는 데 도움이 돼요. 폰 모델과 코드의 어디가 문제였는지만 담겨요. 대화나 화면 내용은 없어요.",
                    ),
                    fontSize = 15.sp, lineHeight = 22.sp, color = c.textSub,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    com.phoneuse.app.CrashLog.send(context, note)
                    close()
                }) { Text(tr("Send report", "보고서 보내기"), color = c.accentText) }
            },
            dismissButton = { TextButton(onClick = ::close) { Text(tr("Not now", "나중에"), color = c.textSub) } },
        )
    }

    if (sheetOpen) {
        ModelSheet(
            model = model,
            fast = fast,
            effort = effort,
            onModel = { scope.launch { settings.setModel(it) } },
            auto = modelAuto,
            onAuto = if (modelChoices.autoSupported) ({ scope.launch { settings.setModelAuto() } }) else null,
            onFast = { scope.launch { settings.setFastMode(it) } },
            onEffort = { scope.launch { settings.setReasoningEffort(it) } },
            onDismiss = { sheetOpen = false },
            choices = modelChoices,
        )
    }
    }
}
