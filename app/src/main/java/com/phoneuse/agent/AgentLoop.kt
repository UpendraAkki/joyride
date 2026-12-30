package com.phoneuse.agent

import com.phoneuse.BuildConfig
import com.phoneuse.chat.HistoryBuilder
import com.phoneuse.i18n.tr
import com.phoneuse.i18n.Lang
import com.phoneuse.cards.CardSpec
import com.phoneuse.chat.ForgottenMemory
import com.phoneuse.chat.MemoryRef
import com.phoneuse.chat.PlanRevision
import com.phoneuse.model.Citation
import com.phoneuse.model.InputItem
import com.phoneuse.model.ModelClient
import com.phoneuse.model.ModelException
import com.phoneuse.model.ModelTurn
import com.phoneuse.model.WebSearchCall
import com.phoneuse.screen.CompressedScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.net.URISyntaxException
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean

sealed interface AgentEvent {
    data object Thinking : AgentEvent
    data class Acting(val description: String, val stepId: Int? = null, val diagnostic: String? = null) : AgentEvent
    data class PlanUpdated(val plan: PlanRevision) : AgentEvent
    data class StepDetail(val stepId: Int, val direct: String, val uncertain: String? = null) : AgentEvent
    data class StepObserved(val stepId: Int, val observation: String) : AgentEvent
    /**
     * The text of a turn that also made tool calls. That text has already been streamed as [TextDelta]s, so
     * consumers must not render both.
     */
    data class Log(val text: String) : AgentEvent

    /**
     * A streamed fragment of the model's reply text. When a turn has both text and tool calls, the text arrives
     * as deltas AND again as [Log]; consumers must not render both.
     */
    data class TextDelta(val text: String) : AgentEvent

    /**
     * The model call is being retried: discard the [TextDelta]s and [Searching]s received since the last
     * [Thinking] or reset.
     */
    data object TextReset : AgentEvent

    /** Sent once per run, just before the first tool that acts on or reads the phone screen. */
    data object DeviceUse : AgentEvent
    /** A result card from show_card; it belongs to this run's reply. */
    data class Card(val card: CardSpec) : AgentEvent

    /** A streamed hosted web tool call (search, open page, or find in page), with its provider ID when available. */
    data class Searching(val call: WebSearchCall) : AgentEvent

    /** The accepted turn's answer citations and completed search records. */
    data class Sources(
        val sources: List<Citation>,
        val searches: List<WebSearchCall> = emptyList(),
        val deferredSearchResults: Map<String, List<Citation>> = emptyMap(),
    ) : AgentEvent

    /** remember saved a memory; the reply shows it with an undo button. */
    data class Remembered(val memory: MemoryRef) : AgentEvent

    /** forget removed a memory; the reply shows it with a button that puts it back. */
    data class Forgot(val memory: ForgottenMemory) : AgentEvent

    /**
     * Sent just before [Finished] when a device task ended with a successful finish, only in runs that keep app
     * tips (an [AgentLoop] with appTips): the app it mostly worked in, the steps taken there (never typed text)
     * and finish's [summary].
     */
    data class DeviceTaskDone(
        val packageName: String,
        val actions: List<String>,
        val summary: String = "",
        /** This run's route to replay next time, when it can be (see RouteRecorder); null otherwise. */
        val route: RouteRecorder.Recorded? = null,
        /** Steps that changed nothing on the screen there. */
        val misses: Set<String> = emptySet(),
    ) : AgentEvent
    /** [decision]: a request to the free decision model; [helper]: a call of the fast helper (delegate). */
    data class Usage(
        val step: Int,
        val inputTokens: Int,
        val outputTokens: Int,
        val millis: Long,
        val cachedTokens: Int = 0,
        val decision: Boolean = false,
        val helper: Boolean = false,
    ) : AgentEvent
    /** [stayInApp]: the model's finish said the result is the other app on screen (see ReturnPolicy). */
    /**
     * [followUp]: finish's question for the user, if any. [end]: where the screen goes next, as the decision model
     * chose it; null when it was not asked or not sure (the app's own rule decides).
     */
    data class Finished(
        val summary: String,
        val stayInApp: Boolean = false,
        val followUp: String? = null,
        val end: EndChoice? = null,
        /** What the reply is about on the screen, in screen pixels: the cursor points at it and outlines it. */
        val point: com.phoneuse.screen.Bounds? = null,
        /** The screen, or the part of it, that the reply shows: a JPEG. */
        val picture: ByteArray? = null,
    ) : AgentEvent
    /** [code]: the model error's code, when a model call is what failed. */
    data class Failed(val message: String, val code: String? = null) : AgentEvent
    data object Cancelled : AgentEvent
}

/**
 * Thread-safe mailbox for mid-task user instructions. The latest instruction comes first: a post wakes whatever the run
 * is waiting on ([awaitPending]), so a model call in flight is dropped and steps it chose are not run.
 */
class SteeringQueue {
    private val queue = ArrayList<String>()
    private var closed = false
    private val posts = kotlinx.coroutines.flow.MutableStateFlow(0)

    @Synchronized fun post(text: String): Boolean {
        if (closed) return false
        queue.add(text)
        posts.value++
        return true
    }

    /** Returns once an instruction is waiting (at once if one already is). */
    suspend fun awaitPending() {
        posts.first { pending() }
    }

    @Synchronized fun drain(): List<String> = queue.toList().also { queue.clear() }

    /** A finish and an explicit send race here: either the run continues with the text or the sender keeps it. */
    @Synchronized fun closeIfEmpty(): Boolean {
        if (queue.isNotEmpty()) return false
        closed = true
        return true
    }

    @Synchronized fun close() { closed = true }

    /** Whether an instruction is waiting (it stays queued). */
    @Synchronized fun pending(): Boolean = queue.isNotEmpty()
}

/**
 * [instructions] is this run's system prompt (personalization included, see [AgentPrompt.build]); it and the tools
 * stay the same for every step so the prompt cache hits, and per-message context goes in [run]'s note instead.
 * [appTips] returns a note of earlier successful ways to work in an app, or null; it is asked once per app, the
 * first time the run sees that app's screen, and the note is added to the input right after.
 */
class AgentLoop(
    private val model: ModelClient,
    private val executor: ToolExecutor,
    private val steering: SteeringQueue,
    private val maxSteps: Int = 150,
    private val instructions: String = AgentPrompt.INSTRUCTIONS,
    private val appTips: (suspend (packageName: String) -> String?)? = null,
    /** Receives each step's [StepTimings] (logged to logcat by the app); null = not measured. */
    private val onTimings: ((StepTimings) -> Unit)? = null,
    /** The fast helper model behind `delegate`; null = the tool is not offered and the main model does everything. */
    helperModel: ModelClient? = null,
    /**
     * Input size (characters of text and reasoning) above which older parts of the run are cut down (see
     * [compact]); about a third to half of the model's window, so a long task never reaches the limit.
     */
    private val inputBudgetChars: Int = INPUT_BUDGET_CHARS,
    /** Jitter for retry waits (tests pass a seeded one). */
    private val random: kotlin.random.Random = kotlin.random.Random.Default,
    /** Lets the model note what it saw after an action, on a model call the run already makes. */
    private val describePreviousStep: Boolean = true,
    /**
     * Saved routes (flows that worked, replayed in one step with run_route); null = none are offered or learned. A
     * run that finishes well hands its own route to the runner with [AgentEvent.DeviceTaskDone].
     */
    private val routes: com.phoneuse.memory.AppRouteStore? = null,
    /**
     * A very cheap decision model that takes the obvious steps (tap this, scroll, go back, wait) itself, so the
     * main model is only called where something has to be understood or written; null = the main model does all.
     */
    private val pilot: Pilot? = null,
    /** Before a light model's "done" is accepted, it is asked once to check every part of the request. */
    private val finishCheck: Boolean = false,
) {
    private val helper = helperModel?.let { Helper(it, executor) }

    init {
        // A wait the run asked for ends early when the user gives a new instruction.
        executor.waitInterrupted = { steering.pending() }
    }

    /**
     * The tools offered to the main model: delegate whenever there is a helper, the step note unless step notes
     * are off, and run_route when routes are kept. None is withdrawn mid-run (delegate answers with an error after
     * the helper fails, and a note the run no longer asks for is ignored), so the tool list, and with it the prompt
     * cache, never changes.
     */
    private val tools = executor.specs
        .filter { (it.name != "delegate" || helper != null) && (it.name != StepNoteModule.NAME || describePreviousStep) } +
        listOfNotNull(RouteReplay.SPEC.takeIf { routes != null })

    /**
     * Runs one user [message] on top of the earlier conversation [history]. With [observeFirst] the current
     * screen is added up front (side-button sheet); otherwise the model starts without one and the screen is
     * only read when a tool needs it. [images] are the photos attached to [message]; they go with the first
     * model call only. [attached] says the message carries attachments (photos or file text): content the user
     * did not write, so the run is marked as having seen third-party text (remember then saves only a guess).
     * [note] is per-message app context (the matching memories), sent as a developer message just before
     * [message] so the instructions stay the same and the prompt cache hits.
     *
     * Events are emitted synchronously: the collector has handled one (e.g. [AgentEvent.DeviceUse]) before the
     * loop moves on. Cancelling the collector cancels any in-flight model call or tool; the flow ends with
     * CancellationException.
     */
    fun run(
        history: List<InputItem>,
        message: String,
        observeFirst: Boolean,
        images: List<InputItem.UserImage> = emptyList(),
        attached: Boolean = images.isNotEmpty(),
        note: String? = null,
    ): Flow<AgentEvent> = flow {
        val tally = RunTally()
        val out = this
        val counted = FlowCollector<AgentEvent> { event ->
            tally.add(event)
            out.emit(event)
        }
        val failure = try {
            if (attached) executor.markThirdParty()
            // The user's own words: what they asked to delete, call, set or enter is read from these, never from a screen.
            // A message with attachments may carry file text the user did not write, so it does not count.
            if (!attached) executor.userSaid(message)
            counted.loop(history, message, observeFirst, images, note)
            return@flow
        } catch (e: CancellationException) {
            throw e
        } catch (e: ServiceUnavailableException) {
            AgentEvent.Failed(tr("Accessibility service was turned off", "접근성 서비스가 꺼졌어요"))
        } catch (e: Fail) {
            AgentEvent.Failed(e.message, e.code)
        } catch (e: Exception) {
            AgentEvent.Failed(tr("Error: ${e.message}", "오류: ${e.message}"))
        } finally {
            steering.close()
            TRACE.info(tally.line())
        }
        emit(failure)
    }

    /** One run's model use, for one summary line in the trace (PU_TRACE), to compare runs before and after a change. */
    private class RunTally {
        private val started = System.nanoTime()
        private var steps = 0
        private var main = 0
        private var decision = 0
        private var helper = 0
        private var input = 0L
        private var cached = 0L
        private var output = 0L
        private var decisionInput = 0L

        fun add(event: AgentEvent) {
            when (event) {
                AgentEvent.Thinking -> steps++
                is AgentEvent.Usage -> when {
                    event.decision -> {
                        decision++
                        decisionInput += event.inputTokens
                    }
                    else -> {
                        if (event.helper) helper++ else main++
                        input += event.inputTokens
                        cached += event.cachedTokens
                        output += event.outputTokens
                    }
                }
                else -> Unit
            }
        }

        fun line(): String = "run summary: steps=$steps main=$main helper=$helper decision=$decision " +
            "in=$input cached=$cached out=$output decisionIn=$decisionInput ms=${(System.nanoTime() - started) / 1_000_000}"
    }

    private class Fail(override val message: String, val code: String? = null) : Exception(message)

    /** The model call was dropped for the user's new instruction (see [streamTurn]). */
    private class SteeredAway : Exception()

    private suspend fun FlowCollector<AgentEvent>.loop(
        history: List<InputItem>,
        message: String,
        observeFirst: Boolean,
        images: List<InputItem.UserImage>,
        note: String?,
    ) {
        val input = ArrayList<InputItem>(history)
        val progress = StepProgress { emit(it) }
        val observations = StepObservations(describePreviousStep)
        note?.takeIf { it.isNotBlank() }?.let { input += InputItem.DeveloperText(it) }
        // Routes that match the request, listed once before it.
        routes?.let { r ->
            val offered = runCatching { r.topRoutes(message, ROUTES_OFFERED) }.getOrDefault(emptyList())
            // Its labels come from apps' screens: the user role, like app tips, never the developer's.
            com.phoneuse.memory.AppRoutes.note(offered)?.let { input += InputItem.UserText(it) }
        }
        input += InputItem.UserText(message, images)
        // Where the newest full screen tree is in the input and that screen; older ones are cut to a one-line digest.
        // Only results that carry a screen (ToolResult.screen) count, never text that merely looks like one.
        var screenAt = -1
        var shownScreen: CompressedScreen? = null
        fun addOutput(item: InputItem, screen: CompressedScreen?) {
            if (screen != null) {
                shownScreen?.let { if (screenAt >= 0) input[screenAt] = elideScreen(input[screenAt], it) }
                screenAt = input.size
                shownScreen = screen
            }
            // What the phone or a tool shows was written by others: it can't carry the marks of the person's own words.
            input += when (item) {
                is InputItem.FunctionOutput -> item.copy(output = OutsideText.unmark(item.output))
                is InputItem.UserText -> {
                    val own = if (item.text.startsWith(PILOT_NOTE)) PILOT_NOTE else ""
                    item.copy(text = own + OutsideText.unmark(item.text.removePrefix(own)))
                }
                else -> item
            }
        }
        // Where the run has been: a revisited screen says so, and the same step going round in a loop is named,
        // then refused (see ScreenJournal).
        val journal = ScreenJournal()
        // This run's steps as a route to replay next time (see RouteRecorder).
        val recorder = RouteRecorder()
        /** [circling]: the step just repeated the same steps a second time (see CYCLE_NOTE). */
        fun annotate(
            output: String, step: Int, action: String, screen: CompressedScreen?, from: CompressedScreen? = null,
            circling: Boolean = false, count: String? = null,
            /** What tells the step from others (see keyOf), and whether the picture shows it did something. */
            key: String = action, pictureMoved: Boolean = false,
        ): String {
            val seen = screen?.let { journal.revisit(step, action, it, from, key) }.takeUnless { pictureMoved }
            val loop = seen != null && "\nLoop: " in seen
            if (loop) recorder.loopSeen()
            val noted = listOfNotNull(seen, count).fold(output, ScreenJournal::withNote)
            // The journal's own loop note already says it, more precisely, for the same step on the same screen.
            return if (circling && !loop) ScreenJournal.withNote(noted, CYCLE_NOTE) else noted
        }
        // The latest screen the model has seen; null until it has seen one.
        var current: CompressedScreen? = null
        // Which picture came with it, if any. In a game or on a canvas the list of elements stays the same whatever is
        // done, so a step aimed by eye is only the same step again while the picture is the same, too.
        var look: Int? = null
        fun keyOf(call: InputItem.FunctionCall, action: String) = if (RepeatGuard.byEye(call)) "$action#$look" else action
        var deviceUsed = false
        // The run worked inside an app, instead of only opening one (see stayHonoured).
        var worked = false
        // Apps whose tips were already looked up, and the device actions taken in each app (for a new tip).
        val tipped = HashSet<String>()
        val actions = LinkedHashMap<String, MutableList<String>>()
        // The steps that did nothing there: the next run in that app need not try them.
        val misses = LinkedHashMap<String, MutableSet<String>>()
        if (observeFirst) {
            emit(AgentEvent.DeviceUse)
            deviceUsed = true
            val observed = executor.observe()
            current = observed.screen ?: throw Fail(tr("Error: couldn't read the screen", "오류: 화면을 읽지 못했어요"))
            look = executor.look(observed.screenshot)
            journal.revisit(0, "start", observed.screen)
            addOutput(InputItem.UserText(observed.output), observed.screen)
            observed.screenshot?.let { addImage(input, it) }
            addTips(input, observed.screen, tipped)
        }

        // Where each step's items start in the input (for compaction: the last few steps are kept whole).
        val stepStarts = ArrayList<Int>()

        /**
         * Cuts down everything before the last [keepSteps] steps: the model's older reasoning is dropped, and older
         * tool results other than screens and the latest plan are cut to their first lines. It runs rarely and in
         * one large cut (only when the input passed the budget, down to well below it), so the cached prompt
         * prefix stays the same between cuts. Returns whether anything changed.
         */
        fun compact(keepSteps: Int): Boolean {
            val keepFrom = stepStarts.getOrNull(stepStarts.size - keepSteps) ?: return false
            val names = input.filterIsInstance<InputItem.FunctionCall>().associate { it.callId to it.name }
            val lastPlan = input.indexOfLast { it is InputItem.FunctionOutput && names[it.callId] == PlanModule.NAME }
            val out = ArrayList<InputItem>(input.size)
            val moved = IntArray(input.size + 1)
            var changed = false
            for ((i, item) in input.withIndex()) {
                moved[i] = out.size
                if (i >= keepFrom || i == lastPlan || i == screenAt) {
                    out += item
                    continue
                }
                when {
                    item is InputItem.Reasoning -> changed = true
                    item is InputItem.FunctionOutput && item.output.length > TRIM_HEAD_CHARS + TRIMMED.length -> {
                        out += item.copy(output = head(item.output, TRIM_HEAD_CHARS) + TRIMMED)
                        changed = true
                    }
                    else -> out += item
                }
            }
            moved[input.size] = out.size
            if (!changed) return false
            if (screenAt >= 0) screenAt = moved[screenAt]
            for (k in stepStarts.indices) stepStarts[k] = moved[stepStarts[k]]
            input.clear()
            input.addAll(out)
            return true
        }

        /** When the input passed the budget: compacts it to well below, keeping as many recent steps as that allows. */
        fun trimToBudget() {
            if (inputSize(input) <= inputBudgetChars) return
            var keep = KEEP_STEPS
            while (keep >= MIN_KEEP_STEPS) {
                compact(keep)
                if (inputSize(input) <= inputBudgetChars * TRIM_TARGET) return
                keep /= 2
            }
        }

        var step = 0
        // What was done so far, in words, and the main model's last note: all the pilot knows of the run.
        val trail = ArrayList<String>()
        // The app whose screen the run last scrolled up (null after a scroll down): the pilot scrolls on that way only.
        var scrollUpIn: String? = null
        fun noteScroll(call: InputItem.FunctionCall, screen: CompressedScreen?) {
            PilotMoves.scrollsUp(call)?.let { up -> scrollUpIn = if (up) screen?.packageName else null }
        }
        // Steps done over and over: in circles, or more often than the person asked for.
        val repeats = RepeatGuard(message)
        var lastThought: String? = null
        var pilotStreak = 0
        var pilotCalls = 0
        var pilotDown = false
        // Failed pilot requests in a row; a passing fault only skips a step, a run of them ends the pilot.
        var pilotFaults = 0
        // The pilot only acts right after a screen action: after a question, an answer, a data lookup, a finish check
        // or a new instruction, the main model holds information the pilot cannot see, so it moves first.
        var pilotMayAct = false
        // The request as the pilot reads it: the message and every instruction the user added since.
        val asked = StringBuilder(message)
        // The user's latest words: the reply's language follows them.
        var lastUserWords = message
        /** One decision request; null when the pilot is down or the request failed (see pilotFaults). */
        suspend fun decide(input: String, questions: Map<String, PilotQuestion>, image: ByteArray? = null): PilotReply? {
            val p = pilot ?: return null
            if (pilotDown) return null
            return try {
                p.decide(input, questions, image).also {
                    pilotFaults = 0
                    emit(AgentEvent.Usage(step, it.inputTokens, 0, it.millis, 0, decision = true))
                    TRACE.info("pilot step=$step answers=${it.answers} in=${it.inputTokens} ms=${it.millis}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A refusal (no access to the model, a bad request) will not pass on a retry: the main model does
                // everything from here. A rate limit, a dropped connection or a server error only skips this request,
                // unless they keep coming (the daily limit is used up, or the network is gone).
                val status = (e as? ModelException)?.status
                pilotFaults++
                if ((status != null && status in 400..499 && status != 408 && status != 429) || pilotFaults >= PILOT_MAX_FAULTS) {
                    pilotDown = true
                }
                TRACE.info("pilot skipped (down=$pilotDown): ${e.message?.take(300)}")
                null
            }
        }
        var finishChecked = false
        // Step checks in a row that found the run going nowhere, and whether the model was told (see PilotMoves.stuck).
        var stuckSeen = 0
        var stuckTold = false
        // Where the check sent the reply back (actions so far), and whether the reply that ends the run is one the
        // free review still could not find on the screen after that.
        var checkedAt = -1
        var unconfirmed = false
        // The last review's first choice was that the reply states what no screen showed, however sure: such a run is
        // not kept as an app tip. A tip is labelled with the reply, and on the phone a made-up amount kept that way
        // came back in the next run of the same question, which repeated it word for word without looking.
        var doubted = false
        // The user said no to a confirmation: nothing but finish runs after it (see UserDeclined). Told once and
        // still not finishing, the run ends with a plain line.
        var declined = false
        var declineBounces = 0
        // Asked to do something on the phone but finishing before touching it: a light model sometimes answers a
        // loosely worded (often spoken) request with an unrelated reply. Send it back to the phone once.
        var idleFinishChecked = false
        // A tool other than finish and the plan ran: an alarm, the volume, a message, a lookup. The request was acted
        // on even when the screen was never touched, so the idle check must not say nothing was done (the model
        // would set a second alarm or send a second message).
        var toolActed = false
        fun needIdleFinishCheck(): Boolean {
            if (declined || idleFinishChecked || deviceUsed || toolActed || !PHONE_ACTION.containsMatchIn(message)) return false
            idleFinishChecked = true
            return true
        }
        /**
         * The finish check to send back for [answer], or null to accept the finish. It is sent at most once a run and
         * only where it always was; with the pilot, the decision model reads the finish first (see [FinishReview]):
         * sure something is missing, the check names it; otherwise no check (one main-model call saved).
         */
        // The end question asked with the review: the actions so far, whether a follow-up was offered, the choice
        // (see endFor).
        var reviewedEnd: Triple<Int, Boolean, EndChoice?>? = null
        // The element the decision model said the reply is about, asked in the same request when the reply named
        // none: the actions so far and the element (see PointQuestion).
        var reviewedPoint: Pair<Int, Int?>? = null
        // A page found off the task or unsafe that back could not leave: nothing on it is touched (see PageGuard).
        var blockedPage: String? = null
        // The last step landed on such a page and the phone went back: the main model picks the next step.
        var pageGuarded = false
        // The screen before the last tap or link that ran without a new page showing in its own read. A link a browser
        // hands to an app opens a moment later (seen on the phone: the read still showed the browser, or no app at all
        // mid-switch), and the bot then tapped and scrolled the shop it landed in. Such a page is judged before it is
        // touched, or when a step is stopped because the screen changed.
        var landFrom: CompressedScreen? = null
        // The tap that left landFrom (its page and element words), and taps found to open a page off the task or
        // unsafe, with where they went: not made again.
        var landTap: Pair<String, String>? = null
        val badTaps = HashMap<Pair<String, String>, String>()
        /**
         * The decision model's verdict on [landed], a page a step opened from [from] (by [tap]): off the task or unsafe,
         * the phone goes back and the model hears why. Null when the page stands (on the task, or the model is unsure).
         * [vouched]: the main model says the user asked for this step. It may have that from a page, so a scam page is
         * left all the same.
         */
        suspend fun judgeLanding(
            landed: CompressedScreen, late: Boolean, from: CompressedScreen?, tap: Pair<String, String>?, vouched: Boolean = false,
        ): ToolResult? {
            landFrom = null
            landTap = null
            val verdict = PageGuard.verdict(decide(PageGuard.input(asked.toString(), trail, landed), PageGuard.questions))
                ?.takeIf { !vouched || it == PageGuard.Verdict.SCAM } ?: return null
            TRACE.info("page guard step=$step ${PageGuard.page(landed)} -> $verdict${if (late) " (late)" else ""}")
            val where = PageGuard.address(landed)?.let(PageGuard::host) ?: landed.packageName ?: "the page"
            tap?.let { badTaps[it] = where }
            // Another app opened (a link handed to a shop's app): back would only go back inside it, so the app the
            // step was in is brought back instead.
            val fromApp = from?.packageName?.takeIf { it != landed.packageName && Regex("[A-Za-z0-9_.]+").matches(it) }
            val leave = if (fromApp != null) {
                InputItem.FunctionCall("guard$step", "open_app", """{"package":"$fromApp"}""")
            } else {
                InputItem.FunctionCall("guard$step", "press_key", """{"key":"back"}""")
            }
            val back = executor.execute(leave, landed)
            // Back did not leave it (a page that traps back): nothing on it is touched while the phone is there.
            blockedPage = PageGuard.page(landed)?.takeIf { it == PageGuard.page(back.screen) }
            pageGuarded = true
            // A detour the guard undid is not a route to replay (replays are not guarded).
            recorder.loopSeen()
            trail += "went back from ${PageGuard.page(landed)}"
            return back.copy(output = PageGuard.note(verdict, landed, late) + "\n\n" + back.output)
        }
        /**
         * A tap or link that landed on a page the task never asked for, or on a scam or spam page: the phone goes
         * back at once and the model hears why, in place of the step's result. One free decision request, only when
         * the step changed the site or app; never after the user's no.
         */
        suspend fun guardPage(call: InputItem.FunctionCall, before: CompressedScreen?, result: ToolResult): ToolResult {
            if (declined) return result
            val landed = result.screen
            // A step that did not run (stale, interrupted, refused) did not open what is on screen now: an incoming
            // call or an app the user switched to is not the bot's to leave. Unless the last tap's page came up late
            // and is what stopped it ("the screen changed since you read it").
            if (!PageGuard.ran(call, result.output)) {
                val from = landFrom
                if (from == null || landed == null || !PageGuard.landed(from, landed)) return result
                return judgeLanding(landed, late = true, from, landTap) ?: result
            }
            if (call.name !in PageGuard.TOOLS) {
                if (call.name in PageGuard.MOVES) {
                    // The page the last tap opened late came up while this step ran (a scroll ran in it): judged now.
                    val from = landFrom
                    if (from != null && landed != null && PageGuard.landed(from, landed)) {
                        return judgeLanding(landed, late = true, from, landTap) ?: result
                    }
                    landFrom = null
                    landTap = null
                }
                return result
            }
            // The user asked for exactly this tap ("post it", "open that link"), says the model.
            val vouched = PageGuard.userAuthorized(call)
            // Read mid-switch (no app in front): read once more, a moment later, to see where the step went.
            val seen = if (landed != null && landed.packageName == null && !landed.captureBlocked) {
                delay(MID_SWITCH_READ_MS)
                executor.freshScreen() ?: landed
            } else {
                landed
            }
            if (seen == null || !PageGuard.landed(before, seen)) {
                // Nothing new in the step's own read: a page it opens late is judged before the bot touches it.
                landFrom = before.takeIf { !vouched }
                landTap = if (vouched) null else PageGuard.tapKey(call, before)
                return result
            }
            return judgeLanding(seen, late = false, before, PageGuard.tapKey(call, before), vouched) ?: result
        }
        /** Before [call] touches or moves the phone: the page the last tap opened a moment late, judged first (see landFrom). */
        suspend fun lateLanding(call: InputItem.FunctionCall): ToolResult? {
            val from = landFrom ?: return null
            var now = current ?: return null
            if (declined || call.name !in PageGuard.MOVES) return null
            // The app may have changed since the last read: on the phone the shop's app came up while the model chose
            // its next step, and that scroll ran in the shop. Asked of the window list; read anew only when it did.
            val front = executor.frontPackage()
            if (front != null && front != now.packageName) now = executor.freshScreen() ?: now
            if (!PageGuard.landed(from, now)) return null
            return judgeLanding(now, late = true, from, landTap)
        }
        /**
         * Why [call] is refused, or null: it would touch the page found off the task or unsafe, which the phone is
         * still on, or tap again what opened such a page.
         */
        fun refusal(call: InputItem.FunctionCall): String? {
            PageGuard.tapKey(call, current)?.let { key -> badTaps[key]?.let { return PageGuard.tappedBefore(it) } }
            val b = blockedPage ?: return null
            if (PageGuard.page(current) != b) {
                blockedPage = null
                return null
            }
            return PageGuard.REFUSED.takeIf { call.name in PageGuard.TOUCH_TOOLS }
        }
        // What the reply is about is picked on the screen as it is at the finish, read once: the last step's screen
        // can be a moment old (results still loading under the keyboard), and the outline goes on the same read.
        var pointRead: Pair<Int, CompressedScreen?>? = null
        suspend fun pointScreen(): CompressedScreen? {
            pointRead?.takeIf { it.first == trail.size }?.let { return it.second }
            // A withheld screen (an app that keeps its screen from us) is never read again for its text.
            val s = if (current == null || current?.captureBlocked == true) current else executor.freshScreen() ?: current
            pointRead = trail.size to s
            return s
        }
        suspend fun reviewed(answer: String, followUp: String?, wantPoint: Boolean): String? {
            // A request with a condition (at night, every day, from now on) is easy to half-do in a few steps: check it early.
            val minSteps = if (CONDITION.containsMatchIn(message)) 1 else FINISH_CHECK_MIN_STEPS
            // After the user's no, the request is meant to stay part-done: no review pushes to finish it.
            if (declined || !finishCheck || !deviceUsed || step < minSteps) return null
            // Sent back once already: never a second main-model call. When the run went on to look (actions since), the
            // free review looks once more, and a reply still not backed by the screen is marked so the user knows.
            val again = finishChecked
            if (again && (checkedAt < 0 || trail.size <= checkedAt || pilot == null || pilotDown)) return null
            // One request: the review, and where the screen goes if the reply stands.
            val pointOn = if (wantPoint && pilot != null && !pilotDown) pointScreen() else null
            val shot = if (pilot?.takesImages == true && !pilotDown) executor.reviewShot() else null
            val reviewQuestions = FinishReview.questions + EndQuestion.questions(followUp != null) +
                (pointOn?.let { PointQuestion.questions(it) } ?: emptyMap())
            fun reviewInput(picture: Boolean) =
                FinishReview.input(asked.toString(), trail, answer, pointOn ?: current, followUp, picture = picture)
            var reply = decide(reviewInput(shot != null), reviewQuestions, shot)
            // The picture was turned down during that request and the text said one came: asked again without it
            // (once a session: pictures are not sent again).
            if (shot != null && reply != null && pilot?.takesImages == false) reply = decide(reviewInput(false), reviewQuestions)
            // The end choice holds even when the review is unsure: the model often sends its reply back after the
            // check, the same or reworded, with nothing done in between, and then the end needs no second request.
            if (reply != null) reviewedEnd = Triple(trail.size, followUp != null, EndQuestion.choice(reply))
            if (reply != null && wantPoint) reviewedPoint = trail.size to PointQuestion.element(reply)
            val verdict = reply?.let(FinishReview::verdict)
            doubted = reply?.answers?.get(FinishReview.NAME)?.choice == FinishReview.UNSUPPORTED
            if (again) {
                checkedAt = -1
                unconfirmed = (verdict as? FinishVerdict.Incomplete)?.unsupported == true
                return null
            }
            if (verdict == FinishVerdict.Complete) return null
            // The review answered but is not sure anything is missing: the reply stands. Sent back anyway, the same
            // reply came back on the phone (missing_part at 0.40, then an identical answer): one main-model call for
            // nothing. Without a review (no decision model, or it failed) the usual check still applies.
            if (verdict == null && reply?.answers?.get(FinishReview.NAME) != null) return null
            finishChecked = true
            checkedAt = trail.size
            return (verdict as? FinishVerdict.Incomplete)?.let { "$FINISH_CHECK\n${it.note}" } ?: FINISH_CHECK
        }
        suspend fun finishCheckFor(answer: String, followUp: String? = null, wantPoint: Boolean = false, picture: ResultPicture = ResultPicture.NONE): String? {
            val check = reviewed(answer, followUp, wantPoint)
            if (declined || !finishCheck) return check
            val undone = undoneNow(trail)
            // Going back anyway: the clean picture comes along, whatever it saw before.
            if (picture != ResultPicture.NONE && (look == null || check != null)) showProof()?.let { look = it }
            return listOfNotNull(check, undone, PROOF_NOTE.takeIf { proof != null }).joinToString("\n").ifEmpty { null }
        }
        /**
         * Where the screen goes after [answer] (ask, back or stay): the decision model's choice from the review's
         * request when it ran, else one free decision request. Null without the pilot or when it is not sure.
         */
        suspend fun endFor(answer: String, followUp: String?, wantPoint: Boolean = false): EndChoice? {
            // Asked with the review and nothing done since: the same screen, the same choice. A follow-up that is new
            // (or gone) changes the options, so that one is asked again.
            reviewedEnd?.let { (actions, offered, choice) ->
                if (actions == trail.size && offered == (followUp != null) && (!wantPoint || reviewedPoint?.first == actions)) return choice
            }
            if (!deviceUsed) return null
            val pointOn = if (wantPoint && pilot != null && !pilotDown) pointScreen() else null
            val reply = decide(
                FinishReview.input(asked.toString(), trail, answer, pointOn ?: current, followUp),
                EndQuestion.questions(followUp != null) + (pointOn?.let { PointQuestion.questions(it) } ?: emptyMap()),
            )
            if (reply != null && wantPoint) reviewedPoint = trail.size to PointQuestion.element(reply)
            return EndQuestion.choice(reply)
        }
        /** The element the decision model picked for the reply on the screen as it is now, if it was asked. */
        fun pickedPoint(): Int? = reviewedPoint?.takeIf { it.first == trail.size }?.second
        /** The reply, with a line saying so when the second review still could not find it on the screen. */
        fun confirmedOr(reply: String): String {
            if (!unconfirmed) return reply
            val korean = lastUserWords.any { it in '\uAC00'..'\uD7A3' }
            return reply + "\n\n" + if (korean) FinishReview.UNCONFIRMED_KO else FinishReview.UNCONFIRMED
        }
        // A reply in Korean to a user who wrote in another language goes back once (see ReplyLanguage).
        var languageChecked = false
        fun wrongLanguage(answer: String): Boolean {
            if (languageChecked || !ReplyLanguage.slippedIntoKorean(lastUserWords, answer)) return false
            languageChecked = true
            return true
        }
        // The screen of the last step may still change (see Speculation); the next model call watches it.
        var watch: ScreenWatch? = null
        var overflowRetried = false
        /**
         * Keeps [call] (run on [screen], in [pkg]'s app) as a step of that app's tip, unless it failed or says nothing.
         * [nothing]: it changed neither the list nor the picture, so it is kept as one that does not help there.
         */
        fun recordTip(call: InputItem.FunctionCall, screen: CompressedScreen?, description: String, output: String, pkg: String?, nothing: Boolean = false) {
            // A step stopped or refused did nothing: on the phone a stale tap ("STOPPED") was kept as a tip step.
            if (appTips == null || call.name !in TIP_ACTIONS || NOT_DONE.any { output.startsWith(it) }) return
            // Tips go back into the model's input: English, so they never pull the reply into another language.
            val tipDescription = if (!Lang.korean) description else describe(call, screen, korean = false)
            val stepText = tipStep(call, screen, tipDescription)
            if (pkg == null || pkg in NO_TIP_PACKAGES || stepText == null) return
            if (nothing) misses.getOrPut(pkg) { LinkedHashSet() } += RepeatGuard.nameOf(call, stepText)
            else actions.getOrPut(pkg) { ArrayList() } += stepText
        }
        steps@ while (true) {
            val instructed = addSteering(input)
            if (instructed.isNotEmpty()) {
                instructed.forEach { asked.append("\n\nLater instruction from the user: ").append(it) }
                lastUserWords = instructed.last()
                pilotMayAct = false
                // The user wrote again after saying no: their new words lead from here.
                declined = false
                declineBounces = 0
                // "Yes, buy it there": the user's own words may send the bot to a page the guard turned away from.
                blockedPage = null
                landFrom = null
                landTap = null
                badTaps.clear()
                stuckSeen = 0
                stuckTold = false
                instructed.forEach(repeats::instructed)
            }
            if (step >= maxSteps) throw Fail(tr("Step limit exceeded", "단계 한도 초과"))
            val pilotScreen = current
            if (pilot != null && !pilotDown && !declined && pilotMayAct && pilotScreen != null && deviceUsed && step >= 1 &&
                pilotStreak < PILOT_STREAK && !pilotScreen.captureBlocked && !steering.pending()
            ) {
                val scrollingUp = scrollUpIn != null && scrollUpIn == pilotScreen.packageName
                val pilotReply = decide(PilotMoves.input(asked.toString(), trail, lastThought, pilotScreen), PilotMoves.questions(pilotScreen, scrollingUp, counted = repeats.asked != null))
                stuckSeen = if (PilotMoves.stuck(pilotReply)) stuckSeen + 1 else 0
                val move = pilotReply?.let { PilotMoves.move(it, ++pilotCalls) }
                // The user spoke while it decided: that move was for the old instruction.
                if (steering.pending()) continue@steps
                val call = move?.call
                val pilotAction = call?.let { describe(it, pilotScreen) }
                val pilotStep = pilotAction?.let { RepeatGuard.nameOf(call, it) }
                // The pilot is held to the same loop checks as the main model: never a third round of the same steps.
                if (call != null && pilotAction != null && pilotStep != null && refusal(call) == null &&
                    (call.name !in LOOP_GUARDED || journal.loopRefusal(pilotStep, pilotScreen, repeats.tooMany - 1) == null) &&
                    (call.name !in TIP_ACTIONS || !repeats.circles(pilotStep, pilotScreen) && repeats.refusal(pilotStep) == null)
                ) {
                    step++
                    pilotStreak++
                    stepStarts += input.size
                    if (call.name in WORK_TOOLS) worked = true
                    val actionId = if (call.name !in QUIET_TOOLS) progress.start(StepWords.of(call, pilotScreen, pilotAction), call) else null
                    // The page the last tap opened a moment late: judged before this step touches it, which then does not run.
                    val result = lateLanding(call) ?: run {
                        val executed = executor.execute(call, pilotScreen, onFact = { progress.recordFact(actionId, it) }, fromPilot = true)
                            .also { recorder.step(call, pilotScreen, it.output) }
                        // The judge of a page it opened reads the step that opened it, as on the main path.
                        trail += pilotStep
                        guardPage(call, pilotScreen, executed)
                    }
                    progress.complete(actionId, call.name, result, observations)
                    noteScroll(call, pilotScreen)
                    if (call.name in TIP_ACTIONS) repeats.acts(pilotStep, pilotScreen)
                    val counted = call.name in TIP_ACTIONS && NOT_DONE.none { result.output.startsWith(it) }
                    if (counted) repeats.did(pilotStep)
                    if (!pageGuarded) recordTip(call, pilotScreen, pilotAction, result.output, pilotScreen.packageName)
                    // A step that failed or was refused goes to the main model, which sees why.
                    if (result.output.startsWith("ERROR") || result.output.startsWith("CANCELLED") || pageGuarded) pilotStreak = PILOT_STREAK
                    pageGuarded = false
                    val from = pilotScreen.takeIf { call.name in LOOP_GUARDED }
                    val circling = call.name in TIP_ACTIONS && repeats.nearlyCircles()
                    if (UserDeclined.inOutput(result.output)) declined = true
                    val pilotOutput = if (declined) UserDeclined.withNote(result.output, changed = steering.pending()) else result.output
                    val annotated = annotate(pilotOutput, step, pilotStep, result.screen, from, circling, if (counted) repeats.note() else null)
                    addOutput(InputItem.UserText(PILOT_NOTE + pilotAction + "\n" + annotated), result.screen)
                    result.screenshot?.let { addImage(input, it) }
                    result.screen?.let { current = it; look = executor.look(result.screenshot) }
                    addTips(input, result.screen, tipped)
                    watch = executor.takeWatch()
                    continue
                }
            }
            pilotStreak = 0
            // Set again below from what this turn runs.
            pilotMayAct = false
            // The free step check found the run going nowhere twice in a row, after some work: told once (no extra call).
            if (stuckSeen >= STUCK_ROUNDS && !stuckTold && trail.size >= STUCK_MIN_ACTIONS) {
                stuckTold = true
                input += InputItem.UserText(PilotMoves.STUCK_NOTE)
                TRACE.info("stuck note step=$step")
            }
            step++
            emit(AgentEvent.Thinking)
            trimToBudget()

            val started = System.nanoTime()
            var restarts = 0
            var turn: ModelTurn
            val acceptedInputChars: Int
            while (true) {
                val request = observations.requestInput(input)
                val next = try {
                    streamTurn(request, watch.takeIf { restarts < Speculation.MAX_RESTARTS })
                } catch (e: SteeredAway) {
                    // A new instruction while the model was deciding: ask again with it (this call is not counted).
                    step--
                    continue@steps
                } catch (e: Overflow) {
                    // Too long for the model after all: cut down to the last couple of steps and try once more.
                    if (overflowRetried || !compact(MIN_KEEP_STEPS)) throw Fail(ModelRetry.message(e.error))
                    overflowRetried = true
                    emit(AgentEvent.TextReset)
                    continue
                }
                if (next != null) {
                    turn = next
                    acceptedInputChars = instructions.length + textSize(request)
                    break
                }
                // The screen changed after the model was sent it: show the new one and ask again.
                restarts++
                val observed = executor.observe()
                observations.refresh(if (executor.canDescribeScreen(observed)) observed.screen else null)
                observed.screen?.let { current = it }
                addOutput(InputItem.UserText(SCREEN_CHANGED + observed.output.removePrefix("# Screen\n")), observed.screen)
                watch = executor.takeWatch()
            }
            watch = null
            val runs = runnable(turn.calls)
            // A call after finish won't run, including when steering supersedes that finish.
            val finishAt = runs.indexOfFirst { it.name == "finish" }
            progress.accept(observations, if (finishAt < 0) runs else runs.take(finishAt + 1), turn.text)
            // Attached photos go with the first model call only; later steps carry the model's own reading of them.
            if (step == 1) dropAttachedImages(input)
            val millis = (System.nanoTime() - started) / 1_000_000
            turn.usage?.let { emit(AgentEvent.Usage(step, it.inputTokens, it.outputTokens, millis, it.cachedTokens)) }
            val timing = StepTimings(
                step, millis, turn.firstByteMs, turn.firstOutputMs, turn.usage?.inputTokens,
                acceptedInputChars, restarts = restarts,
            )
            executor.clock.reset()
            val toolsStarted = System.nanoTime()
            val toolNames = ArrayList<String>()
            fun reportTimings() {
                val report = onTimings ?: return
                val c = executor.clock
                report(
                    timing.copy(
                        tools = toolNames, toolMs = (System.nanoTime() - toolsStarted) / 1_000_000,
                        settleMs = c.settleMs, settle = c.settle, readMs = c.readMs, shotMs = c.shotMs,
                        screenChars = c.screenChars,
                    ),
                )
            }
            if (turn.citations.isNotEmpty() || turn.searches.isNotEmpty() || turn.deferredSearchResults.isNotEmpty()) {
                executor.markThirdParty()
                emit(AgentEvent.Sources(turn.citations, turn.searches, turn.deferredSearchResults))
            }

            stepStarts += input.size
            if (turn.calls.isEmpty()) {
                reportTimings()
                // An empty reply is a fault (a response we failed to read), never a silent success.
                val text = turn.text ?: throw Fail(tr("Error: the model's reply was empty. Please try again", "오류: 모델 답이 비어 있어요. 다시 시도해 주세요"))
                val check = when {
                    needIdleFinishCheck() -> IDLE_FINISH_CHECK
                    wrongLanguage(text) -> ReplyLanguage.NOTE
                    else -> finishCheckFor(text)
                }
                if (check != null) {
                    input += turn.reasoning
                    input += InputItem.AssistantText(text)
                    input += InputItem.UserText(check)
                    continue
                }
                // The user wrote while this answer was being written: it goes on with the new instruction.
                if (!steering.closeIfEmpty()) {
                    input += turn.reasoning
                    emit(AgentEvent.Log(text))
                    input += InputItem.AssistantText(text)
                    continue
                }
                emit(AgentEvent.Finished(confirmedOr(text), end = endFor(text, null)))
                return
            }
            // The model's own reasoning goes back in, so the next step remembers its plan and what it tried.
            input += turn.reasoning
            if (turn.text != null) {
                emit(AgentEvent.Log(turn.text))
                input += InputItem.AssistantText(turn.text)
                lastThought = turn.text
            }
            var ended = false
            // Whether this turn ran a screen action, and whether anything in it keeps the pilot out of the next step.
            var screenActed = false
            var pilotBlocked = false
            var bounced = false
            for (call in turn.calls) {
                // Parallel calls exist so a plan update or data lookups can ride along with the action; any other
                // screen action after the first is sent back unrun, since it was chosen on a screen that is gone.
                // After a finish that the user's new instruction overrode, the rest of the turn is not run either.
                if (ended || runs.none { it === call }) {
                    pilotBlocked = true
                    input += call
                    addOutput(InputItem.FunctionOutput(call.callId, if (ended) AFTER_FINISH else ONE_ACTION), null)
                    continue
                }
                // The user gave a new instruction after this turn was chosen: none of its steps run, the instruction
                // leads (finish has its own account of this, below). Notes that only record still go in.
                if (call.name != "finish" && call.name !in RECORD_ONLY && steering.pending()) {
                    pilotBlocked = true
                    input += call
                    addOutput(InputItem.FunctionOutput(call.callId, STEERED_NOT_RUN), null)
                    continue
                }
                if (declined && call.name != "finish") {
                    bounced = true
                    pilotBlocked = true
                    input += call
                    addOutput(InputItem.FunctionOutput(call.callId, UserDeclined.NOT_RUN), null)
                    continue
                }
                if (!deviceUsed && (call.name in ToolExecutor.DEVICE_TOOLS || call.name == "delegate")) {
                    // Before the helper's first look as well: the touch blocker and the service check come first.
                    emit(AgentEvent.DeviceUse)
                    deviceUsed = true
                }
                if (call.name in WORK_TOOLS) worked = true
                // finish is reported once, by the Finished event below; a card shows itself.
                val description = describe(call, current)
                // The same step on the same screen that already went round twice is not run a third time.
                // A link's row shows its label and host, which different links share and one link can vary. The
                // loop check and the journal name the link itself.
                val journalAction = if (call.name == "open_uri") describe(call, current, chatLabel = false) else RepeatGuard.nameOf(call, description)
                val stepKey = keyOf(call, journalAction)
                // The same step on the very same screen, which led to the same screen each time, is refused with
                // its own, more precise account first.
                if (call.name in LOOP_GUARDED) {
                    journal.loopRefusal(journalAction, current, repeats.tooMany - 1, stepKey)?.let { refusal ->
                        recorder.loopSeen()
                        pilotBlocked = true
                        input += call
                        addOutput(InputItem.FunctionOutput(call.callId, refusal), null)
                        continue
                    }
                }
                // Going round in circles (the same few steps again and again, even on changing screens): the third
                // round is not run; the model has to ask the user or finish with an honest account.
                // Far more often than they asked for: not run either, though every scroll of a feed shows something new.
                val tooOften = when {
                    call.name !in TIP_ACTIONS -> null
                    repeats.circles(stepKey, current) -> CYCLE_REFUSAL
                    else -> repeats.refusal(journalAction)
                }
                if (tooOften != null) {
                    recorder.loopSeen()
                    pilotBlocked = true
                    input += call
                    addOutput(InputItem.FunctionOutput(call.callId, tooOften), null)
                    continue
                }
                // A refused call did nothing, so it gets no row.
                val actionId = if (call.name !in QUIET_TOOLS) progress.start(StepWords.of(call, current, description), call) else null

                val screenBefore = current
                val before = current?.packageName
                toolNames += call.name
                // The page the last tap opened a moment late: judged before this step touches it, which then does not run.
                val late = if (call.name == RouteReplay.TOOL && routes != null) null else lateLanding(call)
                if (call.name !in QUIET_TOOLS && late == null) trail += journalAction
                noteScroll(call, current)
                if (call.name in TIP_ACTIONS) repeats.acts(stepKey, current)
                if (call.name == "delegate" && helper != null) {
                    pilotBlocked = true
                    landFrom = null
                    input += call
                    if (!helper.available) {
                        addOutput(InputItem.FunctionOutput(call.callId, HELPER_DOWN), null)
                        continue
                    }
                    val r = runHelper(helper, call, step, progress, observations)
                    recorder.step(call, screenBefore, Helper.output(r))
                    if (!r.ok && r.report == Helper.USER_CANCELLED) declined = true
                    val helperOutput = if (declined) UserDeclined.withNote(Helper.output(r), changed = steering.pending()) else Helper.output(r)
                    addOutput(InputItem.FunctionOutput(call.callId, annotate(helperOutput, step, description, r.screen)), r.screen)
                    r.screen?.let { current = it; look = null }
                    continue
                }
                val onFact: suspend (ActionFact) -> Unit = { progress.recordFact(actionId, it) }
                val result = if (late != null) {
                    late
                } else if (call.name == RouteReplay.TOOL && routes != null) {
                    landFrom = null
                    withActionFacts(onFact) { record -> RouteReplay.run(call, current, routes, executor, recorder, record) }
                } else if (refusal(call) != null) {
                    ToolResult(refusal(call)!!, current, null, null)
                } else if (call.name == "touch_path" && look == null && !executor.knowsSurface(call, current)) {
                    executor.pictureFirst() ?: executor.execute(call, current, onFact = onFact)
                } else {
                    guardPage(call, screenBefore, executor.execute(call, current, onFact = onFact).also { recorder.step(call, screenBefore, it.output) })
                }
                progress.complete(actionId, call.name, result, observations)
                if (call.name !in IDLE_TOOLS) toolActed = true
                result.plan?.let { emit(AgentEvent.PlanUpdated(it)) }
                // Debug builds only: arguments and outputs carry typed text, messages and screen contents.
                if (BuildConfig.DEBUG) {
                    TRACE.info("step=$step call=${call.name} args=${call.argumentsJson.take(300)} -> ${result.output.take(1500).replace('\n', '|')}")
                }
                val declinedNow = !declined && UserDeclined.inOutput(result.output)
                if (declinedNow) declined = true
                val picture = executor.look(result.screenshot)
                // Neither the list nor the picture changed: said outright, or it reports a drawing that is not there.
                val did = if (picture != null && picture == look) result.output.replaceFirst(ToolExecutor.SEE_PICTURE, NOTHING_THERE) else result.output
                // The user wrote while the run was finishing: it goes on with the new instruction instead.
                val idleRecheck = result.finishedSummary != null && needIdleFinishCheck()
                val languageRecheck = !idleRecheck && result.finishedSummary != null &&
                    wrongLanguage(listOfNotNull(result.finishedSummary, result.followUp).joinToString(" "))
                val recheck = if (!idleRecheck && !languageRecheck && result.finishedSummary != null) {
                    finishCheckFor(result.finishedSummary, result.followUp, wantPoint = result.pointElement == null && result.pointBox == null, result.picture)
                } else {
                    null
                }
                val overridden = result.finishedSummary != null &&
                    (idleRecheck || languageRecheck || recheck != null || !steering.closeIfEmpty())
                val output = when {
                    idleRecheck -> IDLE_FINISH_CHECK
                    languageRecheck -> ReplyLanguage.NOTE
                    recheck != null -> recheck
                    overridden -> NOT_FINISHED
                    declinedNow -> UserDeclined.withNote(did, changed = steering.pending())
                    else -> did
                }
                // The review of the reply reads the actions, not their results: a drawing that is not there has to show in them.
                if (call.name !in QUIET_TOOLS && late == null) markOutcome(trail, did)
                val circling = call.name in TIP_ACTIONS && repeats.nearlyCircles()
                val counted = call.name in TIP_ACTIONS && NOT_DONE.none { result.output.startsWith(it) }
                if (counted) repeats.did(journalAction)
                input += call
                val from = screenBefore.takeIf { call.name in LOOP_GUARDED }
                // The list alone cannot say so: a like only turns red.
                val nothing = call.name != "type_text" && NO_CHANGE in did.lineSequence().first() && picture != null && picture == look
                val pictureMoved = RepeatGuard.byEye(call) && picture != null && look != null && picture != look
                val noted = annotate(output, step, journalAction, result.screen, from, circling, if (counted) repeats.note() else null, stepKey, pictureMoved)
                addOutput(InputItem.FunctionOutput(call.callId, noted), result.screen)
                if (result.screen != null) look = picture
                addShot(input, result.screenshot)
                if (result.extraShots.isNotEmpty()) addImages(input, result.extraShots)
                result.screen?.let { current = it }
                result.card?.let { emit(AgentEvent.Card(it)) }
                result.remembered?.let { emit(AgentEvent.Remembered(it)) }
                result.forgotten?.let { emit(AgentEvent.Forgot(it)) }
                // Opening an app counts for the app it opened; other actions for the app they acted in.
                if (!pageGuarded) {
                    recordTip(call, screenBefore, description, result.output,
                        if (call.name == "open_app" || call.name == "open_uri") current?.packageName else before, nothing)
                }
                // The pilot may take the next step only after screen actions that ran (see pilotMayAct).
                if (call.name !in PILOT_AFTER || result.finishedSummary != null || NOT_DONE.any { result.output.startsWith(it) } || pageGuarded) {
                    pageGuarded = false
                    pilotBlocked = true
                } else if (call.name in PILOT_SCREEN_ACTIONS) {
                    screenActed = true
                }
                addTips(input, result.screen, tipped)
                if (appTips != null && result.finishedSummary != null && result.finishedOk && !overridden && !doubted) {
                    // The app with the most actions; the later one on a tie.
                    actions.entries.toList().asReversed().maxWithOrNull(compareBy { it.value.size })
                        ?.let { (pkg, list) ->
                            emit(AgentEvent.DeviceTaskDone(pkg, list.toList(), result.finishedSummary, misses = misses[pkg].orEmpty() - list.toSet(), route = recorder.route().takeIf { routes != null }))
                        }
                }
                if (result.finishedSummary != null) {
                    if (overridden) {
                        ended = true
                        continue
                    }
                    reportTimings()
                    // The model's stay_in_app is not taken on its word: a game it finished or a form it filled is
                    // not something the user stays to watch, so after working in an app only live media or a call keeps it.
                    val stayHonoured = result.stayInApp && (!worked || executor.playingOrInCall())
                    // "At index [11]" means nothing to the user: the words go, and that element is the one pointed at.
                    val (summary, named) = ElementMentions.strip(result.finishedSummary, current)
                    val unpointed = result.pointElement == null && result.pointBox == null && named == null
                    val end = endFor(summary, result.followUp, wantPoint = unpointed)
                    val point = if (unpointed) {
                        // Picked on the fresh read the decision model was shown: placed on that same read.
                        pickedPoint()?.let { e -> pointRead?.takeIf { it.first == trail.size }?.second?.let { FinishPoint.element(it, e) } }
                    } else {
                        // Placed on a fresh read: the screen may have moved since the model saw it.
                        current?.let { executor.livePoint(it, result.pointElement ?: named, result.pointBox) }
                    }
                    finishWith(result.picture, AgentEvent.Finished(confirmedOr(summary), stayHonoured, result.followUp, end, point))
                    return
                }
            }
            if (bounced && ++declineBounces > 1) {
                reportTimings()
                val korean = lastUserWords.any { it in '\uAC00'..'\uD7A3' }
                emit(AgentEvent.Finished(if (korean) "알겠어요, 여기서 멈출게요." else "Okay, I stopped there."))
                return
            }
            pilotMayAct = screenActed && !pilotBlocked
            watch = executor.takeWatch()
            reportTimings()
        }
    }

    /** The last event of a run, with the picture its reply shows. Out of [loop], which is at the size a method may have. */
    private suspend fun FlowCollector<AgentEvent>.finishWith(picture: ResultPicture, finished: AgentEvent.Finished) {
        val shown = when (picture) {
            ResultPicture.NONE -> null
            ResultPicture.PART -> executor.resultPicture(finished.point)
            ResultPicture.SCREEN -> executor.resultPicture(null)
        }
        emit(if (shown == null) finished else finished.copy(picture = shown))
    }

    /**
     * Adds the user's instructions sent while the run works, as user messages; they count as the user's words.
     * Returns the instructions added.
     */
    private fun addSteering(input: MutableList<InputItem>): List<String> {
        val texts = steering.drain()
        for (text in texts) {
            executor.userSaid(text)
            input += InputItem.UserText(STEERING_PREFIX + text)
        }
        return texts
    }

    /** Characters of text and reasoning in [input] (images not counted), for the trim budget. */
    private fun inputSize(input: List<InputItem>): Int = textSize(input) + input.sumOf {
        if (it is InputItem.Reasoning) ((it.raw["encrypted_content"] as? JsonPrimitive)?.content?.length ?: it.raw.toString().length) else 0
    }

    /** The first [max] characters of [s], never ending in half of a surrogate pair. */
    private fun head(s: String, max: Int): String {
        val cut = s.take(max)
        return if (cut.isNotEmpty() && cut.last().isHighSurrogate()) cut.dropLast(1) else cut
    }

    /** Runs [call] (a delegate) on [helper], showing each helper action as a progress line. */
    private suspend fun FlowCollector<AgentEvent>.runHelper(
        helper: Helper, call: InputItem.FunctionCall, step: Int, progress: StepProgress, observations: StepObservations,
    ): Helper.Result {
        val args = try {
            Json.parseToJsonElement(call.argumentsJson) as? JsonObject
        } catch (e: Exception) {
            null
        }
        val task = (args?.get("task") as? JsonPrimitive)?.content
        if (task.isNullOrBlank()) return Helper.Result(false, "ERROR: task required", null, 0, 0)
        val doneWhen = (args["done_when"] as? JsonPrimitive)?.content
        val steps = ((args["max_steps"] as? JsonPrimitive)?.content?.toIntOrNull() ?: Helper.DEFAULT_STEPS)
            .coerceIn(1, Helper.MAX_STEPS)
        val parent = progress.start(tr("Quick helper: ${task.take(60)}", "빠른 도우미: ${task.take(60)}"))
        // The helper is asked nothing, so its requests carry no extra text. Its last action can still be described,
        // by the main model, when the helper stopped right after it (the hand-over below).
        val helperObservations = StepObservations(describePreviousStep, fromHelper = true)
        val result = helper.run(
            task, doneWhen, steps,
            onAction = { c, screen -> progress.start("⚡ " + StepWords.of(c, screen, describe(c, screen)), c) },
            progress = progress, observations = helperObservations,
            onUsage = { u -> emit(AgentEvent.Usage(step, u.inputTokens, u.outputTokens, 0, helper = true)) },
            interrupted = { steering.pending() },
            random = random,
        )
        val handedOff = helperObservations.transferTo(observations, result.screen)
        emit(AgentEvent.StepDetail(parent, if (result.ok) tr("The helper handed the task back to the main assistant.", "도우미가 메인 AI에 작업을 다시 넘겼어요.")
            else tr("The helper stopped before finishing its part.", "도우미가 맡은 작업을 마치기 전에 멈췄어요.")))
        val label = if (handedOff) observations.targetLabel else null
        return if (label == null) result else result.copy(report = result.report + "\nLast helper control label: " + JsonPrimitive(label))
    }

    /** The text of an item that can carry a screen tree (a tool result or the first observation). */
    private fun screenText(item: InputItem): String? = when (item) {
        is InputItem.FunctionOutput -> item.output
        is InputItem.UserText -> item.text
        else -> null
    }

    /** [item] with [screen]'s tree replaced by its one-line digest; the result line before it stays. */
    private fun elideScreen(item: InputItem, screen: CompressedScreen): InputItem {
        val text = screenText(item) ?: return item
        val tree = OutsideText.unmark(screen.text)
        if (tree.isEmpty() || !text.endsWith(tree)) return item
        val cut = text.dropLast(tree.length) + OutsideText.unmark(ScreenJournal.digest(screen))
        return when (item) {
            is InputItem.FunctionOutput -> item.copy(output = cut)
            is InputItem.UserText -> item.copy(text = cut)
            else -> item
        }
    }

    /** Characters of text in [input] (images not counted), for the timing log. */
    private fun textSize(input: List<InputItem>): Int = input.sumOf {
        when (it) {
            is InputItem.UserText -> it.text.length
            is InputItem.AssistantText -> it.text.length
            is InputItem.DeveloperText -> it.text.length
            is InputItem.FunctionCall -> it.argumentsJson.length
            is InputItem.FunctionOutput -> it.output.length
            is InputItem.UserImage -> 0
            is InputItem.Reasoning -> 0
        }
    }

    /**
     * Calls the model while forwarding its text deltas as [AgentEvent.TextDelta]. The callback may run on another
     * thread and cannot emit, so deltas (and [AgentEvent.Searching]) go through a channel that this coroutine
     * drains; all of a turn's deltas are emitted before the turn is returned. A retry after deltas were sent
     * emits [AgentEvent.TextReset], in order.
     */
    /**
     * One model call, streaming its text and searches as events. With [watch], the live screen is compared with the
     * one the model was sent for [ScreenWatch.windowMs]; if it changes within that time, the call is cancelled and this
     * returns null (the caller shows the new screen and asks again).
     */
    private suspend fun FlowCollector<AgentEvent>.streamTurn(input: List<InputItem>, watch: ScreenWatch?): ModelTurn? = coroutineScope {
        val events = Channel<AgentEvent>(Channel.UNLIMITED)
        val streamed = AtomicBoolean(false)
        val changed = AtomicBoolean(false)
        val steered = AtomicBoolean(false)
        val watching = AtomicBoolean(watch != null)
        val turn = async {
            try {
                callModel(
                    input,
                    onTextDelta = {
                        streamed.set(true)
                        events.trySend(AgentEvent.TextDelta(it))
                    },
                    onSearch = {
                        // Search results are text the user did not write (see ToolExecutor.markThirdParty).
                        executor.markThirdParty()
                        streamed.set(true)
                        events.trySend(AgentEvent.Searching(it))
                    },
                    onRetry = { if (streamed.getAndSet(false)) events.trySend(AgentEvent.TextReset) },
                )
            } finally {
                events.close()
            }
        }
        // The live text's hash last found to match the shown screen apart from digits (a ticking clock).
        var same = watch?.hash
        /** Whether the live screen differs from the one shown, digits aside; null when it cannot be read. */
        suspend fun differs(w: ScreenWatch): Boolean? {
            val live = executor.liveScreenHash() ?: return null
            if (live == w.hash || live == same) return false
            val print = w.print ?: return true
            if (executor.liveFingerprint() != print) return true
            same = live
            return false
        }
        val watcher = watch?.let { w ->
            launch {
                withTimeoutOrNull(w.windowMs) {
                    while (true) {
                        delay(Speculation.POLL_MS)
                        val d = differs(w) ?: break
                        if (d) {
                            changed.set(true)
                            turn.cancel()
                            break
                        }
                    }
                }
                watching.set(false)
            }
        }
        // The user's new instruction drops this call: what it would decide was chosen for the old instruction.
        val steerWatch = launch {
            steering.awaitPending()
            steered.set(true)
            turn.cancel()
        }
        for (event in events) emit(event)
        val result = try {
            turn.await()
        } catch (e: CancellationException) {
            // Only the watchers' own cancels are absorbed; a Stop that lands at the same moment still stops the run.
            if (!(changed.get() || steered.get()) || !isActive) throw e
            null
        } finally {
            watcher?.cancel()
            steerWatch.cancel()
        }
        // Dropped for a new instruction (a finished call is kept: its steps are then not run, see the step loop).
        if (result == null && steered.get() && !changed.get()) {
            if (streamed.get()) emit(AgentEvent.TextReset)
            throw SteeredAway()
        }
        // Still inside the window: one last look before acting on what the model decided.
        if (result != null && watch != null && watching.get()) {
            if (differs(watch) == true) changed.set(true)
        }
        if (changed.get()) {
            if (streamed.get()) emit(AgentEvent.TextReset)
            null
        } else {
            result
        }
    }


    private suspend fun callModel(
        input: List<InputItem>,
        onTextDelta: (String) -> Unit,
        onSearch: (WebSearchCall) -> Unit,
        onRetry: () -> Unit,
    ): ModelTurn = try {
        ModelRetry.call(onRetry, random) { model.next(instructions, input, tools, onTextDelta, onSearch) }
    } catch (e: ModelException) {
        val status = e.status
        when {
            status == 401 || status == 403 -> throw Fail(e.message ?: tr("Authentication failed", "인증에 실패했어요"))
            ModelRetry.contextOverflow(e) -> throw Overflow(e)
            else -> throw Fail(ModelRetry.message(e), e.code)
        }
    }

    /** The input no longer fits the model's window; the loop compacts it and tries once more. */
    private class Overflow(val error: ModelException) : Exception(error.message)

    /** Adds the tip note for [screen]'s app the first time the run sees that app. */
    private suspend fun addTips(input: MutableList<InputItem>, screen: CompressedScreen?, tipped: MutableSet<String>) {
        val lookup = appTips ?: return
        val pkg = screen?.packageName ?: return
        if (pkg in NO_TIP_PACKAGES || !tipped.add(pkg)) return
        val note = try {
            lookup(pkg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return
        input += InputItem.UserText(note)
    }

    /** Replaces the image parts of user messages with one "[photo]" mark each, keeping the text. */
    private fun dropAttachedImages(input: MutableList<InputItem>) {
        for (i in input.indices) {
            val item = input[i]
            if (item is InputItem.UserText && item.images.isNotEmpty()) {
                val marks = List(item.images.size) { PHOTO_MARK }.joinToString(" ")
                input[i] = InputItem.UserText(if (item.text.isEmpty()) marks else "$marks ${item.text}")
            }
        }
    }

    /** The picture a reply is about to show, for the model to see before the user does; see [showProof]. */
    private var proof: ByteArray? = null
    private var proofs = 0
    private var undoneAt = -1
    private var undoneTimes = 0

    /**
     * The reply says its result can be seen, on a screen the model has no picture of: it looks first. Returns what the
     * picture shows as a number (see [ToolExecutor.look]), null when there is none or it looked often enough.
     */
    private suspend fun showProof(): Int? {
        if (proofs >= MAX_PROOFS) return null
        proof = executor.reviewShot() ?: return null
        proofs++
        return executor.look(proof)
    }

    /** That the last thing it did came to nothing, said once for each such step; null when it worked. */
    private fun undoneNow(trail: List<String>): String? {
        val last = trail.lastOrNull()?.takeIf { it.startsWith(NO_MARK) || it.startsWith(UNDONE) } ?: return null
        if (undoneAt == trail.size || undoneTimes >= MAX_UNDONE) return null
        undoneAt = trail.size
        undoneTimes++
        return "Your last step did nothing ($last). Whatever it was for is still open: do it another way, or tell the user it is not done."
    }

    private fun addShot(input: MutableList<InputItem>, shot: ByteArray?) {
        (shot ?: proof)?.let { addImage(input, it) }
        proof = null
    }

    private fun addImage(input: MutableList<InputItem>, bytes: ByteArray) = addImages(input, listOf(bytes))

    /** Like [addImage] for a scan's pictures: all of them stay together until the next picture replaces them. */
    private fun addImages(input: MutableList<InputItem>, shots: List<ByteArray>) {
        for (i in input.indices) {
            if (input[i] is InputItem.UserImage) input[i] = InputItem.UserText(OMITTED_SCREENSHOT)
        }
        for (bytes in shots) input += InputItem.UserImage(Base64.getEncoder().encodeToString(bytes), "image/jpeg")
    }

    /**
     * How an action is kept in an app tip. Typed text never is: type_text becomes "입력" plus the field's hint or
     * name, and a field that looks like a code or secret (OTP, PIN, 인증번호, ...) is left out. A link keeps only
     * its scheme and host. Null = leave the step out.
     */
    private fun tipStep(call: InputItem.FunctionCall, screen: CompressedScreen?, description: String): String? {
        val args = try {
            Json.parseToJsonElement(call.argumentsJson) as? JsonObject
        } catch (e: Exception) {
            null
        }
        return when (call.name) {
            "type_text" -> {
                val node = (args?.get("index") as? JsonPrimitive)?.intOrNull?.let { screen?.elements?.get(it) }
                val hay = listOfNotNull(node?.hint, node?.contentDescription, node?.viewId).joinToString(" ")
                if (node?.password == true || SECRET_FIELD.containsMatchIn(hay)) return null
                val label = listOfNotNull(node?.hint, node?.contentDescription).firstOrNull { it.isNotBlank() }
                    ?: node?.viewId?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                if (label != null) "Type: ${label.trim().take(30)}" else "Type"
            }
            "open_uri" -> {
                val uri = (args?.get("uri") as? JsonPrimitive)?.content.orEmpty()
                val head = Regex("^[A-Za-z][A-Za-z0-9+.-]*:(//[^/?#]*)?").find(uri)?.value
                if (head != null) "Open link: $head" else "Open link"
            }
            // A batch may type; keep only that it was one.
            "batch" -> VERBS["batch"]?.first
            else -> description
        }
    }

    /** The optional label is presentation text. The URI goes to the device even if its label is unusable. */
    private fun openLinkLabel(args: JsonObject?): String? {
        val label = (args?.get("label") as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: return null
        if (label.codePointCount(0, label.length) > MAX_LINK_LABEL_LENGTH || !label.codePoints().anyMatch(Character::isLetter)) return null
        if (label.any { it.isISOControl() || it == '\u2028' || it == '\u2029' }) return null
        val uri = (args["uri"] as? JsonPrimitive)?.content?.trim()
        if (!uri.isNullOrEmpty() && label.contains(uri, ignoreCase = true)) return null
        return label.takeUnless { LINK_IN_LABEL.containsMatchIn(it) }
    }

    /** Web links identify a host. App links may instead put a command or a recipient in their authority. */
    private fun openLinkHost(raw: String): String? {
        val uri = try {
            URI(raw)
        } catch (_: URISyntaxException) {
            // URI rejects spaces and "|", which browsers accept in web links.
            return raw.toHttpUrlOrNull()?.host
        }
        if (uri.rawAuthority == null) return null
        return when (uri.scheme?.lowercase()) {
            "http", "https" -> raw.toHttpUrlOrNull()?.host
            null, "tel", "sms", "smsto", "mms", "mmsto", "mailto", "sip", "sips", "geo", "file", "content" -> null
            else -> uri.host?.lowercase()?.takeIf { '.' in it && it.any(Char::isLetter) }
        }
    }

    /**
     * The step in its short form ("Tap: Display"), for the journal, the loop checks and the tips; what people read is
     * [StepWords]. [chatLabel] false names a link by its URI, as the model wrote it, instead of by the row's label and host.
     */
    private fun describe(
        call: InputItem.FunctionCall, current: CompressedScreen?, korean: Boolean = Lang.korean, chatLabel: Boolean = true,
    ): String {
        val verb = VERBS[call.name]?.let { if (korean) it.second else it.first } ?: call.name
        val args = try {
            Json.parseToJsonElement(call.argumentsJson) as? JsonObject
        } catch (e: Exception) {
            null
        }
        if (call.name == "open_uri" && chatLabel) {
            val label = openLinkLabel(args) ?: verb
            val uri = (args?.get("uri") as? JsonPrimitive)?.content.orEmpty()
            return openLinkHost(uri)?.let { "$label · $it" } ?: label
        }
        if (call.name == "set_volume") return ControlsModule.volumeLabel(args, korean)
        val target = args?.let { a ->
            (a["index"] as? JsonPrimitive)?.intOrNull?.let { current?.labels?.get(it) }
                ?: TARGET_KEYS.firstNotNullOfOrNull { k -> (a[k] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } }
        }
        return if (target != null) "$verb: ${target.removePrefix("/storage/emulated/0/")}" else verb
    }

    private companion object {
        private val LINK_IN_LABEL = Regex("""(?i)(?:^[a-z][a-z\d+.-]*:\S*$|\b[a-z][a-z\d+.-]*://|\bandroid\.settings\.)""")

        const val ONE_ACTION = "NOT RUN: one phone action per turn (update_plan and data tools may go along with it). Call it again if it is still needed on the screen above."
        const val AFTER_FINISH = "NOT RUN: the user sent a new instruction before the task finished."
        const val STEERED_NOT_RUN = "NOT RUN: the user sent a new instruction before this step ran."
        const val NOT_FINISHED = "NOT FINISHED: the user sent a new instruction (below) while you were finishing. Follow it, then finish again."
        const val HELPER_DOWN = "ERROR: the helper is unavailable for the rest of this task; do this yourself."

        /**
         * Calls that act on the phone or end the turn's work: only the first of them in a turn runs, since the
         * others were chosen on a screen it may change (or after a question not yet answered).
         */
        private val SINGLE: Set<String> = ToolExecutor.DEVICE_TOOLS + setOf("delegate", "ask_user", "hand_to_user", "finish")

        /**
         * The calls of a turn that run: every update_plan and data tool (in order), and the first call that acts on
         * the phone or ends the task ([SINGLE]).
         */
        fun runnable(calls: List<InputItem.FunctionCall>): List<InputItem.FunctionCall> {
            val action = calls.firstOrNull { it.name in SINGLE }
            return calls.filter { it.name !in SINGLE || it === action }
        }

        /** Default [inputBudgetChars]. */
        const val INPUT_BUDGET_CHARS = 300_000

        /** A trim goes down to this share of the budget, so the next one is many steps away. */
        const val TRIM_TARGET = 0.6

        /** Steps kept whole by a trim (halved while the input is still too big), and the least kept. */
        const val KEEP_STEPS = 12
        const val MIN_KEEP_STEPS = 2

        /** How much of an older tool result a trim keeps. */
        const val TRIM_HEAD_CHARS = 400
        const val TRIMMED = "\n[…trimmed]"

        /** Starts the note sent when the screen changed while the model was deciding (see [Speculation]). */
        const val SCREEN_CHANGED = "# Screen changed while you were deciding (act on this one)\n"

        /**
         * The review of the reply reads the actions, not their results: one that was refused, or left nothing on a
         * canvas, has to show in them, or a drawing that is not there passes for done.
         */
        fun markOutcome(trail: MutableList<String>, output: String) {
            if (trail.isEmpty()) return
            val first = output.lineSequence().first()
            if (ToolExecutor.NO_LINE in first) trail[trail.lastIndex] = NO_MARK + trail.last()
            else if (NOT_DONE.any { first.startsWith(it) } || BATCH_STOP.find(first)?.groupValues?.get(1) == "1") trail[trail.lastIndex] = UNDONE + trail.last()
            else if (output.lineSequence().takeWhile { it.isNotBlank() }.any { BATCH_STOP.containsMatchIn(it) }) trail[trail.lastIndex] = HALF_DONE + trail.last()
        }

        const val NO_MARK = "Left no mark: "
        const val UNDONE = "Not done: "
        const val HALF_DONE = "Stopped partway: "

        /** The line of a batch's result for the step it ended at. */
        private val BATCH_STOP = Regex("^(\\d+)\\. \\w+: (?:ERROR|STOPPED|CANCELLED)")
        const val MAX_UNDONE = 2

        /** How often a run is shown the picture its reply would show. */
        const val MAX_PROOFS = 2
        const val PROOF_NOTE = "The picture is the screen now, as the user would see it under your reply. If it shows what the reply says, " +
            "finish again; if not, go on, or tell the user what is really there."

        val QUIET_TOOLS = setOf("finish", "show_card", "remember", "forget", "delegate", PlanModule.NAME, StepNoteModule.NAME)

        /** Tools that only record (the plan, the note on the last step): they still run after a new instruction. */
        val RECORD_ONLY = setOf(PlanModule.NAME, StepNoteModule.NAME)

        /** Actions that make up an app tip: the ones that change the screen. */
        val TIP_ACTIONS = setOf("tap", "long_press", "type_text", "scroll", "swipe", "pinch", "rotate", "two_finger_swipe", "touch_path", "press_key", "open_app", "open_uri", "batch")

        /**
         * Steps the loop check covers: single phone actions. A batch's description says too little to tell two
         * batches apart, and waiting or reading the screen again may rightly repeat.
         */
        val LOOP_GUARDED = TIP_ACTIONS - "batch"

        const val CYCLE_NOTE = "# You are going round in circles\nYou have now repeated the same steps twice and the " +
            "task is no closer. Do not repeat them again. Either call ask_user with a short question and 2 to 4 options " +
            "that would unblock you (for example where the file is, or which one they mean), take a genuinely different " +
            "route, or finish and say plainly what you could not do and why."
        const val CYCLE_REFUSAL = "NOT RUN: going round in circles (the same steps a third time). Stop repeating. " +
            "Call ask_user with a short question and 2 to 4 options that would unblock you, or finish and say plainly " +
            "what you could not do and why (never claim it is done)."

        /** How many saved routes are listed at the start of a run. */
        const val ROUTES_OFFERED = 3

        /** Actions that work inside an app, as opposed to only opening one. */
        val WORK_TOOLS = TIP_ACTIONS - setOf("open_app", "open_uri") + "delegate" + RouteReplay.TOOL

        /** Fields whose input must never be kept, even as a label. */
        val SECRET_FIELD = Regex("(?i)(?<![a-z])(otp|pin|passcode|password|passwd|cvc|cvv|code)(?![a-z])|인증|비밀번호|보안|코드")

        /** Never tipped: this app and the system UI. */
        val NO_TIP_PACKAGES = setOf(BuildConfig.APPLICATION_ID, "com.android.systemui")
        const val STEERING_PREFIX = "User instruction: "
        const val OMITTED_SCREENSHOT = "[earlier screenshot omitted]"
        /** The pilot hands back to the main model after this many steps in a row, so its work is looked over. */
        const val PILOT_STREAK = 3
        const val PILOT_NOTE = "[pilot] The fast pilot took this step for you: "
        /** Failed pilot requests in a row (rate limits, network, server errors) after which it rests for the run. */
        const val PILOT_MAX_FAULTS = 3
        /** Steps that move the screen on; after one of them, with nothing else new, the pilot may take the next. */
        val PILOT_SCREEN_ACTIONS = TIP_ACTIONS + "wait"
        /** Calls a turn may make alongside such a step that still leave the pilot nothing it cannot see. */
        val PILOT_AFTER = PILOT_SCREEN_ACTIONS - "touch_path" + setOf("get_screen", "screenshot", PlanModule.NAME, StepNoteModule.NAME)
        /** Calls that do nothing on the phone or for the user: a run with only these has not acted on the request. */
        val IDLE_TOOLS = setOf("finish", PlanModule.NAME, StepNoteModule.NAME)
        /** Outputs of a step that did not do what was asked: the main model reads why and moves next. */
        const val NO_CHANGE = "(no visible change)"

        /** In place of [ToolExecutor.SEE_PICTURE] when the picture is the same as before the step, too. */
        const val NOTHING_THERE = "$NO_CHANGE The picture is the same too"
        val NOT_DONE = listOf("ERROR", "CANCELLED", "NOT RUN", "STOPPED")
        const val FINISH_CHECK_MIN_STEPS = 3

        /** Step checks in a row that must find the run stuck, and the actions it must have taken, before it is told. */
        const val STUCK_ROUNDS = 2
        const val STUCK_MIN_ACTIONS = 6

        /** A tap whose read caught no app in front (mid-switch) is read again after this long (see PageGuard). */
        const val MID_SWITCH_READ_MS = 400L
        /** Words that put a condition on the request: when, how often, from when. */
        val CONDITION = Regex(
            "\\b(at night|tonight|every (day|morning|night|evening|week)|daily|weekly|from now on|always|whenever|" +
                "schedule|in the morning|in the evening|after \\d|before \\d|until)\\b",
            RegexOption.IGNORE_CASE,
        )
        /** Words that mean the request is something to do on the phone, not a question to answer from memory. */
        val PHONE_ACTION = Regex(
            "\\b(open|launch|go to|scroll|swipe|tap|click|like|comment|follow|play|watch|search|find|book|order|" +
                "turn (on|off)|set|send|post|share|check|install|instagram|youtube|whatsapp|settings|reels?)\\b",
            RegexOption.IGNORE_CASE,
        )
        const val IDLE_FINISH_CHECK = "Not finished: you have not done anything on the phone yet, and the user asked " +
            "you to do something there. Read their request again (it may be spoken and misheard: 'rules' can be " +
            "'reels'), work out what they want, and start doing it on the phone now, step by step. Do not answer " +
            "with something unrelated."
        const val FINISH_CHECK = "Not finished yet. Before you finish, go through the user's request part by part: for each " +
            "part, did you actually do it or see its answer on the phone in this run, with every detail it asked for (ratings, prices, names, times, titles)? Conditions count as parts: 'at night', 'every morning' or 'from now on' means a schedule or automation is set, not just switched on now. If any part is still open, do it now " +
            "(open the next app, search, read). Only report what you saw on the screen: never fill in names, numbers or " +
            "ratings from memory. Also ask yourself what this person wanted in the end, even if they did not spell it out: " +
            "does your answer hand them that (a clear recommendation or result, backed by what you found)? " +
            "When every part is really done, finish again."
        const val PHOTO_MARK = HistoryBuilder.PHOTO_MARK
        val TARGET_KEYS = listOf("package", "name", "uri", "key", "text", "path", "to_dir", "from")
        /** English and Korean verb for each tool; the Korean one is also what app tips store. */
        /** Tool calls and results in logcat (tag PU_TRACE), for debugging runs; debug builds only. */
        private val TRACE: java.util.logging.Logger = java.util.logging.Logger.getLogger("PU_TRACE")

        val VERBS: Map<String, Pair<String, String>> = mapOf(
            "tap" to ("Tap" to "탭"), "long_press" to ("Long press" to "길게 누르기"), "type_text" to ("Type" to "입력"),
            "scroll" to ("Scroll" to "스크롤"), "swipe" to ("Swipe" to "스와이프"), "pinch" to ("Zoom" to "확대/축소"),
            "rotate" to ("Rotate" to "회전"), "two_finger_swipe" to ("Two-finger swipe" to "두 손가락 스와이프"), "press_key" to ("Key" to "키"),
            "touch_path" to ("Draw" to "그리기"), "open_app" to ("Open app" to "앱 열기"), "open_uri" to ("Open link" to "링크 열기"),
            "list_apps" to ("App list" to "앱 목록"), "screenshot" to ("Screenshot" to "스크린샷"), "wait" to ("Wait" to "대기"),
            "batch" to ("Action sequence" to "연속 동작"), "ask_user" to ("Question" to "질문"),
            "hand_to_user" to ("Hand over to you" to "사용자에게 넘김"), "finish" to ("Done" to "완료"),
            "remember" to ("Remember" to "기억"), "forget" to ("Forget" to "기억 지우기"), "recall" to ("Recall" to "기억 찾기"),
            "search_conversations" to ("Search past chats" to "지난 대화 찾기"),
            "get_location" to ("Check my location" to "내 위치 확인"), "geocode" to ("Find place" to "장소 찾기"),
            "open_route" to ("Open directions" to "길찾기 열기"), "remind_at" to ("Schedule reminder" to "알림 예약"),
            "make_routine" to ("Create routine" to "루틴 만들기"),
            "list_dir" to ("Look in folder" to "폴더 보기"), "search_files" to ("Find files" to "파일 찾기"),
            "file_info" to ("File details" to "파일 정보"), "mkdir" to ("Make folder" to "폴더 만들기"),
            "move_file" to ("Move file" to "파일 옮기기"), "move_files" to ("Move files" to "파일 여러 개 옮기기"),
            "copy_file" to ("Copy file" to "파일 복사"), "rename_file" to ("Rename file" to "이름 바꾸기"),
            "trash_files" to ("Move to trash" to "휴지통으로 옮기기"),
            RouteReplay.TOOL to ("Saved route" to "저장된 경로"),
        )
    }
}
