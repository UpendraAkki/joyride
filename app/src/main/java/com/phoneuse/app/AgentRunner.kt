package com.phoneuse.app

import com.phoneuse.i18n.tr
import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import com.phoneuse.agent.AgentEvent
import com.phoneuse.agent.AgentLoop
import com.phoneuse.agent.EndChoice
import com.phoneuse.agent.SteeringQueue
import com.phoneuse.agent.ToolExecutor
import com.phoneuse.BuildConfig
import com.phoneuse.agent.AgentPrompt
import com.phoneuse.agent.RoutineAccess
import com.phoneuse.routine.RoutineRun
import com.phoneuse.routine.RoutineSystem
import com.phoneuse.chat.ConversationSearch
import com.phoneuse.connectors.Connectors
import com.phoneuse.chat.ForgottenMemory
import com.phoneuse.chat.MemoryRef
import com.phoneuse.memory.AppTipStore
import com.phoneuse.memory.Lessons
import com.phoneuse.memory.AppTips
import com.phoneuse.memory.MemoryRanker
import com.phoneuse.memory.MemoryStore
import com.phoneuse.cards.CardSpec
import com.phoneuse.cards.ResultsCard
import com.phoneuse.cards.SourceLink
import com.phoneuse.chat.ReplyExtras
import com.phoneuse.chat.RunEnd
import com.phoneuse.usage.DailyQuota
import com.phoneuse.usage.RequestKind
import com.phoneuse.usage.UsageStore
import java.util.concurrent.atomic.AtomicInteger
import com.phoneuse.chat.Attachment
import com.phoneuse.chat.ChatRepository
import com.phoneuse.chat.HistoryBuilder
import com.phoneuse.chat.ImageBudget
import com.phoneuse.chat.MessageRole
import com.phoneuse.chat.StepLog
import com.phoneuse.files.AndroidExifReader
import com.phoneuse.files.AttachmentStore
import com.phoneuse.files.FileTools
import com.phoneuse.model.WebSearch
import com.phoneuse.model.ModelAuth
import com.phoneuse.model.ModelException
import com.phoneuse.phone.AndroidMessaging
import com.phoneuse.phone.AndroidPhone
import com.phoneuse.phone.RunTrigger
import com.phoneuse.model.ModelOptions
import com.phoneuse.model.OpenAiResponsesClient
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.stats.Fact
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Step
import com.phoneuse.stats.Task
import com.phoneuse.stats.Via
import com.phoneuse.stats.Why
import com.phoneuse.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.cancelAndJoin
import com.phoneuse.notify.NeedsOk
import com.phoneuse.notify.Notifier
import com.phoneuse.notify.UpdateThrottle
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Where a message came from. ASSIST (side-button sheet) looks at the screen first and shows the overlay from the start.
 * CARD is a result-card button: its text was not written by the user, so it never counts as user authorization to send.
 * ROUTINE is a routine that fired by itself: like CARD, it sends only after the confirm card unless the user turned
 * on "확인 없이 보내기" for that routine ([RoutineRun.trustSend]); it never pulls the user back into the app.
 */
enum class Source {
    APP, ASSIST, CARD, ROUTINE;

    /** Who started a run with [text], for writes confirmed on a card (ConfirmGate). */
    fun trigger(text: String, suggested: Boolean = false): RunTrigger = if (suggested) RunTrigger.Other else when (this) {
        APP -> RunTrigger.Typed
        CARD -> RunTrigger.CardButton(text)
        ASSIST, ROUTINE -> RunTrigger.Other
    }

    /** The attachments a message from this source may carry: none for a card button or a routine. */
    fun allowed(attachments: List<Attachment>): List<Attachment> = if (this == CARD || this == ROUTINE) emptyList() else attachments

    /**
     * Whether the user message itself carries text the user did not write: a routine quoting a notification or
     * an event, a side-button suggestion written from the screen, or attachments. The conversation is
     * flagged together with that message, so a run that ends early still leaves it tainted.
     */
    fun messageIsThirdParty(routine: RoutineRun?, suggested: Boolean, attachments: List<Attachment>): Boolean =
        routine?.thirdParty == true || suggested || allowed(attachments).isNotEmpty()

    /** Whether runs from this source get the conversation's history; a routine run starts from its prompt alone. */
    fun usesHistory(): Boolean = this != ROUTINE

    /** The history taint a run from this source carries, given the conversation's third-party flag. */
    fun historyTainted(conversationFlag: Boolean): Boolean = usesHistory() && conversationFlag

    /**
     * Whether a run from this source started with the user's own words: only then may what they asked to delete, call or
     * enter go without a card. For a routine: whether its saved message may (see FixedSend).
     */
    fun trustsUserAuthorized(routine: RoutineRun?): Boolean = when (this) {
        CARD -> false
        ROUTINE -> routine?.trustSend == true
        APP, ASSIST -> true
    }
}

/**
 * Runs one message of a conversation at a time and stores the user message plus one assistant reply.
 * The overlay (and touch blocking) only comes up once the agent is about to touch the device, or from the
 * start for [Source.ASSIST]; once up, it is always cleaned up.
 */
class AgentRunner(
    private val context: Context,
    private val settings: SettingsStore,
    private val http: OkHttpClient,
    private val chats: ChatRepository,
    private val uiVisible: StateFlow<Boolean>,
    private val usage: UsageStore,
    private val memories: MemoryStore,
    private val tips: AppTipStore,
    private val conversationSearch: ConversationSearch,
    /** Connected MCP servers and Google; their tools are added to each run. */
    private val connectors: Connectors? = null,
    /** Saved routes, kept and offered under the same switch as app tips; null = none. */
    private val routes: com.phoneuse.memory.AppRouteStore? = null,
    /** What the person said went wrong with earlier tasks, under the same switch; null = none. */
    private val lessons: com.phoneuse.memory.LessonStore? = null,
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> Log.e(TAG, "uncaught runner error", e) },
    )
    private val mainHandler = Handler(Looper.getMainLooper())
    private val runSlot = RunSlot()
    val running: StateFlow<Boolean> = runSlot.running

    private val _activeConversation = MutableStateFlow<Long?>(null)

    /** The conversation of the current run, or of the last run once it ended. */
    val activeConversation: StateFlow<Long?> = _activeConversation.asStateFlow()

    private val _streamingText = MutableStateFlow("")

    // The current turn's text as received; [streamingText] shows it without citation marks.
    private var rawStream = ""

    /** The current model turn's reply text while it streams; empty between turns and once the reply is saved. */
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    private val _liveSteps = MutableStateFlow<List<StepLog>>(emptyList())

    /** The current run's step lines so far; cleared together with [streamingText] once the reply is saved. */
    val liveSteps: StateFlow<List<StepLog>> = _liveSteps.asStateFlow()

    private val _liveWebSearch = MutableStateFlow(ReplyExtras.NONE)

    /** Search queries and cited sources for the current reply, reset with [streamingText]. */
    val liveWebSearch: StateFlow<ReplyExtras> = _liveWebSearch.asStateFlow()

    private val _currentTask = MutableStateFlow("")

    /** The message of the current run, or of the last run once it ended (the home-screen task widget's title). */
    val currentTask: StateFlow<String> = _currentTask.asStateFlow()

    /** How a run ended, for the screens that wait on one (the first run, the key set-up). */
    /** [route]: the name of the route this run saved to be replayed ([AppRoute.task]); null when it saved none. */
    data class RunResult(
        val task: String, val outcome: RunOutcome, val answer: String?, val steps: Int, val seconds: Int, val route: String? = null,
        /** The person said no to a step of it. */
        val refused: Boolean = false,
        /** The question the answer ends in; it is part of [answer]. */
        val followUp: String? = null,
        /** The person was asked something on the way. */
        val asked: Boolean = false,
        /** It didn't run, for want of an AI: the free tasks are used up, or there is no key. */
        val needsAi: Boolean = false,
        /** The app it mostly worked in and the name its way was kept under ([AppTips]); null when none was. */
        val app: String? = null, val learned: String? = null,
    )

    private val _lastRun = MutableStateFlow<RunResult?>(null)

    /** The last run's result, as soon as its reply is stored; null while a run is going. */
    val lastRun: StateFlow<RunResult?> = _lastRun.asStateFlow()

    /**
     * What the person said of [run], which they had asked for with [ask]: a way they liked comes first next time; one
     * that went wrong is forgotten, and [wrong], what they said about it, is read before the next task like it.
     */
    fun judge(run: RunResult, ask: String, good: Boolean, wrong: String = "") {
        val store = lessons ?: return
        scope.launch {
            guarded("feedback") {
                val app = run.app
                if (app != null && run.learned != null) store.judged(app, run.learned, good)
                val task = AppTips.task(ask)?.let(Lessons::clean)
                val note = Lessons.clean(wrong)
                if (!good && task != null && note != null) store.addLesson(app, task, note)
            }
        }
    }

    @Volatile private var runStartedAt = 0L

    /** [com.phoneuse.stats.CountingGate.refusals] when the run began. */
    @Volatile private var refusalsAtStart = 0

    /** [com.phoneuse.stats.CountingGate.cards] when the run began. */
    @Volatile private var cardsAtStart = 0

    /** Settings "방해하지 않는 시간", kept current; result notifications inside it arrive silently. */
    @Volatile private var quietHours = QuietHours()

    private fun quietNow(): Boolean = quietHours.contains(java.time.LocalTime.now().let { it.hour * 60 + it.minute })

    /** Cards for the chat screen; requests go here until the overlay comes up. */
    val chatGate = ChatUserGate { _activeConversation.value }
    private val attachmentStore = AttachmentStore(context)

    /** Where the current (or last) run came from; a routine's questions are announced even with the app open. */
    @Volatile private var runSource: Source? = null

    /** The screen-on lock of a run that uses the device. */
    private val awake = ScreenAwake(context)

    init {
        scope.launch {
            try {
                settings.quietHours.collect { quietHours = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "reading quiet hours failed", e)
            }
        }
        // Who has answers read aloud hears the questions too. Not a routine's: it may ask into an empty room.
        AskAloud.say = { words ->
            if (runSource != Source.ROUTINE && settings.readAloud.first() && SoundManners.mayAsk(SoundManners.phone(context))) {
                ReadAloud.speak(context, words, settings.voiceLanguage.first().tag, unasked = true)
            }
        }
        // A card left from a previous process can no longer be answered.
        guarded("needs-ok cleanup") { Notifier.cancelNeedsOk(context) }
        scope.launch { announceCards() }
        // Our chat shows the reply and its question itself: a card and reply bar kept up after a run would only
        // cover the chat's own composer.
        scope.launch { uiVisible.collect { if (it) OverlaySession.dropKept() } }
        // The screen stays on from a run's first use of the device (engage) to the run's end; chat-only runs
        // never hold it.
        scope.launch { running.collect { if (!it) awake.release() } }
    }

    /**
     * A card waiting in the chat while the app is not in front (or any card of a routine run, which nobody may be
     * watching) becomes a "needs your OK" notification; it goes away once the card is answered or given up.
     */
    private suspend fun announceCards() {
        var shown: Long? = null
        combine(chatGate.card, uiVisible) { card, visible -> card to visible }.collect { (card, visible) ->
            try {
                if (card == null) {
                    if (shown != null) Notifier.cancelNeedsOk(context)
                    shown = null
                } else if (card.id != shown && (!visible || runSource == Source.ROUTINE)) {
                    val id = _activeConversation.value
                    val title = id?.let { c -> chats.conversations().first().firstOrNull { it.id == c }?.title }
                    if (Notifier.needsOk(context, card, id, title, quietNow())) shown = card.id
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "needs-ok notification failed: ${e.javaClass.simpleName}")
            }
        }
    }

    /**
     * A "needs your OK" notification's button: answers the waiting card through the same [ChatUserGate.answer] as
     * the card's own buttons, only when it is still the card the notification showed and the button may answer it
     * ([NeedsOk.answer]). False when nothing was answered.
     */
    fun answerFromNotification(key: String, button: NeedsOk.Button): Boolean {
        val card = chatGate.card.value ?: return false
        val answer = NeedsOk.answer(card, key, button) ?: return false
        chatGate.answer(card.id, answer)
        return true
    }

    @Volatile private var job: Job? = null
    @Volatile private var finishing = false
    @Volatile private var steering: SteeringQueue? = null
    @Volatile private var session: OverlaySession? = null
    @Volatile private var steps: RunSteps? = null

    /**
     * An instruction that came too late for its run (it was writing its answer, or stopping): it is sent to the same
     * chat as soon as that run is over, so the latest instruction still wins and keeps what the run did as context.
     */
    private class NextUp(val run: Job, val conversationId: Long, val text: String)
    private val nextUp = java.util.concurrent.atomic.AtomicReference<NextUp?>(null)

    /**
     * Sends [text] to [conversationId], or to a new conversation titled with its first sentence when null.
     * Returns true only when a run was actually launched. [attachments] go with the user message (never for
     * [Source.CARD]). [suggested]: [text] is a side-button suggestion the model wrote from the screen, so it is
     * never taken as the user's authorization to send (like a card button).
     */
    fun send(
        conversationId: Long?,
        text: String,
        source: Source,
        attachments: List<Attachment> = emptyList(),
        routine: RoutineRun? = null,
        suggested: Boolean = false,
        /** No "already running" toast: a routine firing in the background defers its run by itself. */
        quiet: Boolean = source == Source.ROUTINE,
        /** The run reads the screen first: the message is about what is on it (the side button, a reply on the cursor). */
        observeFirst: Boolean = source == Source.ASSIST,
    ): Boolean {
        if (source == Source.ASSIST && PhoneUseAccessibilityService.instance?.overlay == null) {
            if (!quiet) toast(if (running.value) tr("Already running", "이미 실행 중이에요") else NO_SERVICE)
            return false
        }
        val files = source.allowed(attachments)
        var overlay: OverlaySession? = null
        // Atomic: the slot is taken and the job published together, and an older run's completion frees the slot
        // only for its own job, so it can never free (or reset) this run while it is starting.
        val launched = runSlot.claim {
            finishing = false
            runSource = source
            _currentTask.value = text.trim()
            _lastRun.value = null
            runStartedAt = SystemClock.elapsedRealtime()
            refusalsAtStart = com.phoneuse.stats.CountingGate.refusals.get()
            cardsAtStart = com.phoneuse.stats.CountingGate.cards.get()
            wentDark = false
            val o = OverlaySession(onStop = { stop() }, onSteer = { steer(it) }, onScreenOff = { stopInTheDark() })
            overlay = o
            session = o
            // Lazy: the job is published before it can run, so stop() can never miss it.
            scope.launch(start = CoroutineStart.LAZY) { run(conversationId, text, source, o, files, routine, suggested, observeFirst) }
                .also { job = it }
        }
        if (launched == null) {
            if (!quiet) toast(tr("Already running", "이미 실행 중이에요"))
            return false
        }
        // A new run silences a reply still being read aloud (not a refused one, e.g. a routine firing while busy).
        ReadAloud.stop()
        val started = overlay!!
        // The run's end, or a job cancelled before its body ever ran: reset state, release the overlay, free the slot.
        launched.invokeOnCompletion {
            runSlot.release(launched) {
                started.releaseNow()
                rawStream = ""
                _streamingText.value = ""
                _liveSteps.value = emptyList()
                _liveWebSearch.value = ReplyExtras.NONE
            }
            nextUp.get()?.takeIf { it.run === launched }?.let(::sendNext)
        }
        countedAs = Counted(Via.of(source, com.phoneuse.live.LiveVoice.on.value), if (HostedPlan.setupRun) Task.KEY else com.phoneuse.ui.chat.suggested(text))
            .also { Stats.count(Step.TASK_STARTED, Fact.via(it.via), Fact.task(it.task)) }
        launched.start()
        return true
    }

    /** What the counting knows about the task in progress: how it was started, and which of ours it is, if any. */
    private class Counted(val via: Via, val task: Task)

    @Volatile private var countedAs = Counted(Via.APP, Task.OWN)

    /** Counts how a run ended, and why when it didn't work out: never what it was about, beyond a task we suggested. */
    private fun countEnd(e: EndOfRun, seconds: Int) {
        val step = when (e.outcome) {
            RunOutcome.FINISHED -> Step.TASK_DONE
            RunOutcome.CANCELLED -> Step.TASK_STOPPED
            RunOutcome.FAILED, RunOutcome.SERVICE_LOST -> Step.TASK_FAILED
        }
        val facts = mutableListOf(
            Fact.via(countedAs.via), Fact.task(countedAs.task), Fact.ai(Stats.ai), Fact.hands(e.deviceUsed),
            Fact.seconds(seconds), Fact.steps(e.runSteps.size),
        )
        if (step == Step.TASK_FAILED) {
            facts += Fact.why(
                when {
                    e.outcome == RunOutcome.SERVICE_LOST || (e.deviceUsed && !PhoneUseAccessibilityService.connected.value) -> Why.CONTROL_OFF
                    e.needsAi -> Why.NO_AI
                    else -> Why.of(e.failureCode, Stats.online(context))
                },
            )
        }
        Stats.count(step, *facts.toTypedArray())
        if (step == Step.TASK_DONE && countedAs.task != Task.KEY) Stats.first(Step.FIRST_TASK_DONE)
        if (e.failureCode == ModelException.HOSTED_TRIAL_OVER) Stats.first(Step.FREE_TASKS_USED_UP)
    }

    fun stop() {
        nextUp.set(null)
        job?.cancel()
    }

    /** The current run was stopped by its screen going off. */
    @Volatile private var wentDark = false

    /** The power button: there is nothing to work on in the dark, and it is a Stop everyone can find without looking. */
    private fun stopInTheDark() {
        if (!running.value || finishing) return
        wentDark = true
        stop()
    }

    /** What the chat says about a stopped task: that it is over, and why when the person may not know. */
    private fun stoppedReply(): String =
        if (wentDark) tr("Stopped, because the screen was turned off. Say “carry on” and I'll go on from here.", "화면이 꺼져서 멈췄어요. “계속해 줘”라고 하시면 이어서 할게요.")
        else tr("Stopped. I won't do anything more until you ask.", "멈췄어요. 다시 말씀하실 때까지 아무것도 하지 않을게요.")

    /** Sends [next] once, whichever of the run's end and [steer] gets here first. */
    private fun sendNext(next: NextUp) {
        if (!nextUp.compareAndSet(next, null)) return
        scope.launch { send(next.conversationId, next.text, Source.APP, observeFirst = true) }
    }

    /** Stops the run and waits until it has ended: its reply, memories and tips are written (or dropped) by then. */
    suspend fun stopAndWait() {
        job?.cancelAndJoin()
    }

    /**
     * Gives the running task the user's new instruction, which comes before whatever it was doing: the model call in
     * flight is dropped and the steps it chose are not run (see [SteeringQueue]). Too late for this run (it is writing
     * its answer, or stopping), the instruction runs next in the same chat. False when no run is going.
     */
    fun steer(text: String): Boolean {
        val run = job?.takeUnless { it.isCompleted } ?: return false
        val queue = steering
        if (run.isActive && !finishing && queue != null && queue.post(text)) {
            com.phoneuse.voice.AlarmTicket.interrupt()
            // What waited for an OK in the chat was chosen before these words: it isn't done, and they lead from here.
            (chatGate.card.value as? ChatCard.Confirm)?.let { chatGate.answer(it.id, ChatUserGate.CONFIRM_NO) }
            steps?.append(tr("Me: $text", "나: $text"))
            session?.addLine(tr("Me: $text", "나: $text"))
            return true
        }
        val id = _activeConversation.value ?: return false
        val next = NextUp(run, id, text)
        nextUp.set(next)
        // The run may have ended meanwhile, its completion finding nothing to send.
        if (run.isCompleted) sendNext(next)
        return true
    }

    private suspend fun run(
        conversationId: Long?,
        text: String,
        source: Source,
        overlay: OverlaySession,
        attachments: List<Attachment> = emptyList(),
        routine: RoutineRun? = null,
        suggested: Boolean = false,
        observeFirst: Boolean = source == Source.ASSIST,
    ) {
        // The run's state lives in [RunState] and its body in [runBody]: the end below stays in a small method.
        // A Stop used to abort the process here (ART: 'divide by zero' with a pending JobCancellationException)
        // while this cleanup sat at the end of the very large body, so nothing was saved, the chat never came
        // back and the running-task notification stayed.
        val st = RunState(RunSteps { _liveSteps.value = it })
        try {
            runBody(st, conversationId, text, source, overlay, attachments, routine, suggested, observeFirst)
        } finally {
            st.watcher?.cancel()
            val runJob = currentCoroutineContext().job
            withContext(NonCancellable) {
                // The run slot is freed by the job's completion (RunSlot, see send()), never here.
                endRun(
                    EndOfRun(
                        overlay, st.progress, st.conversation, st.reply, st.webSearch.snapshot(), st.webSearch.usedWebTool,
                        st.usedMemories, st.remembered.toList(), st.forgotten.toList(), st.runSteps.finish(), st.runCards.toList(),
                        st.runExecutor?.thirdPartySeen == true, st.cancelled, source, st.learned, st.tipsOn, st.modelCalls.get(),
                        st.deviceUsed, st.stayInApp, st.followUp, st.endChoice, st.outcome, st.runTitle, routine, st.serviceLost.get(), st.failureCode, st.needsAi, st.picture,
                    ),
                    runJob,
                )
            }
        }
    }

    private suspend fun runBody(
        st: RunState,
        conversationId: Long?,
        text: String,
        source: Source,
        overlay: OverlaySession,
        attachments: List<Attachment>,
        routine: RoutineRun?,
        suggested: Boolean,
        observeFirst: Boolean,
    ) {
        st.runJob = currentCoroutineContext()[Job]
        // Read once: getters in this very large method trip a D8 register bug (VerifyError on device).
        val msg = RunMessages()

        // Shows the overlay; from then on, losing the accessibility service cancels the run as a failure.
        suspend fun engage(): Boolean {
            if (overlay.active) return true
            val id = st.conversation ?: return false
            if (!overlay.engage(id, tr("Start: $text", "시작: $text"))) return false
            // A routine never turns the screen on by itself (it may fire at 3 a.m.); it only keeps a lit one on.
            awake.hold(wakeUp = source != Source.ROUTINE)
            st.watcher = scope.launch {
                PhoneUseAccessibilityService.connected.first { !it }
                st.serviceLost.set(true)
                st.runJob?.cancel()
            }
            return true
        }

        try {
            val firstId = conversationId ?: chats.createConversation(Attachment.title(text, attachments))
            st.conversation = firstId
            _activeConversation.value = firstId
            // One image budget per request: this message's photos first, then the newest earlier ones
            // (re-read from app storage).
            val budget = ImageBudget()
            val message = withContext(Dispatchers.IO) {
                HistoryBuilder.userItem(text, attachments, withContent = true, loadImage = budget.load(attachmentStore::loadImage))
            }
            // A routine run starts only from its saved prompt; earlier runs stay in the chat for display.
            val history = if (!source.usesHistory()) {
                emptyList()
            } else {
                withContext(Dispatchers.IO) {
                    HistoryBuilder.build(chats.messages(firstId).first(), loadImage = budget.load(attachmentStore::loadImage))
                }
            }
            // A conversation deleted meanwhile (retention, another screen): the run moves to a new one.
            val id = storeUserMessage(firstId, text, attachments, source.messageIsThirdParty(routine, suggested, attachments))
            st.conversation = id
            if (source == Source.ASSIST && !engage()) {
                st.reply = msg.noService
                toast(msg.noService)
                return
            }

            val ready = resolveBackend()
            val trouble = if (ready == null) startFreeTasks(source) else null
            val backend = ready ?: resolveBackend()
            if (backend == null) {
                finishing = true
                st.needsAi = trouble == null
                val reply = trouble ?: msg.notSignedIn
                st.reply = reply
                overlay.update(AgentEvent.Failed(reply))
                return
            }
            // Memory for this message: the prompt's "기억" block, and the chips of the ones that match it.
            val memoryOn = settings.memoryEnabled.first()
            val policy = RunMemoryPolicy.of(memoryOn, settings.autoRemember.first(), source)
            st.tipsOn = policy.appTips
            val chosen = if (policy.inject) {
                try {
                    // A secret saved before the memory filter existed never reaches the model.
                    MemoryRanker.top(text, memories.candidates(text).filter { com.phoneuse.memory.MemorySecrets.refusal(it.text) == null })
                } catch (e: Exception) {
                    Log.e(TAG, "reading memories failed", e)
                    emptyList()
                }
            } else {
                emptyList()
            }
            st.usedMemories = chosen.filter { it.score > 0 }.map { MemoryRef(it.memory.id, it.memory.text) }
            val personalization = settings.personalization.first()
            // The instructions stay the same from message to message (prompt cache); the matching memories
            // go in a developer message just before this one.
            // Built from settings only (not from where the message came from): a card run's instructions and
            // tools match a typed run's, and remember is refused there instead. Toggling memory, web search
            // or a connector failing still changes them, and costs that message its cache hit.
            // Only a backend with a search tool is told it has one: the Chat backend (Gemini, our server) has none,
            // and told otherwise the model says it "checked" prices or news it made up.
            val webSearch = settings.webSearch.first() && ModelProviders.supportsWebSearch(backend.mode)
            val instructions = AgentPrompt.build(
                personalization, policy.inject, policy.offerRemember, webSearch,
                fileTools = com.phoneuse.phone.Declared.files(context),
            )
            val memoryNote = AgentPrompt.memoryNote(chosen, policy.inject)
            val allLessons = if (policy.appTips) {
                try {
                    lessons?.lessons().orEmpty()
                } catch (e: Exception) {
                    Log.e(TAG, "reading lessons failed", e)
                    emptyList()
                }
            } else {
                emptyList()
            }
            val toldLessons = Lessons.like(text, allLessons)
            val title = chats.conversations().first().firstOrNull { it.id == id }?.title
            st.runTitle = title
            st.progress = watchProgress(id, title ?: text)
            val queue = SteeringQueue()
            // Tools of connected services; a connector that fails is skipped, never the whole run.
            val connectorTools = try {
                connectors?.forRun()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "connectors unavailable: ${e.javaClass.simpleName}")
                null
            }
            val options = ModelOptions(
                // Routines use the light model when "루틴은 가벼운 모델로" is on.
                if (source == Source.ROUTINE) settings.routineModel.first() else settings.model.first(),
                settings.fastMode.first(),
                settings.reasoningEffort.first().name.lowercase(),
                webSearch = webSearch,
                promptCacheKey = "phoneuse-conversation-$id",
                verbosity = personalization.length.verbosity,
            )
            HostedPlan.newTask()
            val model = backend.client(options, http)
            // The fast helper (delegate): the provider's light model at low effort, unless the run already uses it
            // (a provider without a light model has no helper).
            val light = backend.lightModel
            val helperModel = if (settings.helperModel.first() && light != null && options.model != light) {
                backend.client(
                    options.copy(
                        model = light, effort = "low", webSearch = false,
                        promptCacheKey = options.promptCacheKey?.let { "$it-helper" }, verbosity = null,
                    ),
                    http,
                )
            } else {
                null
            }
            // photos_look's sub-call: same sign-in and usage, but no hosted web search (an image must not start one).
            val vision = backend.client(options.copy(webSearch = false, promptCacheKey = null), http)
            // An earlier run here read text the user did not write; the history may carry it.
            val historyTainted = source.historyTainted(
                source.usesHistory() && try {
                    chats.thirdPartySeen(id)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "reading the third-party flag failed", e)
                    true
                },
            )
            // The free decision model (Gemini key only): it takes the obvious taps and judges a step the risk keywords
            // are unsure of. Routines run unattended: they keep to the main model.
            val pilot = if (backend.mode == AuthMode.GEMINI && source != Source.ROUTINE && settings.pilot.first()) {
                settings.providerKey(AuthMode.GEMINI).first().takeIf { it.isNotBlank() }
                    ?.let { com.phoneuse.model.DecisionsClient(it, http) }
            } else {
                null
            }
            val loop = AgentLoop(
                model,
                ToolExecutor(
                    LiveDeviceController,
                    com.phoneuse.stats.CountingGate(RestingGate(RoutingUserGate(overlay.gate, chatGate) { overlay.active }) { dark -> restScreen(overlay, source, dark) }).let { gate ->
                        // Nobody may be watching a routine: say a question is waiting, and give up after a while.
                        if (source != Source.ROUTINE) {
                            gate
                        } else {
                            // The waiting card is announced by announceCards (with Approve / Deny where allowed).
                            TimedUserGate(gate, TimedUserGate.ROUTINE_TIMEOUT_MS)
                        }
                    },
                    if (Environment.isExternalStorageManager()) {
                        FileTools(Environment.getExternalStorageDirectory(), AndroidExifReader())
                    } else {
                        null
                    },
                    trustUserAuthorized = source.trustsUserAuthorized(routine) && !suggested,
                    memory = policy.access(memories, conversationSearch, id, title),
                    // A side-button suggestion's text was written from the screen: it never counts as typed.
                    phone = AndroidPhone.access(context, http, vision, source.trigger(text, suggested)) {
                        chats.messages(id).first().flatMap { it.cards }
                    },
                    messaging = AndroidMessaging.access(context),
                    connectors = connectorTools,
                    routines = routineAccess(),
                    historyTainted = historyTainted,
                    // A routine asks as STRICT (nobody wrote this request just now); only its saved message skips the card.
                    confirmMode = if (source == Source.ROUTINE) com.phoneuse.agent.ConfirmMode.STRICT else settings.confirmMode.first(),
                    screenshots = settings.screenContent.first() != ScreenContent.TEXT_ONLY,
                    autoShots = settings.screenContent.first() == ScreenContent.AUTO,
                    fixedSend = routine?.fixedSend,
                    appContext = context,
                    inlineRisk = settings.riskJudge.first(),
                    // The free decision model (never a paid one) says what a step does when the risk keywords are unsure.
                    riskClassifier = pilot?.let { com.phoneuse.agent.RiskQuestion.classifier(it) },
                ).also {
                    // A suggestion's prompt came from screen text, so the run is third-party from its first step;
                    // so is a run with MCP tools, whose descriptions the server wrote (and may change any time).
                    if (routine?.thirdParty == true || suggested || hasMcpTools(connectorTools)) it.markThirdParty()
                    st.runExecutor = it
                },
                queue,
                instructions = instructions,
                onTimings = { Log.i(TAG, "timing ${it.format()}") },
                helperModel = helperModel,
                appTips = if (policy.appTips) {
                    { pkg ->
                        listOfNotNull(
                            AppTips.note(pkg, tips.top(pkg, text, TIPS_PER_APP)), Lessons.note(Lessons.inApp(pkg, allLessons, toldLessons)),
                        ).joinToString("\n\n").ifEmpty { null }
                    }
                } else {
                    null
                },
                routes = routes.takeIf { policy.appTips },
                pilot = pilot,
                finishCheck = "lite" in options.model,
                // A light model is chosen for cost: it does not also write a note about every step.
                describePreviousStep = "lite" !in options.model,
            )
            steps = st.runSteps
            steering = queue
            // The date and time go with every run: the model has no clock (it named the wrong day without it).
            val runNote = listOfNotNull(AgentPrompt.timeNote(java.time.ZonedDateTime.now()), memoryNote, Lessons.note(toldLessons)).joinToString("\n\n")
            loop.run(history, message.text, observeFirst = observeFirst, images = message.images, attached = attachments.isNotEmpty(), note = runNote).collect { event ->
                when (event) {
                    AgentEvent.Thinking -> {
                        st.modelCalls.incrementAndGet()
                        st.webSearch.nextTurn()
                        rawStream = ""
                        _streamingText.value = ""
                    }
                    AgentEvent.TextReset -> {
                        st.webSearch.retry()
                        _liveWebSearch.value = st.webSearch.snapshot()
                        rawStream = ""
                        _streamingText.value = ""
                    }
                    is AgentEvent.TextDelta -> {
                        rawStream += event.text
                        _streamingText.value = WebSearch.stripMarks(rawStream)
                    }
                    // Handled before the loop touches the device, so touches are blocked in time.
                    AgentEvent.DeviceUse -> {
                        st.deviceUsed = true
                        if (!engage()) throw NoServiceException()
                    }
                    is AgentEvent.Acting -> st.runSteps.append(
                        com.phoneuse.chat.StepLog(event.description, diagnostic = event.diagnostic?.takeIf { com.phoneuse.chat.diagnosticsEnabled(context) }),
                        event.stepId,
                    )
                    is AgentEvent.PlanUpdated -> st.runSteps.append(event.plan.asStep())
                    is AgentEvent.StepDetail -> st.runSteps.result(event.stepId, event.direct, event.uncertain)
                    is AgentEvent.StepObserved -> st.runSteps.observed(event.stepId, event.observation)
                    // This text was also streamed as deltas; it is kept once, as a step.
                    is AgentEvent.Log -> st.runSteps.append(event.text)
                    is AgentEvent.Card -> st.runCards += event.card
                    is AgentEvent.Remembered -> st.remembered += event.memory
                    is AgentEvent.Forgot -> st.forgotten += event.memory
                    is AgentEvent.DeviceTaskDone -> st.learned = event
                    is AgentEvent.Searching -> {
                        st.webSearch.searching(event.call)
                        _liveWebSearch.value = st.webSearch.snapshot()
                    }
                    is AgentEvent.Sources -> {
                        st.webSearch.completed(event.searches, event.sources, event.deferredSearchResults)
                        _liveWebSearch.value = st.webSearch.snapshot()
                    }
                    is AgentEvent.Usage ->
                        Log.i(TAG, "step=${event.step} in=${event.inputTokens} cached=${event.cachedTokens} out=${event.outputTokens} ms=${event.millis}")
                    is AgentEvent.Finished -> {
                        finishing = true
                        // The chat keeps the follow-up question with the reply, so a later message can answer it.
                        st.reply = WebSearch.stripMarks(listOfNotNull(event.summary, event.followUp).joinToString("\n\n"))
                        st.outcome = RunOutcome.FINISHED
                        st.stayInApp = event.stayInApp
                        st.followUp = event.followUp
                        st.endChoice = event.end
                        st.picture = event.picture
                    }
                    is AgentEvent.Failed -> {
                        finishing = true
                        st.reply = event.message
                        st.failureCode = event.code
                    }
                    AgentEvent.Cancelled -> Unit
                }
                overlay.update(event)
                flagThirdPartyEarly(st.runExecutor, st.conversation, st.flaggedThirdParty)
            }
        } catch (e: NoServiceException) {
            finishing = true
            st.reply = msg.noService
        } catch (e: CancellationException) {
            st.cancelled = true
            finishing = true
            val lost = st.serviceLost.get()
            st.reply = if (lost) msg.serviceLost else msg.cancelled
            st.outcome = if (lost) RunOutcome.SERVICE_LOST else RunOutcome.CANCELLED
            overlay.update(if (lost) AgentEvent.Failed(msg.serviceLost) else AgentEvent.Cancelled)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "agent run failed", e)
            finishing = true
            st.reply = msg.error
            overlay.update(AgentEvent.Failed(msg.error))
        }
    }

    private fun hasMcpTools(tools: com.phoneuse.agent.ConnectorTools?): Boolean =
        tools?.specs?.any { com.phoneuse.mcp.McpRegistry.isMcpTool(it.name) } == true

    /**
     * The conversation's third-party flag, written as soon as the run has read text the user did not write (not
     * only at the end): a process death mid-run must still leave the next run history-tainted.
     */
    private fun flagThirdPartyEarly(executor: ToolExecutor?, conversationId: Long?, done: AtomicBoolean) {
        if (conversationId == null || executor?.thirdPartySeen != true || !done.compareAndSet(false, true)) return
        scope.launch {
            try {
                chats.markThirdPartySeen(conversationId)
            } catch (e: Exception) {
                Log.e(TAG, "saving the third-party flag failed", e)
            }
        }
    }

    /** Stores the run's user message; a conversation gone meanwhile is replaced by a new one, which the run follows. */
    private suspend fun storeUserMessage(conversationId: Long, text: String, attachments: List<Attachment>, thirdParty: Boolean): Long {
        val stored = ConversationStart.storeUserMessage(
            chats, conversationId, Attachment.title(text, attachments), text, attachments, thirdParty,
        )
        if (stored.movedToNew) {
            Log.w(TAG, "conversation gone; the run continues in a new one")
            _activeConversation.value = stored.conversationId
        }
        return stored.conversationId
    }

    /** One run's state, filled in by [runBody] and read by run()'s end; fields, not locals of the very large body. */
    private class RunState(val runSteps: RunSteps) {
        @Volatile var cancelled = false
        @Volatile var conversation: Long? = null
        // The assistant reply stored when the run ends; null stores nothing.
        @Volatile var reply: String? = null
        // Cards shown during this run; they are stored with its reply, in order.
        val runCards: MutableList<CardSpec> = Collections.synchronizedList(ArrayList())
        val serviceLost = AtomicBoolean(false)
        val webSearch = RunWebSearch()
        val modelCalls = AtomicInteger(0)
        @Volatile var deviceUsed = false
        // How the run ended and finish's stay_in_app; they decide whether the chat comes back (ReturnPolicy).
        @Volatile var outcome = RunOutcome.FAILED
        @Volatile var failureCode: String? = null
        /** The run ended for want of an AI: the reply offers the person's own free key. */
        @Volatile var needsAi: Boolean = false
        @Volatile var stayInApp = false
        @Volatile var followUp: String? = null
        @Volatile var endChoice: EndChoice? = null
        @Volatile var picture: ByteArray? = null
        @Volatile var runJob: Job? = null
        @Volatile var watcher: Job? = null
        // The running-task notification, and the conversation's title for it and the result's.
        @Volatile var progress: Job? = null
        @Volatile var runTitle: String? = null
        // Memories the prompt matched (chips above the reply), memories saved, and a device task to keep as a tip.
        @Volatile var usedMemories: List<MemoryRef> = emptyList()
        val remembered: MutableList<MemoryRef> = Collections.synchronizedList(ArrayList())
        val forgotten: MutableList<ForgottenMemory> = Collections.synchronizedList(ArrayList())
        @Volatile var learned: AgentEvent.DeviceTaskDone? = null
        // This run's executor: whether it read third-party text decides the conversation's flag.
        @Volatile var runExecutor: ToolExecutor? = null
        val flaggedThirdParty = AtomicBoolean(false)
        @Volatile var tipsOn = false
    }

    /** What a run leaves for [endRun]; kept out of run() itself, whose size already trips the verifier on device. */
    private class EndOfRun(
        val overlay: OverlaySession,
        val progress: Job?,
        val conversation: Long?,
        val reply: String?,
        val webSearch: ReplyExtras,
        val usedWebTool: Boolean,
        val usedMemories: List<MemoryRef>,
        val remembered: List<MemoryRef>,
        val forgotten: List<ForgottenMemory>,
        val runSteps: List<StepLog>,
        val runCards: List<CardSpec>,
        val thirdPartySeen: Boolean,
        val cancelled: Boolean,
        val source: Source,
        val learned: AgentEvent.DeviceTaskDone?,
        val tipsOn: Boolean,
        val modelCalls: Int,
        val deviceUsed: Boolean,
        val stayInApp: Boolean,
        val followUp: String?,
        val endChoice: EndChoice?,
        val outcome: RunOutcome,
        val runTitle: String?,
        val routine: RoutineRun?,
        val serviceLost: Boolean,
        val failureCode: String?,
        val needsAi: Boolean,
        val picture: ByteArray?,
    )

    /** The screen may go dark while a question waits for nobody, and is held on again once it is answered. */
    private fun restScreen(overlay: OverlaySession, source: Source, dark: Boolean) {
        if (dark) awake.release() else if (overlay.active && running.value) awake.hold(wakeUp = source != Source.ROUTINE)
    }

    /** Makes the person's own Gemini key their AI again, if one is saved. */
    private suspend fun ownKeyInstead(): Boolean = try {
        val saved = settings.providerKey(AuthMode.GEMINI).first().isNotBlank()
        if (saved) settings.setAuthMode(AuthMode.GEMINI)
        saved
    } catch (x: CancellationException) {
        throw x
    } catch (x: Exception) {
        Log.w(TAG, "switching to the own key failed", x)
        false
    }

    /** The end of a run: touches back, the reply stored, usage and tips recorded, and the user told. */
    private suspend fun endRun(e: EndOfRun, runJob: Job) {
        steering = null
        steps = null
        // Touches come back first, before any storage work.
        e.overlay.releaseTouches()
        endProgress(e.progress)
        val id = e.conversation
        val usedUp = !e.cancelled && e.failureCode in NEEDS_KEY
        // Our AI is used up, but their own key is on this phone: on with that one, and nobody has to fetch another.
        val toOwnKey = usedUp && ownKeyInstead()
        val needsAi = !e.cancelled && (e.needsAi || usedUp) && !toOwnKey
        val answer = if (e.cancelled && !e.serviceLost) stoppedReply() else if (toOwnKey) OWN_KEY_NOW else e.reply
        // Not on the "Stopped" reply of a Stop that came just after the failure.
        val usageLimit = !e.cancelled && e.failureCode == ModelException.PLAN_USAGE_LIMIT
        if (e.outcome == RunOutcome.FINISHED) liftPlanPause()
        if (id != null && answer != null) {
            try {
                val extras = e.webSearch.copy(
                    usedMemories = e.usedMemories, remembered = e.remembered, forgotten = e.forgotten,
                    planUsageLimit = usageLimit,
                    needsAi = needsAi,
                    ended = if (e.cancelled) RunEnd.STOPPED else if (e.outcome == RunOutcome.FINISHED) RunEnd.DONE else RunEnd.FAILED,
                )
                // A run that read third-party text flags the conversation in the same write as its reply.
                chats.addMessage(
                    id, MessageRole.ASSISTANT, answer, e.runSteps, withSources(e.runCards, extras.sources), extras,
                    attachments = listOfNotNull(e.picture?.takeIf { !e.cancelled }?.let { attachmentStore.keepPicture(it) }),
                    thirdParty = e.thirdPartySeen,
                )
            } catch (x: Exception) {
                Log.e(TAG, "saving the reply failed", x)
            }
        }
        val seconds = ((SystemClock.elapsedRealtime() - runStartedAt) / 1000).toInt()
        // The person said no to a step: what the run did is not a flow to save or to offer again.
        val refused = com.phoneuse.stats.CountingGate.refusals.get() != refusalsAtStart
        _lastRun.value = RunResult(
            _currentTask.value, if (e.cancelled) RunOutcome.CANCELLED else e.outcome, answer, e.runSteps.size, seconds, refused = refused,
            followUp = e.followUp?.let(WebSearch::stripMarks), asked = com.phoneuse.stats.CountingGate.cards.get() != cardsAtStart, needsAi = needsAi,
        )
        guarded("counting") { countEnd(e, seconds) }
        // Also when no reply was stored (or storing it failed): the next run must start tainted.
        if (id != null && e.thirdPartySeen) {
            try {
                chats.markThirdPartySeen(id)
            } catch (x: Exception) {
                Log.e(TAG, "saving the third-party flag failed", x)
            }
        }
        // Only in runs that keep tips (memory on); the task is finish's summary, never the message.
        e.learned?.let { tip ->
            val task = AppTips.task(tip.summary)
            if (e.tipsOn && answer != null && !e.cancelled && task != null && tip.actions.isNotEmpty()) {
                guarded("app tip") {
                    tips.add(tip.packageName, task, AppTips.steps(tip.actions, tip.misses))
                    _lastRun.value?.let { _lastRun.value = it.copy(app = tip.packageName, learned = task) }
                }
                val route = tip.route
                if (routes != null && route != null && !refused) {
                    guarded("app route") {
                        routes.addRoute(task, route.actions.toString(), route.slots, route.outline)
                        // The chat can now offer it as a shortcut (KeepOffer).
                        _lastRun.value?.let { _lastRun.value = it.copy(route = task) }
                    }
                }
            }
        }
        val calls = e.modelCalls
        if (calls > 0) {
            val kind = when {
                e.source == Source.ROUTINE -> RequestKind.ROUTINE
                e.deviceUsed -> RequestKind.DEVICE
                e.usedWebTool -> RequestKind.SEARCH
                else -> RequestKind.CHAT
            }
            guarded("usage log") { usage.record(kind, count = calls) }
        }
        scope.launch { followUsage(e.failureCode, answered = calls > 0 && e.outcome == RunOutcome.FINISHED) }
        // Time the person didn't spend doing it by hand: the plans say it when the free tasks are used up.
        if (e.outcome == RunOutcome.FINISHED && e.deviceUsed && !e.cancelled) {
            guarded("time saved") { TimeSaved.add(context, e.runSteps.size) }
        }
        rawStream = ""
        _streamingText.value = ""
        _liveSteps.value = emptyList()
        _liveWebSearch.value = ReplyExtras.NONE
        // A run from the chat that operated another app: the decision model chose whether the chat comes back, the
        // user stays in the app, or the cursor stays with a question (see EndOfTask).
        val usedDevice = e.deviceUsed && !uiVisible.value
        val end = EndOfTask.resolve(
            e.source, usedDevice, e.outcome, e.stayInApp, e.followUp, e.endChoice, LiveDeviceController.playingOrInCall(),
        )
        Log.i(TAG, "run end: $end (decided ${e.endChoice})")
        val shouldReturn = end == TaskEnd.Back || (end as? TaskEnd.Usual)?.returnToChat == true
        var returned = false
        var launchedAt = 0L
        val openChat = {
            if (id != null && shouldReturn && !returned) {
                launchedAt = SystemClock.elapsedRealtime()
                guarded("return to chat") {
                    MainActivity.open(PhoneUseAccessibilityService.instance ?: context, id)
                    returned = true
                }
            }
        }
        // Finish any open dictation before bringing another activity forward or reading the reply aloud. The chat
        // opens while the overlay is still up (see OverlaySession.release).
        val last = when (end) {
            is TaskEnd.Usual -> e.overlay.release(
                if (e.cancelled || end.returnToChat) 0 else RESULT_LINGER_MS, runJob, beforeHide = openChat.takeIf { shouldReturn },
            )
            TaskEnd.Back -> e.overlay.release(0, runJob, beforeHide = openChat)
            // The overlay outlives the run: a new task can start while the reply or question is still up. It stays until
            // the user closes it (OK) or sends a follow-up, which goes on in the same chat about the screen they are on.
            TaskEnd.Stay, is TaskEnd.Ask -> e.overlay.keep((end as? TaskEnd.Ask)?.question, { reply ->
                if (id != null) send(id, reply, Source.APP, observeFirst = true)
            }, runJob)
        }
        if (id != null && answer != null && !e.cancelled && e.source != Source.ROUTINE) {
            guarded("read aloud") {
                if (settings.readAloud.first()) ReadAloud.speak(context, answer, settings.voiceLanguage.first().tag, unasked = true)
            }
        }
        if (id != null && shouldReturn) {
            // No overlay was up to open it from (the run never showed one): open it now.
            openChat()
            // Fallback for a launch the system blocked: the chat never resumed after it, so notify.
            if (returned) {
                val text = answer ?: ReturnPolicy.fallbackText(null)
                scope.launch {
                    var waited = 0L
                    for (check in ReturnPolicy.FALLBACK_CHECKS_MS) {
                        delay(check - waited)
                        waited = check
                        if (!ReturnPolicy.needsFallback(launchedAt, MainActivity.lastResumedAt)) return@launch
                    }
                    notifyResult(id, e.runTitle, text, usageLimit)
                }
            }
        }
        // The whole reply, not the overlay's last line: the notification shows its first line and expands.
        val summary = answer ?: last
        if (e.source == Source.ROUTINE) {
            // Routine results always come as a notification that opens the routine's conversation.
            if (summary != null) notifyRoutineResult(id, e.routine, summary, usageLimit)
            guarded("routine result") { e.routine?.onDone?.invoke(if (e.cancelled) null else answer) }
        } else if (summary != null && !returned && !uiVisible.value && !(e.cancelled && !e.serviceLost)) {
            // Not after the user's own Stop: they know, and a "Stopped" notification is noise.
            notifyResult(id, e.runTitle, summary, usageLimit)
        } else if (e.cancelled && !returned && !uiVisible.value && !wentDark) {
            // Stopped in someone else's app, where nothing else would say that it worked.
            toast(CANCELLED)
        }
    }

    /**
     * The usage bar follows every run: our server's count is read again, and on the person's own Gemini key it is kept
     * when Google says the day's free amount is used up ([failureCode]), until a run is [answered] again.
     */
    private suspend fun followUsage(failureCode: String?, answered: Boolean) {
        guarded("usage bar") {
            when (settings.authMode.first()) {
                AuthMode.COMPATIBLE -> if (HostedPlan.isHosted(settings.compatibleBaseUrl.first())) HostedPlan.refreshUsage(context)
                AuthMode.GEMINI -> if (failureCode == ModelException.QUOTA) DailyQuota.usedUp(context) else if (answered) DailyQuota.available(context)
                else -> Unit
            }
        }
    }

    /** A run on the plan went through, so the limit isn't in the way: automatic requests may go again ([PlanPause]). */
    private suspend fun liftPlanPause() {
        guarded("plan pause") { if (settings.authMode.first() == AuthMode.CHATGPT) settings.setPlanPausedUntil(0) }
    }

    /** Results cards without their own sources show the reply's citations. */
    private fun withSources(cards: List<CardSpec>, cited: List<SourceLink>): List<CardSpec> {
        if (cited.isEmpty()) return cards
        return cards.map { if (it is ResultsCard && it.sources.isEmpty()) it.copy(sources = cited) else it }
    }

    /**
     * The one ChatGPT sign-in of the process: runs, suggestions, proactive checks and widget briefs all refresh
     * through it, so a rotated refresh token is never spent twice.
     */
    private val planAuth by lazy {
        com.phoneuse.auth.PlanAuth(com.phoneuse.auth.SettingsPlanStore(settings), com.phoneuse.auth.PlanTokenClient(http), usageLimitHit = {
            settings.setPlanPausedUntil(PlanPause.until(System.currentTimeMillis()))
        })
    }

    /**
     * Someone who skipped the first run's task has no AI yet: the first thing they ask for starts the free tasks on
     * ours. Not for a routine, and not for someone who chose an AI before (signed out, or took the key back). Returns
     * what went wrong, for the person; null when it worked or isn't for them.
     */
    private suspend fun startFreeTasks(source: Source): String? =
        if (source == Source.ROUTINE || !settings.noAiChosen.first()) null else HostedPlan.startTrial(context, settings)

    /** The provider and sign-in the settings choose, or null when it has nothing configured (signed out, no key). */
    internal suspend fun resolveBackend(): ModelBackend? = settings.chosenBackend(planAuth)

    /** Whether automatic requests stay off the server for now, after the plan's usage limit. */
    internal suspend fun planPaused(): Boolean =
        PlanPause.holds(settings.authMode.first() == AuthMode.CHATGPT, settings.planPausedUntil.first(), System.currentTimeMillis())

    /** [resolveBackend] for what nobody asked for just now (side-button suggestions, briefs, proactive checks): also null during [planPaused]. */
    internal suspend fun automaticBackend(): ModelBackend? = if (planPaused()) null else resolveBackend()

    /**
     * [automaticBackend] for unattended background jobs (notification analysis, the widget's brief, the briefing's
     * weather): never our hosted AI. It counts tasks by id and such a job has no run of its own, so every wake would
     * count as a new trial or Pro task, and a 402 there would open the plans over whatever the person is doing.
     * On the person's own key they keep working.
     */
    internal suspend fun unattendedBackend(): ModelBackend? = automaticBackend()?.takeUnless { it.hosted }

    /** Ends collection when the device is needed but the accessibility service is off. */
    /** The run's user-facing failure texts, in the app language at the start of the run. */
    private class RunMessages(
        val serviceLost: String = SERVICE_LOST,
        val noService: String = NO_SERVICE,
        val notSignedIn: String = NOT_SIGNED_IN,
        val cancelled: String = CANCELLED,
        val error: String = ERROR,
    )

    private class NoServiceException : CancellationException("accessibility service not connected")

    private inline fun guarded(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.e(TAG, "cleanup step failed: $what", e)
        }
    }

    private fun toast(message: String) {
        mainHandler.post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }

    private fun routineTitle(routine: RoutineRun?): String? = routine?.let { tr("Routine · ${it.title}", "루틴 · ${it.title}") }

    /** make_routine: place names from memories or a geocode; Play services decides whether places work at all. */
    private fun routineAccess(): RoutineAccess {
        val system = RoutineSystem.get(context)
        return RoutineAccess(
            places = AndroidPhone.geocoder(http),
            memories = memories,
            permissionFor = { system.missingPermission(it) },
            placesSupported = system.geofences.available(),
            wifiNames = com.phoneuse.phone.Declared.places(context),
        )
    }

    /**
     * The running-task notification while the app is not in front: the latest progress line (the overlay's), the
     * step count and Stop. Throttled ([UpdateThrottle]): never for a quick answer, at most once per
     * [PROGRESS_EVERY_MS], and taken away while the app is in front; the run's end cancels it.
     */
    private fun watchProgress(conversationId: Long, title: String): Job = scope.launch {
        val throttle = UpdateThrottle(SystemClock.elapsedRealtime(), PROGRESS_FIRST_MS, PROGRESS_EVERY_MS)
        val startedAt = System.currentTimeMillis()
        val writing = _streamingText.map { it.isNotEmpty() }.distinctUntilChanged()
        combine(_liveSteps, writing, uiVisible) { steps, typing, visible ->
            if (visible) {
                null
            } else {
                val line = steps.lastOrNull()?.text ?: if (typing) tr("Writing the answer…", "답을 쓰는 중…") else tr("Thinking…", "생각하는 중…")
                ProgressLine(line, steps.size)
            }
        }.collectLatest { line ->
            try {
                if (line == null) {
                    Notifier.cancelProgress(context)
                    throttle.cleared()
                    return@collectLatest
                }
                val wait = throttle.waitFor(line, SystemClock.elapsedRealtime()) ?: return@collectLatest
                delay(wait)
                if (Notifier.progress(context, conversationId, title, line.text, line.steps, startedAt)) {
                    throttle.posted(line, SystemClock.elapsedRealtime())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "progress notification failed: ${e.javaClass.simpleName}")
            }
        }
    }

    private data class ProgressLine(val text: String, val steps: Int)

    // Kept out of run(): that method is at the size where more code trips D8 (see RunMessages).

    /** Stops the running-task notification's updates, then takes it away. */
    private suspend fun endProgress(progress: Job?) {
        progress?.cancelAndJoin()
        guarded("progress notification") { Notifier.cancelProgress(context) }
    }

    private fun notifyResult(conversationId: Long?, title: String?, answer: String, usageLimit: Boolean) {
        guarded("notify") { Notifier.result(context, conversationId, title, answer, quietNow(), planUsageLimit = usageLimit) }
    }

    /** A routine's result has its own id per routine, so it never replaces an ordinary result (or another routine's). */
    private fun notifyRoutineResult(conversationId: Long?, routine: RoutineRun?, answer: String, usageLimit: Boolean) {
        guarded("notify") {
            Notifier.result(
                context, conversationId, routineTitle(routine), answer, quietNow(),
                Notifier.TAG_ROUTINE_RESULT, routine?.routineId?.toInt() ?: conversationId?.toInt() ?: 0,
                planUsageLimit = usageLimit,
            )
        }
    }

    private companion object {
        const val TAG = "PhoneUse"
        /** Soon: the notification carries a Stop too, for whoever has the shade open or is on the lock screen. */
        const val PROGRESS_FIRST_MS = 600L
        const val PROGRESS_EVERY_MS = 1_000L
        const val RESULT_LINGER_MS = 2000L
        const val TIPS_PER_APP = 3
        val SERVICE_LOST: String get() = tr("Accessibility service was turned off", "접근성 서비스가 꺼졌어요")
        val NO_SERVICE: String get() = tr("Please turn on the accessibility service", "접근성 서비스를 켜주세요")
        val NOT_SIGNED_IN: String get() = tr(
            "I need an AI to think with. Your own free key from Google does it, and I'll help you get it.",
            "생각할 때 쓸 AI가 필요해요. Google에서 받는 내 무료 키면 충분하고, 받는 건 제가 도와드릴게요.",
        )

        val OWN_KEY_NOW: String get() = tr(
            "Your tasks on our AI are used up, so I've switched to your own Google key. Ask me once more.",
            "우리 AI로 쓸 수 있는 작업을 다 써서 내 Google 키로 바꿨어요. 한 번만 더 말해 주세요.",
        )

        /** Our server's answers whose way on is the person's own free key. */
        private val NEEDS_KEY = setOf(ModelException.HOSTED_TRIAL_OVER, ModelException.HOSTED_BYOK, ModelException.HOSTED_LIMIT)
        val CANCELLED: String get() = tr("Stopped", "중단됨")
        val ERROR: String get() = tr("Something went wrong", "오류가 발생했어요")
    }
}
