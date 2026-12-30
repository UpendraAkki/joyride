package com.phoneuse.overlay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntSize
import androidx.core.content.ContextCompat
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.phoneuse.app.AppGraph
import com.phoneuse.app.ThemeMode
import com.phoneuse.app.said
import com.phoneuse.assist.AssistVoiceActivity
import com.phoneuse.assist.VoiceBridge
import com.phoneuse.screen.Bounds
import com.phoneuse.service.OverlayHooks
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.ui.chat.PanelDraft
import com.phoneuse.ui.theme.PhoneUseTheme
import com.phoneuse.ui.theme.isDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Three accessibility-overlay windows, bottom to top: touch blocker, border glow, steering dock.
 * All window mutations happen on the main thread.
 */
class OverlayManager(private val service: PhoneUseAccessibilityService) : OverlayHooks, CardSink {

    override val state = MutableStateFlow(AgentUiState())

    /** Bumped to ask the dock to drop text-field focus; the dock clears focus on every change. */
    private val focusClears = MutableStateFlow(0)

    var onStop: () -> Unit = {}

    /** The screen went dark while the agent worked: the power button is a Stop everyone can find without looking. */
    var onScreenOff: () -> Unit = {}
    var onSteer: (String) -> Boolean = { false }
    override var onCardResult: (id: Long, result: String) -> Boolean = { _, _ -> false }
    override var onClosed: () -> Unit = {}

    @Volatile
    override var isClosed = false
        private set

    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private val displayManager = service.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val main = Handler(Looper.getMainLooper())
    private val owner = OverlayLifecycleOwner()

    private var blocker: View? = null
    private var border: ComposeView? = null
    private var dock: ComposeView? = null
    /** Touch layer over the cursor's card: hold it and slide sideways to page through what the agent said. */
    private var talk: ComposeView? = null
    private var talkParams: WindowManager.LayoutParams? = null
    private val bubble = MutableStateFlow<BubbleBox?>(null)
    private val placeTalkLater = Runnable { placeTalk() }
    /** The card's hold-and-swipe state: the talk layer's gesture writes it, the border layer draws it. New per show. */
    private var pager = CardPager()
    /** What the card pages through now, and the page a hold starts on (set by the border layer as it draws). */
    private var cardPages: List<String> = emptyList()
    private var cardStart = 0
    /** After a hold is let go, the page read stays this long before the card goes back to its live line. */
    private val endBrowse = Runnable { if (!pager.touching) pager.browsing = false }

    /** A finger is on the cursor's card, or the page it let go on is still up to be read (see [pinBrowse]). Main thread. */
    val cardInUse: Boolean get() = pager.touching || pager.browsing

    /** The bot's follow-up question after its run ended, waiting for a typed reply (see [holdForReply]). */
    private class ReplyHold(
        val question: String,
        val onAnswer: (String) -> Unit,
        val onClose: () -> Unit,
        val onDropped: () -> Unit,
    )
    private var replyHold by mutableStateOf<ReplyHold?>(null)
    /** The held question is on the card now (it waits for the final reply to be read first): its one-tap answer shows. */
    private var questionShown by mutableStateOf(false)
    /** The reply bar's one-tap answer to the held question ("Yes"), once it is on the card. */
    private val questionChip: String? get() = if (questionShown) ReplyChips.yes(replyHold?.question) else null
    /** Says the held question once the final reply before it has been read (see [holdForReply]). */
    private var askLater: Runnable? = null
    /** The final reply the card is playing ([Said.whole]): its id, and when the card first showed it (uptime ms). */
    private var replySeen: Pair<Long, Long>? = null
    /** Up after a run ended (holding its question or the reply just sent): the next run's [show] starts afresh. */
    private var lingering by mutableStateOf(false)
    /** A reply was sent and no run has taken the overlay over since: it goes away by itself. */
    private val answerTimeout = Runnable { if (shown && lingering && replyHold == null) hide() }
    private var blockerParams: WindowManager.LayoutParams? = null
    private var borderParams: WindowManager.LayoutParams? = null
    private var dockParams: WindowManager.LayoutParams? = null
    private var dockFitInsets = 0

    @Volatile
    private var shown = false
    private var blocking = true
    private var inputFocusable = false
    private var handoffId: Long? = null
    private var handoffAtBottom = false
    private var movedFrom: Bounds? = null
    private var handoffWindows = HandoffWindows()
    private var handoffSize by mutableStateOf<IntSize?>(null)

    /** The dock folded to one line (#18); kept across runs until the app process ends. */
    /** Folded by default: a small control bar floating at the bottom. It opens for typing or a card. */
    private var dockCollapsed by mutableStateOf(true)
    /** Whether the dock window is laid out as that pill now (see [syncIsland]). */
    private var island = false
    /** True while a screenshot is being taken: the cursor's label steps aside, the rest stays put. */
    private val capturing = MutableStateFlow(false)
    private var dockAtTop by mutableStateOf(false)

    /** Where the user dragged the folded dock (window top-left, display coordinates); wins over [islandSpot]. */
    private var islandAt: Pair<Int, Int>? = null
    /** Where the small Stop button first went in this run. It comes back there, whatever the app shows: a Stop that moves is missed. */
    private var pillHome: Pair<Bounds, Pair<Int, Int>>? = null
    /** Where the dock (reply bar, folded dock or panel) is on the screen, for the cursor's card to keep clear of. */
    private val dockBox = mutableStateOf<Bounds?>(null)
    private val readDockBox = Runnable {
        val v = dock
        if (!shown || v == null || !v.isAttachedToWindow || v.width <= 0) return@Runnable
        val at = IntArray(2)
        v.getLocationOnScreen(at)
        val b = Bounds(at[0], at[1], at[0] + v.width, at[1] + v.height)
        if (dockBox.value != b) dockBox.value = b
    }

    /** Reads where the dock is once the window has moved there (a few frames after it is laid out or placed). */
    private fun trackDock() {
        main.removeCallbacks(readDockBox)
        main.postDelayed(readDockBox, DOCK_READ_DELAY_MS)
    }

    /** After the run: the reply bar folded into a small round button, because the user went on using the app. */
    private var replyFolded by mutableStateOf(false)

    /** Where the folded dock was when the current drag began (window coordinates). */
    private var dragFrom: Pair<Int, Int> = 0 to 0
    private val dockGravity get() = if (dockAtTop) Gravity.TOP else Gravity.BOTTOM
    private var passDepth = 0
    private var dockHideDepth = 0
    private var captureDepth = 0

    /** Captures that nothing of ours may be on. */
    private var bareDepth = 0

    /** While the voice sheet is up for the dock's 🎤: the dock hides and touches pass to it. */
    private var voiceRequest: Int? = null
    private val listening: Boolean get() = voiceRequest != null
    private var closing = false
    private var panelDraft: PanelDraft? = null

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Not while the phone is handed over: what they do there may well need that button.
            if (shown && !lingering && !closing && state.value.card !is DockCard.HandOff) onScreenOff()
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (shown) relayout()
        }
    }

    /**
     * Adds the overlay's windows. Throws when the system refuses them (BadTokenException while the service is
     * between connections); then nothing stays added and a later show() tries again.
     */
    fun show(conversationId: Long? = null): Unit = onMain {
        if (isClosed) return@onMain
        if (shown) {
            if (!lingering && !closing) return@onMain
            // Still up after the last run ended (its reply being read, its question, or the reply just sent): the new
            // run starts clean, with fresh windows, cursor, card and composer.
            hide()
        }
        shown = true
        closing = false
        focus.value = null
        // Their last touch was to ask for this: nothing to wait for.
        UserHands.handBack()
        // The typing sound loads now, so the first line's ticks are not lost to a sound still loading.
        TypeTicks.get(service)
        dockCollapsed = true
        island = false
        pillHome = null
        owner.resume()
        try {
            addWindows(conversationId)
        } catch (e: RuntimeException) {
            hide()
            throw e
        }
    }

    private fun addWindows(conversationId: Long?) {
        val bp = fullScreenParams(touchable = true)
        val blockerView = View(service).apply { setOnTouchListener { _, _ -> true } }
        wm.addView(blockerView, bp)
        blocker = blockerView
        blockerParams = bp

        val pg = CardPager().also { pager = it }
        val gp = fullScreenParams(touchable = false)
        val borderView = composeView {
            val s by state.collectAsState()
            val marks by touches.collectAsState()
            val pointer by cursor.collectAsState()
            val shooting by capturing.collectAsState()
            val holding = replyHold != null
            // After the run the glow goes: the phone is the person's again, the cursor only waits for their reply.
            BorderGlow(s.phase, shown = !lingering)
            TouchMarks(marks)
            val box by focus.collectAsState()
            FocusRing(box) { id -> if (focus.value?.id == id) focus.value = null }
            // While a card waits, the cursor asks its question; otherwise it says the agent's latest words (after the
            // run, its follow-up question, which stays until answered; the final reply before it plays out first).
            val asking = s.card?.let { c -> c.spoken()?.let { Said(ASK_ID_BASE + c.id, it) } }
            val latest = s.said
            SideEffect {
                if (latest != null && latest.whole && replySeen?.first != latest.id) {
                    replySeen = latest.id to android.os.SystemClock.uptimeMillis()
                }
            }
            val speech = rememberSpeech(
                asking ?: latest,
                keep = asking != null || holding && latest?.whole != true,
                // Held for the person after the run: the final reply's last page stays instead of going.
                stay = holding && asking == null,
            )
            val run = remember(s.saidLog, asking?.text) { RunPages.of(s.saidLog, asking?.text) }
            SideEffect {
                cardPages = run.pages
                cardStart = run.start(speech, asking != null)
            }
            // A new line ends a page read that was left on the card.
            LaunchedEffect(s.said?.id, asking?.id) {
                if (!pg.touching && pg.browsing) {
                    main.removeCallbacks(endBrowse)
                    pg.browsing = false
                }
            }
            AgentCursor(
                pointer, capturing = shooting, phase = s.phase, say = speech, pager = pg, pages = run.pages, onBubble = ::setBubble,
                avoid = box?.takeIf { !it.leaving }?.bounds,
                keepClear = dockBox.value,
            )
        }
        wm.addView(borderView, gp)
        border = borderView
        borderParams = gp

        val tp = fullScreenParams(touchable = false).apply {
            width = 1
            height = 1
            gravity = Gravity.TOP or Gravity.START
            title = "PhoneUse talk"
        }
        val talkView = composeView {
            val gesture = rememberHoldToPage(
                pg,
                canGo = { step -> PagerMath.canGo(pg.index, cardPages.size, step) },
                onPage = { step -> pg.index = (pg.index + step).coerceIn(0, (cardPages.size - 1).coerceAtLeast(0)) },
                // Any touch here is the person's: the agent's next gesture waits for their hands.
                onTouch = { UserHands.touched(onApp = false) },
                onStart = ::startBrowse,
                onEnd = ::pinBrowse,
            )
            // A still finger sends no events: keep the agent waiting for as long as the card is held.
            LaunchedEffect(pg.touching) {
                while (pg.touching) {
                    UserHands.touched(onApp = false)
                    delay(HANDS_TICK_MS)
                }
            }
            CardTouchLayer(gesture, onStep = { step ->
                startBrowse()
                if (PagerMath.canGo(pg.index, cardPages.size, step)) {
                    pg.turn = step
                    pg.index += step
                }
                pinBrowse()
            })
        }
        wm.addView(talkView, tp)
        talk = talkView
        talkParams = tp

        val dp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            DOCK_BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = dockGravity
            @Suppress("DEPRECATION") // the replacement (setFitInsetsTypes) does not cover IME resizing on API 30
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            title = "PhoneUse dock"
        }
        val draft = PanelDraft(conversationId)
        panelDraft = draft
        val dockView = composeView {
            val s by state.collectAsState()
            val clears by focusClears.collectAsState()
            val handoff = s.card as? DockCard.HandOff
            val folded = dockCollapsed
            val afterRun = lingering
            val replying = replyHold != null
            SideEffect {
                setHandoff(handoff?.id)
                syncIsland(folded)
            }
            DockContent(
                afterRun = afterRun,
                replyOpen = replying,
                onReply = { draft.submit { text -> answerReply(text) } },
                onCloseReply = { closeReply() },
                state = s,
                draft = draft.value,
                onDraftChange = {
                    draft.value = it
                    // Someone still typing what to do instead is waited for, however slowly they type.
                    if (inputFocusable) UserHands.hold(TYPING_MS)
                },
                focusClears = clears,
                onStop = { onStop() },
                onSubmit = { card ->
                    shown && !closing && card == state.value.card && draft.submit { text ->
                        submitDockText(card, text, onCardResult, onSteer)
                    }.also { sent -> if (sent) UserHands.handBack() }
                },
                onCardResult = { id, result ->
                    // An answer is also "go on": nothing said or touched before it holds the task back.
                    UserHands.handBack()
                    onCardResult(id, result)
                },
                onInputFocus = { setInputFocusable(it) },
                onVoice = { startVoice(draft::appendSpeech) },
                onMoveHandoff = {
                    if (handoff != null && state.value.card == handoff) moveHandoff()
                },
                handoffSize = handoffSize,
                collapsed = dockCollapsed,
                onCollapse = { dockCollapsed = it },
                atTop = dockAtTop,
                replyFolded = replyFolded,
                onUnfoldReply = { replyFolded = false },
                // What the person pointed at comes first; else the held question's one-tap answer.
                pointSuggestion = pointAsk?.question ?: questionChip,
                onPointSuggestion = {
                    val a = pointAsk
                    if (a != null) answerReply(a.message, shownAs = a.question) else questionChip?.let { answerReply(it) }
                },
                replyAsks = !replyHold?.question.isNullOrEmpty(),
                onIslandDrag = { start, dx, dy ->
                    if (start) dragFrom = islandOrigin()
                    if (!start) dragIsland(dragFrom, dx, dy)
                },
                onMovePanel = {
                    if (shown && !closing && state.value.card !is DockCard.HandOff && handoffId == null) {
                        dockAtTop = !dockAtTop
                        dp.gravity = dockGravity
                        applyState()
                    }
                },
            )
        }
        dockView.setOnTouchListener { _, e ->
            // A touch outside the dock that is not one of the agent's own gestures is the person's.
            if (e.actionMasked == android.view.MotionEvent.ACTION_OUTSIDE && passDepth == 0 && !OwnTouch.isOwn(e.eventTime)) {
                UserHands.touched()
                // After the run, using the app folds the reply bar into a small button, out of the way of its buttons.
                if (lingering && replyHold != null && !inputFocusable && draft.value.text.isBlank()) replyFolded = true
            }
            false
        }
        wm.addView(dockView, dp)
        dock = dockView
        dockParams = dp
        dockFitInsets = dp.fitInsetsTypes
        syncIsland(dockCollapsed)
        dockView.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) {
                positionHandoff()
                placeIsland()
            }
            trackDock()
        }

        displayManager.registerDisplayListener(displayListener, main)
        ContextCompat.registerReceiver(service, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        applyState()
    }

    fun hide(): Unit = onMain {
        if (!shown) return@onMain
        shown = false
        island = false
        cursor.value = null
        focus.value = null
        dockBox.value = null
        // A question still waiting for its reply is dropped without its callbacks: whoever hides the overlay (the
        // run releasing it, the next run taking it over) already knows.
        val dropped = replyHold
        replyHold = null
        questionShown = false
        replyFolded = false
        lingering = false
        grabJob?.cancel()
        grabJob = null
        pointAsk = null
        syncGrab()
        main.removeCallbacks(answerTimeout)
        askLater?.let(main::removeCallbacks)
        askLater = null
        replySeen = null
        main.removeCallbacks(endBrowse)
        displayManager.unregisterDisplayListener(displayListener)
        // Never registered when the system refused the windows.
        runCatching { service.unregisterReceiver(screenOff) }
        main.removeCallbacks(placeTalkLater)
        for (v in listOfNotNull(dock, talk, border, blocker)) runCatching { wm.removeView(v) }
        talk = null
        talkParams = null
        bubble.value = null
        cardPages = emptyList()
        cardStart = 0
        dock = null
        border = null
        blocker = null
        blockerParams = null
        borderParams = null
        dockParams = null
        inputFocusable = false
        voiceRequest?.let(VoiceBridge::interrupt)
        voiceRequest = null
        panelDraft?.close()
        panelDraft = null
        handoffId = null
        handoffWindows = HandoffWindows()
        handoffSize = null
        owner.pause()
        dropped?.let { guardedCallback("reply hold dropped", it.onDropped) }
    }

    /**
     * After a run has ended, when the bot has a follow-up [question]: the overlay stays up (it is shown again if it
     * was already hidden), the phone is free to use (no touches are blocked), the cursor stays where it is and its card
     * types the question and keeps it, and the dock becomes a small reply bar ("Reply…" and OK, which turns into send
     * once something is typed). With no question (the user stays in the app), the card keeps the final reply instead.
     *
     * Sending calls [onAnswer] once with the trimmed, non-blank text; the card then shows that line as sent until the
     * next run takes the overlay over (or [ANSWER_WAIT_MS] passes, then it hides). ✕ hides the overlay and calls
     * [onClose]. Either way the hold ends there. It also ends, without either callback, when the next run engages the
     * overlay ([show] clears it and starts the run clean) or [hide] runs. A second call replaces the first question.
     * Main thread.
     */
    fun holdForReply(question: String?, onAnswer: (String) -> Unit, onClose: () -> Unit): Unit =
        holdForReply(question, onAnswer, onClose, onDropped = {})

    /**
     * After a run whose reply is read where the user is (they stay in the app): touches free, the border glow off,
     * the dock out of the way, while the cursor's card keeps playing the reply. It ends like a reply hold: the next
     * run's [show] starts clean, or [hide]. Main thread.
     */
    fun lingerAfterRun(): Unit = onMain {
        if (!shown || isClosed) return@onMain
        lingering = true
        blocking = false
        dockCollapsed = true
        state.update { it.copy(phase = AgentPhase.IDLE, card = null) }
        applyState()
    }

    /** [holdForReply], with [onDropped] called when the hold ends without an answer or ✕ (see [OverlaySession]). */
    internal fun holdForReply(
        question: String?,
        onAnswer: (String) -> Unit,
        onClose: () -> Unit,
        onDropped: () -> Unit,
    ): Unit = onMain {
        val q = question?.let(::plainText).orEmpty()
        // No question (the Stay ending): the final reply on the card is what waits; with nothing on screen to keep
        // (the overlay already went), there is nothing to hold.
        if (isClosed || (question != null && q.isEmpty()) || (question == null && !shown)) {
            guardedCallback("reply hold refused", onDropped)
            guardedCallback("reply hold refused", onClose)
            return@onMain
        }
        if (!shown) {
            // Already hidden (released early, or never shown this run): bring it back just for the question.
            state.value = AgentUiState()
            try {
                show(null)
            } catch (e: RuntimeException) {
                Log.w(TAG, "overlay refused for a follow-up question", e)
                guardedCallback("reply hold refused", onDropped)
                guardedCallback("reply hold refused", onClose)
                return@onMain
            }
        }
        val previous = replyHold
        val hold = ReplyHold(q, onAnswer, onClose, onDropped)
        replyHold = hold
        questionShown = false
        replyFolded = false
        lingering = true
        closing = false
        blocking = false
        dockCollapsed = true
        main.removeCallbacks(answerTimeout)
        askLater?.let(main::removeCallbacks)
        askLater = null
        state.update { it.copy(phase = AgentPhase.IDLE, card = null) }
        // The final reply just said is read first (the reply bar is already up); the question follows it. Without a
        // question the reply itself stays on the card (see rememberSpeech's stay).
        pointAsk = null
        if (q.isEmpty()) {
            applyState()
            syncGrab()
            previous?.let { guardedCallback("reply hold replaced", it.onDropped) }
            return@onMain
        }
        val ask = Runnable {
            askLater = null
            if (shown && replyHold === hold) {
                state.update { said(it, q) }
                questionShown = true
            }
        }
        val wait = replyLeftMs(q)
        if (wait > 0) {
            askLater = ask
            main.postDelayed(ask, wait)
        } else {
            ask.run()
        }
        applyState()
        syncGrab()
        previous?.let { guardedCallback("reply hold replaced", it.onDropped) }
    }

    /**
     * How much longer the card plays the final reply it is on (the run's [Said.whole] line), so a follow-up question
     * waits for it; 0 when there is none, or it already says [question]. Counted from when the card first showed the
     * reply, or from now if it has not drawn it yet.
     */
    private fun replyLeftMs(question: String): Long {
        val reply = state.value.said?.takeIf { it.whole && !it.mine } ?: return 0L
        if (reply.text == question) return 0L
        val now = android.os.SystemClock.uptimeMillis()
        val since = replySeen?.takeIf { it.first == reply.id }?.second ?: now
        return (showMs(reply.text) - (now - since)).coerceIn(0L, MAX_REPLY_WAIT_MS)
    }

    /** The reply bar's send: true when [text] went to the waiting question (the composer then clears). */
    private fun answerReply(text: String, shownAs: String? = null): Boolean {
        val t = text.trim()
        val hold = replyHold ?: return false
        if (t.isEmpty() || !shown) return false
        replyHold = null
        questionShown = false
        askLater?.let(main::removeCallbacks)
        askLater = null
        // The person's line, in blue, until the next run takes over.
        state.update { it.copy(said = Said((it.said?.id ?: 0) + 1, shownAs ?: t, mine = true)) }
        pointAsk = null
        syncGrab()
        main.removeCallbacks(answerTimeout)
        main.postDelayed(answerTimeout, ANSWER_WAIT_MS)
        dropInputFocus()
        guardedCallback("reply answer") { hold.onAnswer(t) }
        return true
    }

    /** The reply bar's OK: the overlay goes, then [ReplyHold.onClose]. */
    private fun closeReply() {
        val hold = replyHold ?: return
        replyHold = null
        questionShown = false
        // hide() would report the hold as dropped too: ✕ is reported as closed only.
        hide()
        guardedCallback("reply close", hold.onClose)
    }

    private inline fun guardedCallback(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.e(TAG, "$what failed", e)
        }
    }

    /** A hold or swipe on the card began: it shows its pages from the one on screen, and the touch layer grows. */
    private fun startBrowse() {
        main.removeCallbacks(endBrowse)
        if (!pager.browsing) {
            pager.index = cardStart.coerceIn(0, (cardPages.size - 1).coerceAtLeast(0))
            pager.turn = 0
            pager.browsing = cardPages.isNotEmpty()
        }
        placeTalk()
    }

    /** The finger lifted: the page read stays long enough to finish reading it, then the live line comes back. */
    private fun pinBrowse() {
        placeTalk()
        main.removeCallbacks(endBrowse)
        if (pager.browsing) main.postDelayed(endBrowse, readMs(cardPages.getOrNull(pager.index).orEmpty()))
    }

    /** On a normal return to chat let the current phrase finish before taking its microphone away. */
    suspend fun finishInput(runJob: Job) {
        closing = true
        voiceRequest?.let { VoiceBridge.finishForRun(it, runJob) }
    }

    private fun startVoice(append: (String) -> Unit) = onMain {
        if (!shown || closing || listening) return@onMain
        dropInputFocus()
        val id = VoiceBridge.request { text ->
            onMain {
                if (voiceRequest != VoiceBridge.activeSession.value) {
                    voiceRequest = null
                    applyState()
                }
                if (!text.isNullOrBlank()) append(text)
            }
        }
        voiceRequest = id
        applyState()
        try {
            service.startActivity(
                Intent(service, AssistVoiceActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    .putExtra(AssistVoiceActivity.EXTRA_BRIDGE_SESSION, id),
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "voice input could not start", e)
            VoiceBridge.deliver(id, null)
        }
    }

    /** Final teardown: fails any open card request, hides the windows and ends the lifecycle for good. */
    fun destroy() {
        if (!isClosed) {
            isClosed = true
            onClosed()
        }
        onMain {
            hide()
            work.cancel()
            owner.destroy()
        }
    }


    /** False while the user drives the phone themselves (hand-off). */
    override fun setBlocking(enabled: Boolean) = onMain {
        blocking = enabled
        applyState()
    }

    override suspend fun <T> passThrough(starts: List<Pair<Int, Int>>, block: suspend () -> T): T {
        if (!shown) return block()
        var hidesDock = false
        var entered = false
        try {
            // Not cancellable: the increment and the finally below must stay balanced.
            withContext(NonCancellableMain) {
                dropInputFocus()
                hidesDock = starts.any { (x, y) -> isInDock(x, y) }
                if (passDepth++ == 0) OwnTouch.begins(android.os.SystemClock.uptimeMillis())
                if (hidesDock) dockHideDepth++
                entered = true
                applyState()
            }
            awaitBlockerApplied(alsoDock = hidesDock)
            return block()
        } finally {
            if (entered) {
                withContext(NonCancellableMain) {
                    passDepth = (passDepth - 1).coerceAtLeast(0)
                    if (passDepth == 0) OwnTouch.ended(android.os.SystemClock.uptimeMillis())
                    if (hidesDock) dockHideDepth = (dockHideDepth - 1).coerceAtLeast(0)
                    applyState()
                }
            }
        }
    }

    override suspend fun <T> hiddenForCapture(all: Boolean, block: suspend () -> T): T {
        if (!shown) return block()
        var entered = false
        try {
            withContext(NonCancellableMain) {
                captureDepth++
                if (all) bareDepth++
                entered = true
                applyState()
            }
            // The dock and glow must be gone from the screen, not just marked hidden: wait for their next frame.
            awaitFramesCommitted(listOfNotNull(dock, border, talk.takeIf { all }))
            delay(APPLY_DELAY_MS)
            return block()
        } finally {
            if (entered) {
                withContext(NonCancellableMain) {
                    captureDepth = (captureDepth - 1).coerceAtLeast(0)
                    if (all) bareDepth = (bareDepth - 1).coerceAtLeast(0)
                    applyState()
                }
            }
        }
    }

    /**
     * Waits until the blocker's new flags reached the screen: its next frame is committed (the window was relaid
     * out with them), then one more frame for input to follow. A fixed delay was not enough on a busy phone:
     * the gesture landed on the blocker and was lost while it reported success.
     */
    private suspend fun awaitBlockerApplied(alsoDock: Boolean = false) {
        // A tap under the dock (a bottom bar's Delete, a camera shutter) also waits for the dock to stop taking
        // touches; waiting for the blocker alone let the gesture land on the dock and vanish while reporting OK.
        awaitFramesCommitted(listOfNotNull(blocker, dock.takeIf { alsoDock }))
        delay(APPLY_DELAY_MS)
    }

    /** Waits (at most [APPLIED_TIMEOUT_MS]) until each of [views] committed its next frame. */
    private suspend fun awaitFramesCommitted(views: List<View>) {
        if (views.isEmpty()) return
        withTimeoutOrNull(APPLIED_TIMEOUT_MS) {
            for (v in views) {
                suspendCancellableCoroutine<Unit> { cont ->
                    onMain {
                        v.viewTreeObserver.registerFrameCommitCallback { if (cont.isActive) cont.resume(Unit) }
                        v.invalidate()
                    }
                }
            }
        }
    }

    /** Touch marks the border layer draws (see [TouchMarks]); each removes itself after [TOUCH_MARK_MS]. */
    val touches = MutableStateFlow<List<TouchMark>>(emptyList())
    private var touchIds = 0L

    override fun showTouch(x: Int, y: Int, x2: Int?, y2: Int?, long: Boolean) {
        onMain {
            if (!shown) return@onMain
            val mark = TouchMark(++touchIds, x, y, x2, y2, long)
            touches.value = touches.value + mark
            main.postDelayed({ touches.value = touches.value - mark }, TOUCH_MARK_MS + if (long) 300 else 0)
        }
    }

    /** The agent's cursor (see [AgentCursor]); null until its first touch of a run. */
    val cursor = MutableStateFlow<CursorState?>(null)

    /** What the final reply is about, outlined (see [FocusRing]); null when there is none. */
    val focus = MutableStateFlow<FocusBox?>(null)
    private var focusIds = 0L
    /** The app the outlined thing is in: another app coming to the front takes the outline away. */
    private var focusPackage: String? = null

    /**
     * The reply is about [bounds] (screen pixels): the cursor glides to point at it, its tip at the thing's lower
     * right corner so the cursor itself covers as little of it as it can, and the outline draws itself around it.
     */
    fun showFocus(bounds: Bounds): Unit = onMain {
        if (!shown) return@onMain
        focusPackage = runCatching { service.rootInActiveWindow?.packageName?.toString() }.getOrNull()
        focus.value = FocusBox(++focusIds, bounds)
        val m = wm.currentWindowMetrics.bounds
        val size = CURSOR_SIZE.value * service.resources.displayMetrics.density
        val w = bounds.right - bounds.left
        val h = bounds.bottom - bounds.top
        val inset = minOf(10f * service.resources.displayMetrics.density, w / 4f, h / 4f)
        val x = (bounds.right - inset).coerceIn(0f, (m.width() - size * 0.8f).coerceAtLeast(0f))
        val y = (bounds.bottom - inset).coerceIn(0f, (m.height() - size * 0.8f).coerceAtLeast(0f))
        cursor.value = CursorState(x.roundToInt(), y.roundToInt(), "")
        syncGrab()
    }

    /**
     * After the run, a small touchable window over the cursor so the person can pick it up and drag it onto
     * something; while a run acts there is none (the agent's own taps land where the cursor is).
     */
    private var grab: ComposeView? = null
    private var grabParams: WindowManager.LayoutParams? = null
    private val grabFrom = FloatArray(4)
    private var grabMoved = false
    private var grabJob: kotlinx.coroutines.Job? = null
    private val work = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)

    /** What the person dragged the cursor onto, as a question the reply bar offers (see [PointSuggestions]). */
    private data class PointAsk(val question: String, val message: String)
    private var pointAsk by mutableStateOf<PointAsk?>(null)

    /** The cursor's tip on the screen now (its resting spot before any touch). */
    private fun cursorTip(): Pair<Int, Int> {
        cursor.value?.let { return it.x to it.y }
        val m = wm.currentWindowMetrics.bounds
        return (m.width() * 0.34f).roundToInt() to (m.height() * 0.42f).roundToInt()
    }

    /** Adds, moves or removes the grab window to match the cursor. Main thread. */
    private fun syncGrab() {
        val want = shown && !isClosed && lingering && replyHold != null && handoffId == null
        if (!want) {
            grab?.let { v -> runCatching { wm.removeView(v) } }
            grab = null
            grabParams = null
            return
        }
        val dm = service.resources.displayMetrics
        val size = (CURSOR_SIZE.value * dm.density).roundToInt()
        val (tx, ty) = cursorTip()
        val x = (tx - size * com.phoneuse.ui.theme.EYE_CURSOR_TIP).roundToInt()
        val y = (ty - size * com.phoneuse.ui.theme.EYE_CURSOR_TIP).roundToInt()
        val p = grabParams
        val v = grab
        if (p == null || v == null) {
            val np = WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                this.x = x
                this.y = y
                title = "PhoneUse cursor grab"
            }
            val nv = composeView { CursorGrab(::onGrab) }
            try {
                wm.addView(nv, np)
            } catch (e: RuntimeException) {
                Log.w(TAG, "cursor grab refused", e)
                return
            }
            grab = nv
            grabParams = np
            return
        }
        if (p.x == x && p.y == y) return
        p.x = x
        p.y = y
        update(v, p)
    }

    /** The person's finger on the cursor: [action] 0 down, 1 move, 2 up, 3 cancel; raw screen coordinates. */
    private fun onGrab(action: Int, rawX: Float, rawY: Float) {
        if (!shown || !lingering) return
        UserHands.touched()
        when (action) {
            0 -> {
                val (tx, ty) = cursorTip()
                grabFrom[0] = rawX
                grabFrom[1] = rawY
                grabFrom[2] = tx.toFloat()
                grabFrom[3] = ty.toFloat()
                grabMoved = false
            }
            1 -> {
                val dx = rawX - grabFrom[0]
                val dy = rawY - grabFrom[1]
                val slop = android.view.ViewConfiguration.get(service).scaledTouchSlop
                if (!grabMoved && dx * dx + dy * dy < slop * slop) return
                if (!grabMoved) {
                    grabMoved = true
                    // Pointing somewhere else: the reply's outline goes.
                    dropFocus()
                    grabJob?.cancel()
                    pointAsk = null
                }
                val m = wm.currentWindowMetrics.bounds
                val x = (grabFrom[2] + dx).roundToInt().coerceIn(0, m.width() - 1)
                val y = (grabFrom[3] + dy).roundToInt().coerceIn(0, m.height() - 1)
                cursor.value = CursorState(x, y, "", held = true)
                syncGrab()
            }
            else -> {
                if (!grabMoved) return
                grabMoved = false
                val (x, y) = cursorTip()
                cursor.value = CursorState(x, y, "")
                syncGrab()
                suggestFor(x, y)
            }
        }
    }

    /**
     * Works out what the cursor was dropped on and offers the most fitting question about it in the reply bar (see
     * [PointSuggestions]): one tap asks the bot, which sees the screen and where the cursor points. No model call.
     */
    private fun suggestFor(x: Int, y: Int) {
        grabJob?.cancel()
        grabJob = work.launch {
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { com.phoneuse.service.PointMode.targetAt(service, x, y) }.getOrNull()
            } ?: return@launch
            val (target, label) = found
            val pick = com.phoneuse.service.PointSuggestions.candidates(target, answered = false).firstOrNull { !it.act } ?: return@launch
            if (!shown || replyHold == null) return@launch
            val where = label ?: "the spot $x,$y"
            pointAsk = PointAsk(pick.label, "${pick.prompt} (I'm pointing at $where on the screen, at $x,$y.)")
            // Folded away: the bar comes back to offer it.
            replyFolded = false
        }
    }

    /** The outline animates away (see [FocusBox.leaving]). Any thread. */
    fun dropFocus(): Unit = onMain {
        val f = focus.value ?: return@onMain
        if (!f.leaving) focus.value = f.copy(leaving = true)
    }

    /**
     * An event from the app under the overlay. The person scrolling it (a scroll right after their touch) or another
     * app coming to the front means the outlined thing has moved or gone: the outline animates away. A scroll with no
     * touch of theirs (a carousel turning by itself) leaves it.
     */
    internal fun onAppEvent(type: Int, packageName: CharSequence?) {
        if (focus.value == null) return
        val pkg = packageName?.toString() ?: return
        if (pkg == service.packageName) return
        val drop = when (type) {
            android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SCROLLED -> UserHands.touchedWithin(SCROLL_AFTER_TOUCH_MS)
            android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ->
                pkg != focusPackage || UserHands.touchedWithin(SCROLL_AFTER_TOUCH_MS)
            else -> false
        }
        if (drop) dropFocus()
    }

    override suspend fun pointAt(x: Int, y: Int, label: String, wait: Boolean) {
        if (!shown) return
        val from = cursor.value
        cursor.value = CursorState(x, y, label)
        // Its first target it appears on; after that it is given time to glide there before the touch lands.
        val moved = from != null && (kotlin.math.abs(from.x - x) > CURSOR_NEAR_PX || kotlin.math.abs(from.y - y) > CURSOR_NEAR_PX)
        if (wait && moved) delay(CURSOR_GLIDE_MS.toLong())
    }

    override fun follow(stroke: com.phoneuse.agent.TouchStroke, label: String) {
        onMain {
            if (!shown) return@onMain
            val (x, y) = stroke.points.last()
            cursor.value = CursorState(x, y, label, track = stroke.takeIf { it.points.size > 1 })
        }
    }

    override suspend fun releaseInputFocus() {
        if (!shown) return
        val changed = withContext(NonCancellableMain) { dropInputFocus() }
        if (changed) delay(APPLY_DELAY_MS)
    }

    /** Main thread. Makes the dock non-focusable again and clears its text-field focus. True if it was focusable. */
    private fun dropInputFocus(): Boolean {
        focusClears.value++
        if (!inputFocusable) return false
        inputFocusable = false
        applyState()
        return true
    }

    private fun isInDock(x: Int, y: Int): Boolean {

        val d = dock ?: return false
        if (d.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        d.getLocationOnScreen(loc)
        return Rect(loc[0], loc[1], loc[0] + d.width, loc[1] + d.height).contains(x, y)
    }

    private fun setInputFocusable(focusable: Boolean) {
        if (focusable && state.value.card is DockCard.HandOff) return
        if (inputFocusable == focusable) return
        inputFocusable = focusable
        if (!lingering) if (focusable) UserHands.hold(TYPING_MS) else UserHands.letGo()
        placeIsland()
        applyState()
    }

    /**
     * Puts the folded dock (or the reply bar) where it covers none of the app's buttons, or where the user dragged it
     * (see [islandSpot]). While its text field has the keyboard, it sits at the bottom as before: the system keeps a
     * bottom window above the keyboard. Main thread.
     */
    private fun placeIsland() {
        if (!shown || !island || handoffId != null) return
        val v = dock ?: return
        val p = dockParams ?: return
        if (inputFocusable) {
            if (p.gravity == Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL && p.x == 0 && p.y == 0) return
            p.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            p.x = 0
            p.y = 0
            p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, false)
            p.fitInsetsTypes = dockFitInsets
            update(v, p)
            trackDock()
            return
        }
        if (v.width <= 0 || v.height <= 0) return
        val metrics = wm.currentWindowMetrics
        val display = metrics.bounds
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val area = Bounds(display.left + insets.left, display.top + insets.top, display.right - insets.right, display.bottom - insets.bottom)
        val controls = service.controller.lastShownTargets(display.width(), display.height())
        val margin = (ISLAND_MARGIN_DP * service.resources.displayMetrics.density).roundToInt()
        val pill = !lingering && v.width * 2 <= area.right - area.left
        // A turned or unfolded phone is a new place to look.
        val home = pillHome?.takeIf { pill && it.first == area }?.second
        val (x, y) = islandSpot(area, v.width, v.height, controls, margin, islandAt ?: home)
        if (pill && islandAt == null && home == null) pillHome = area to (x to y)
        val gravity = Gravity.TOP or Gravity.START
        if (p.gravity == gravity && p.x == x - display.left && p.y == y - display.top && p.fitInsetsTypes == 0) return
        p.gravity = gravity
        p.x = x - display.left
        p.y = y - display.top
        p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, true)
        p.fitInsetsTypes = 0
        update(v, p)
        trackDock()
    }

    /** The user drags the folded dock by ([dx], [dy]) since the drag began at [from] (its top-left on screen then). */
    private fun dragIsland(from: Pair<Int, Int>, dx: Float, dy: Float) {
        if (!shown || !island || inputFocusable) return
        islandAt = (from.first + dx.roundToInt()) to (from.second + dy.roundToInt())
        placeIsland()
    }

    /** The folded dock's top-left on the screen now, for a drag to start from. */
    private fun islandOrigin(): Pair<Int, Int> {
        val at = IntArray(2)
        dock?.getLocationOnScreen(at)
        return at[0] to at[1]
    }

    /**
     * Lays the dock window out as the small floating bar when it is [folded] and nothing needs the user, and as
     * the full panel otherwise. Main thread.
     */
    private fun syncIsland(folded: Boolean) {
        if (!shown || handoffId != null) return
        val params = dockParams ?: return
        // After the run the dock is only the reply bar (or nothing): the rest of the bottom row stays the app's.
        val want = lingering || compactDock(folded, state.value.card, false)
        if (want == island) return
        island = want
        // Only as wide as the bar itself, so the rest of that row of the screen still belongs to the app. It sits
        // above the navigation bar on every phone: no status bar, notch or camera hole is involved.
        params.x = 0
        params.y = 0
        params.width = if (want) WindowManager.LayoutParams.WRAP_CONTENT else WindowManager.LayoutParams.MATCH_PARENT
        params.gravity = if (want) Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else dockGravity
        // The full panel lays out inside the system bars as always; the island is placed in display coordinates.
        params.flags = withFlag(params.flags, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, false)
        params.fitInsetsTypes = dockFitInsets
        if (want) inputFocusable = false
        applyState()
        if (want) main.post { placeIsland() }
    }

    private fun setHandoff(id: Long?) {
        if (!shown || handoffId == id) return
        val params = dockParams ?: return
        handoffId = id
        island = false
        handoffAtBottom = false
        movedFrom = null
        handoffWindows = HandoffWindows()
        handoffSize = null
        params.y = 0
        params.x = 0
        params.width = if (id == null) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT
        params.gravity = if (id == null) dockGravity else Gravity.TOP or Gravity.CENTER_HORIZONTAL
        // Handoff positions use display coordinates. Apply the safe insets once, in positionHandoff.
        params.flags = withFlag(params.flags, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, id != null)
        params.fitInsetsTypes = if (id == null) dockFitInsets else 0
        params.layoutInDisplayCutoutMode = if (id == null) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        } else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        if (id != null) {
            inputFocusable = false
            service.refreshIgnoredWindows()
            positionHandoff()
        }
        applyState()
    }

    /** Window metadata, without reading nodes from a dialog or keyboard that opens during handoff. */
    internal fun onHandoffWindowsChanged(windows: List<AccessibilityWindowInfo>) {
        if (handoffId == null) return
        val next = HandoffWindows.from(windows.map { HandoffWindow(it.id, it.type, it.layer, it.frame()) })
        if (next == handoffWindows) return
        // A dialog or keyboard can replace the controls the user had moved the bar away from.
        if (next.appIds != handoffWindows.appIds || (next.keyboard == null) != (handoffWindows.keyboard == null)) {
            movedFrom = null
            handoffAtBottom = false
        }
        handoffWindows = next
        positionHandoff()
    }

    private fun AccessibilityWindowInfo.frame(): Bounds {
        val r = Rect()
        getBoundsInScreen(r)
        return Bounds(r.left, r.top, r.right, r.bottom)
    }

    private fun moveHandoff() {
        val v = dock ?: return
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        // Even a control absent from the tree can be reached by vacating the current touch region.
        positionHandoff(moveFrom = Bounds(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height))
    }

    private fun positionHandoff(moveFrom: Bounds? = null) {
        if (handoffId == null) return
        val v = dock ?: return
        val p = dockParams ?: return
        val metrics = wm.currentWindowMetrics
        val display = metrics.bounds
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val area = Bounds(
            display.left + insets.left, display.top + insets.top,
            display.right - insets.right, display.bottom - insets.bottom,
        )
        val ime = handoffWindows.keyboard
        val density = service.resources.displayMetrics.density
        val minHeight = (HANDOFF_BAR_COLLAPSED_DP * density).roundToInt()
        if (moveFrom != null) movedFrom = moveFrom
        val usable = handoffArea(area, ime, minHeight, movedFrom)
        // Bound the expanded instructions as well. Move needs room to uncover the previous footprint.
        handoffSize = IntSize(
            (usable.right - usable.left).coerceAtLeast(0),
            handoffBarMaxHeight(usable.bottom - usable.top, minHeight),
        )
        if (moveFrom != null) {
            handoffAtBottom = moveFrom.centerY <= usable.centerY
        }
        val controls = service.controller.lastShownControls(handoffWindows, display.width(), display.height())
        val dialog = handoffWindows.dialog?.takeUnless { it.contains(usable) }
        val avoid = controls.targets + listOfNotNull(dialog, movedFrom)
        val containers = controls.containers + listOfNotNull(ime?.takeUnless { it.contains(usable) })
        val y = handoffBarTop(
            usable, v.width, v.height, avoid, handoffAtBottom, containers, clearance = (8 * density).roundToInt(),
        ) - display.top
        val x = usable.centerX - display.centerX()
        if (p.x != x || p.y != y) {
            p.x = x
            p.y = y
            update(v, p)
        }
    }

    /** Recomputes flags and visibility of all windows from the current counters. Main thread only. */
    private fun applyState() {
        if (!shown) return
        blocker?.let { v ->
            val p = blockerParams ?: return@let
            // The person may use the phone while the agent runs: the blocker never takes their touches now. The dock
            // window notices them (an outside touch) and the agent's next gesture waits (UserHands).
            val touchable = false && blocking && passDepth == 0 && !listening
            p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, !touchable)
            update(v, p)
        }
        // Hidden for a capture by alpha, not visibility: the view keeps drawing (an empty frame), so the frame
        // commit that awaitFramesCommitted waits for comes promptly.
        // The glow and the pointer stay on screen through a capture: blinking them on every step read as a glitch.
        capturing.value = captureDepth > 0
        placeTalk()
        border?.alpha = if (bareDepth > 0) 0f else 1f
        talk?.alpha = if (bareDepth > 0) 0f else 1f
        dock?.let { v ->
            val p = dockParams ?: return@let
            p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, !inputFocusable)
            val dockHidden = dockHideDepth > 0 || listening
            p.flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, dockHidden)
            // Hidden by alpha, not visibility, like the border: it keeps drawing, so its frame commit comes promptly.
            // The small bar stays through a capture too (the agent is told to ignore it): no blinking.
            v.alpha = if ((captureDepth > 0 && !island) || bareDepth > 0 || dockHidden) 0f else 1f
            update(v, p)
        }
    }

    /** The pill moved or changed size: lay the touch layer over it once it settles (not on every typed letter). */
    private fun setBubble(box: BubbleBox?) {
        if (bubble.value == box) return
        bubble.value = box
        main.removeCallbacks(placeTalkLater)
        main.postDelayed(placeTalkLater, if (box == null) 0L else TALK_SETTLE_MS)
    }

    /**
     * Over the card while it shows, touchable only between the agent's own gestures (so they never land on it). While
     * a finger is on it, it also covers the arrows beside the card (a second finger can tap them) and the dots under
     * it, and stays touchable until the finger lifts. The gesture reads screen coordinates, so growing mid-gesture is
     * fine.
     */
    private fun placeTalk() {
        val v = talk ?: return
        val p = talkParams ?: return
        val b = bubble.value
        val held = pager.touching
        val dm = service.resources.displayMetrics
        val (x, y, width, height) = when {
            b != null && held -> {
                val side = (TALK_ARROW_DP * dm.density).roundToInt()
                val left = (b.x - side).coerceAtLeast(0)
                val right = (b.x + b.width + side).coerceAtMost(dm.widthPixels).coerceAtLeast(left + 1)
                listOf(left, b.y, right - left, b.height + (TALK_DOTS_DP * dm.density).roundToInt())
            }
            b != null -> listOf(b.x, b.y, b.width, b.height)
            else -> listOf(p.x, p.y, 1, 1)
        }
        val touchable = b != null && !listening && (held || passDepth == 0 && captureDepth == 0)
        val flags = withFlag(p.flags, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, !touchable)
        // Nothing changed: no relayout (this runs on every state change).
        if (p.x == x && p.y == y && p.width == width && p.height == height && p.flags == flags) return
        p.x = x
        p.y = y
        p.width = width
        p.height = height
        p.flags = flags
        update(v, p)
    }

    private fun update(v: View, p: WindowManager.LayoutParams) {
        // The "windows changed" event this causes is ours, not the app's (see IdleWaiter.ownWindowsChanged).
        service.idleWaiter.ownWindowsChanged()
        try {
            wm.updateViewLayout(v, p)
        } catch (e: RuntimeException) {
            Log.w(TAG, "updateViewLayout failed", e)
        }
    }

    /** Re-applies layout params after a display change (fold/unfold, rotation). */
    private fun relayout() {
        positionHandoff()
        blocker?.let { v -> blockerParams?.let { update(v, it) } }
        border?.let { v -> borderParams?.let { update(v, it) } }
        dock?.let { v -> dockParams?.let { update(v, it) } }
    }

    private fun fullScreenParams(touchable: Boolean): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = if (touchable) "PhoneUse blocker" else "PhoneUse border"
        }

    private fun composeView(content: @androidx.compose.runtime.Composable () -> Unit): ComposeView =
        ComposeView(service).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                // Loaded at process start, long before an overlay can come up; SYSTEM only covers a cold read.
                val mode by AppGraph.themeMode.collectAsState()
                PhoneUseTheme(isDark(mode ?: ThemeMode.SYSTEM)) { content() }
            }
        }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private fun withFlag(flags: Int, flag: Int, on: Boolean): Int = if (on) flags or flag else flags and flag.inv()

    private companion object {
        /** A run never holds the screen on longer than this, even if the overlay is never hidden. */
        const val TAG = "PhoneUse"
        const val APPLY_DELAY_MS = 32L
        /** The longest a gesture waits for the blocker to stop taking touches (a frame that never comes). */
        const val APPLIED_TIMEOUT_MS = 400L
        /** How long a touch mark stays on screen. */
        const val TOUCH_MARK_MS = 700L
        /** A target this close to the cursor needs no glide. */
        const val CURSOR_NEAR_PX = 24
        /** The pill's touch layer follows it after this pause, not on every letter typed. */
        const val TALK_SETTLE_MS = 180L

        /** Space between the folded dock and the screen's edges or the app's buttons. */
        const val ISLAND_MARGIN_DP = 8f
        /** A moved window reports its new place on screen after its next frames are laid out. */
        const val DOCK_READ_DELAY_MS = 80L

        /** A scroll this soon after the person's touch is theirs. */
        const val SCROLL_AFTER_TOUCH_MS = 1_500L
        /** While the card is held, its touch layer reaches this far beside it (the arrows) and below it (the dots). */
        const val TALK_ARROW_DP = 46f
        const val TALK_DOTS_DP = 24f
        /** How often a held card tells the agent the person's hands are still on the screen. */
        const val HANDS_TICK_MS = 500L
        /** How long after their last letter someone typing to the agent is waited for. */
        const val TYPING_MS = 12_000L
        /** After a reply is sent, how long the overlay waits for the next run to take it over before it goes. */
        const val ANSWER_WAIT_MS = 8_000L
        /** The longest a follow-up question waits for the final reply before it to be read. */
        const val MAX_REPLY_WAIT_MS = 30_000L
        /** Card questions get their own id range, so they never collide with the agent's spoken lines. */
        const val ASK_ID_BASE = 1_000_000_000L
        const val DOCK_BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        val NonCancellableMain = Dispatchers.Main + kotlinx.coroutines.NonCancellable
    }
}
