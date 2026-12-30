package com.phoneuse.agent

import com.phoneuse.i18n.tr
import com.phoneuse.cards.CardSpec
import com.phoneuse.chat.ForgottenMemory
import com.phoneuse.chat.MemoryRef
import com.phoneuse.chat.PlanRevision
import com.phoneuse.files.FileTools
import com.phoneuse.model.InputItem
import com.phoneuse.model.ToolSpec
import com.phoneuse.phone.ContactAdder
import com.phoneuse.phone.SmsTool
import com.phoneuse.risk.RiskCategory
import com.phoneuse.risk.RiskGuard
import com.phoneuse.risk.RiskMatch
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.TreeCompressor
import com.phoneuse.screen.UiNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.hypot

data class ToolResult(
    val output: String,
    val screen: CompressedScreen?,
    val screenshot: ByteArray?,
    val finishedSummary: String?,
    /** True when the tool acted on or read the phone screen (not a file, ask_user, finish or list_apps call). */
    val deviceTool: Boolean = false,
    /** A valid card from show_card, to be shown with this run's reply. */
    val card: CardSpec? = null,
    /** finish's stay_in_app: the result is the other app on screen, so the run does not return to the chat. */
    val stayInApp: Boolean = false,
    /** finish's success (default true); false when the model reported the task could not be done. */
    val finishedOk: Boolean = true,
    /** finish's follow_up: one short question for the user about what is left to answer, decide or do. */
    val followUp: String? = null,
    /** finish's point: the element number on the current screen the reply is about (see [FinishPoint]). */
    val pointElement: Int? = null,
    /** finish's box: [ymin, xmin, ymax, xmax] in 0..1000 of the screenshot, for a thing with no element number. */
    val pointBox: List<Double>? = null,
    /** finish's picture: what of the screen the reply shows. */
    val picture: ResultPicture = ResultPicture.NONE,
    /** A scan's pictures, in order (part 1, then the strip each later part added); shown together, after [screenshot]. */
    val extraShots: List<ByteArray> = emptyList(),
    /** A memory remember saved; the reply shows "기억했어요 · <text> [취소]" for it. */
    val remembered: MemoryRef? = null,
    /** A memory forget removed; the reply shows "잊었어요 · <text> [되돌리기]" for it. */
    val forgotten: ForgottenMemory? = null,
    val fact: ActionFact = ActionFact.Unknown,
    val plan: PlanRevision? = null,
)

/** Malformed or missing arguments; reported as "ERROR: invalid arguments: ...". */

/** A step that could not be carried out; reported as "ERROR: ...". */
private class StepFail(message: String, val fact: ActionFact = ActionFact.Failed) : Exception(message)

/** A downstream progress collector failed. Carry its exception through the device-error handlers, then rethrow it. */
private class ProgressDeliveryFailed(val original: Exception) : CancellationException()

/** Preserve a dispatched action across a failed readback, and propagate a failure delivering its progress. */
internal suspend fun withActionFacts(
    onFact: suspend (ActionFact) -> Unit,
    run: suspend (suspend (ActionFact) -> Unit) -> ToolResult,
): ToolResult {
    var lastFact: ActionFact? = null
    val result = try {
        run { fact ->
            if (fact === ActionFact.Interrupted && lastFact != null) return@run
            lastFact = fact
            try {
                onFact(fact)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw ProgressDeliveryFailed(e)
            }
        }
    } catch (e: ProgressDeliveryFailed) {
        throw e.original
    }
    return when (result.fact) {
        ActionFact.Failed, ActionFact.Interrupted -> lastFact?.let { result.copy(fact = it) } ?: result
        else -> result
    }
}

/** The element the model chose is no longer on the live screen [fresh]; nothing was done. */
private class StaleTarget(val fresh: CompressedScreen, val fact: ActionFact = ActionFact.TargetChanged) : Exception("screen changed")
private class WithheldScreen(val screen: CompressedScreen) : Exception("screen capture failed")
/** type_text tapped a search button for its field, and no single search field opened: [fresh] is the screen now. */
private class SearchOpenedNoField(val fresh: CompressedScreen) : Exception("no search field opened")

/**
 * [trustUserAuthorized] false: a run started from a card button, whose text the user did not write, so nothing in it
 * counts as asked for by the user.
 */
class ToolExecutor(
    private val device: DeviceController,
    private val gate: UserGate,
    files: FileTools? = null,
    private val trustUserAuthorized: Boolean = true,
    memory: MemoryAccess? = null,
    phone: PhoneAccess? = null,
    /** Tools of connected MCP servers and Google for this run (see [ConnectorTools]); null = none. */
    private val connectors: ConnectorTools? = null,
    /** Notification and text-message tools (see [MessagingAccess]); null = none. */
    messaging: MessagingAccess? = null,
    /** make_routine; null leaves it out. */
    routines: RoutineAccess? = null,
    /**
     * Settings "Confirmations" (see [ConfirmPolicy]): which cards show. MONEY and SECURITY always ask; AUTO asks once
     * for every message and skips a delete the user's own words cover and every CHANGE, STRICT asks for all,
     * FULL_ACCESS only for MONEY and SECURITY. A routine runs STRICT, where only its own saved message ([fixedSend])
     * skips the card.
     */
    private val confirmMode: ConfirmMode = ConfirmMode.AUTO,
    /** Settings "모델에 보내는 화면 내용: 글자만": false keeps screenshots out of the run (the screen tree still goes). */
    private val screenshots: Boolean = true,
    /** "Smart": a screenshot goes with a screen only when its element list says too little to act on. */
    private val autoShots: Boolean = false,
    /**
     * An earlier run of this conversation read third-party text (ChatRepository.thirdPartySeen): its
     * history may carry that text, so remember only guesses, user_authorized is ignored and a typed confirmed write
     * is refused. The card's own button still saves.
     */
    private val historyTainted: Boolean = false,
    /** A routine run's saved message: user_authorized skips SEND for exactly it, and for nothing else (see [FixedSend]). */
    val fixedSend: FixedSend? = null,
    /** The app context, for modules that read the phone themselves (see [ToolDeps.context]); null in unit tests. */
    appContext: android.content.Context? = null,
    /** Settings "AI 안전 검사": the acting model's inline risk declaration counts (see [RiskJudge]); false = keywords only. */
    private val inlineRisk: Boolean = false,
    /**
     * The free decision model's answer to "what does this step do?" ([RiskQuestion]): asked only for a step the
     * keywords are unsure of that no model labelled (see [classifyIfUnsure]); null = never asked, keywords decide.
     */
    private val riskClassifier: (suspend (step: String, screenText: String) -> RiskJudge.Judgment?)? = null,
    /** Builds the run's tool modules; tests may add one (see [ToolRegistry] for adding a module for real). */
    registry: (ToolDeps) -> List<ToolModule> = ToolRegistry::modules,
) {
    /**
     * The tool modules' gate: a card shows only when [ConfirmPolicy] asks for it in [confirmMode]. A module checks
     * first whether the user's own words asked for exactly this (see [covers]). Screen steps decide in
     * [confirmationFor] and ask [gate] directly.
     */
    private val confirming: UserGate = ConfirmPolicyGate(gate) { confirmMode }

    /**
     * Whether [confirmMode] lets an action of [category] that the user's own words asked for go without a card: the
     * modules' "the user asked for exactly this" checks count only then (never in STRICT). [noMessage]: a phone call.
     */
    private fun covers(category: RiskCategory, noMessage: Boolean = false): Boolean =
        !ConfirmPolicy.asks(category, confirmMode, ConfirmFacts(userAsked = true, noMessage = noMessage))

    /** Third-party text entered this run itself (history aside). */
    @Volatile private var runThirdParty = false

    /** True once text the user did not write entered the run, here or in an earlier run (see [markThirdParty]). */
    val thirdPartySeen: Boolean get() = historyTainted || runThirdParty

    /**
     * Records that text the user did not write entered the run (e.g. a hosted web search, reported by the loop);
     * from then on remember only stores guesses. Tool outputs and screens mark it by themselves.
     */
    fun markThirdParty() {
        runThirdParty = true
    }

    /** What the user wrote in this run (the message and any instruction sent while it works), normalized. */
    private val userWords = StringBuilder()

    /** True when a wait should end early: the user gave a new instruction (set by the run). */
    @Volatile var waitInterrupted: () -> Boolean = { false }

    /** Records [text] as the user's own words for this run: what they asked to delete, call or set is read from them. */
    fun userSaid(text: String) {
        userWords.append(' ').append(norm(text))
    }

    /**
     * Whether the user's own words in this run ask for a deletion (a delete verb in [userWords]). Deterministic: what
     * the run read on screens never counts. Never in a routine or card-started run, and never for the helper.
     */
    fun userAskedDelete(): Boolean {
        if (!trustUserAuthorized || helperCall || fixedSend != null) return false
        val words = userWords.toString()
        return DELETE_VERBS_CJK.any { it in words } || DELETE_VERBS_EN.containsMatchIn(words)
    }

    /**
     * Whether the user's own words in this run ask to call this recipient: a call word, and either [number] as a
     * number of its own or one of [names] as a word of its own ([saysNumber], [saysName]). Asking about a phone
     * number or the call log, or not to call, is not asking to call. Deterministic like [userAskedDelete].
     */
    fun userAskedCall(names: List<String>, number: String): Boolean {
        if (!trustUserAuthorized || helperCall || fixedSend != null) return false
        var words = userWords.toString()
        NOT_A_CALL.forEach { words = words.replace(it, " ") }
        words = NOT_A_CALL_EN.replace(words, " ")
        if (CALL_WORDS_CJK.none { it in words } && !CALL_WORDS_EN.containsMatchIn(words)) return false
        return saysNumber(words, number) || names.any { saysName(words, it) }
    }

    /**
     * Whether the user's own words in this run ask for a new alarm; asking to stop, remove or look at one does not
     * count. The time and the label are the model's, so this holds only while the run has read nothing third-party
     * that could have chosen them. Deterministic like [userAskedDelete].
     */
    fun userAskedAlarm(): Boolean {
        if (!trustUserAuthorized || helperCall || fixedSend != null || runThirdParty) return false
        val words = NOT_AN_ALARM.fold(userWords.toString()) { left, phrase -> phrase.replace(left, " ") }
        return ALARM_WORDS_CJK.any { it in words } || ALARM_WORDS_EN.containsMatchIn(words)
    }

    /** Whether the user's own words in this run ask to start a timer; as [userAskedAlarm]. */
    fun userAskedTimer(): Boolean {
        if (!trustUserAuthorized || helperCall || fixedSend != null || runThirdParty) return false
        val words = NOT_A_TIMER.fold(userWords.toString()) { left, phrase -> phrase.replace(left, " ") }
        return TIMER_WORDS_CJK.any { it in words } || TIMER_WORDS_EN.containsMatchIn(words)
    }

    /**
     * Whether the user's own words in this run give this contact: [number] (6+ digits) as a number of its own, the
     * [name], and the [email] when there is one. A name or an address the model chose still gets the card.
     */
    fun userGaveContact(name: String, number: String, email: String?): Boolean {
        if (!trustUserAuthorized || helperCall || fixedSend != null) return false
        val words = userWords.toString()
        return number.count(Char::isDigit) >= 6 && saysNumber(words, number) && saysName(words, name) &&
            (email == null || norm(email).let { it.isNotEmpty() && it in words })
    }

    /**
     * What the code knows of a screen DELETE (the AUTO mode lets it go without a card only when the user asked for it
     * and it is neither permanent nor bulk; see [ConfirmPolicy]). Asked for: the user's words ask for a deletion
     * ([userAskedDelete]) and the acting model declares this one is what they named. Permanent: the model says it
     * cannot be undone, or a permanent or bulk word ([RiskGuard.irreversible]) is on the control or its dialog. Bulk:
     * the model says it takes more than the user named, or the user asked to delete everything. No declaration (off,
     * a decision-model step, a replay) is read the cautious way. A two-finger gesture never counts as asked for.
     */
    private fun deleteFacts(tool: String, a: Assessment, packageName: String?): ConfirmFacts {
        val j = a.judgment?.takeIf { it.category == RiskCategory.DELETE && tool !in TWO_FINGER_TOOLS }
            ?: return ConfirmFacts(permanent = true, bulk = true)
        return ConfirmFacts(
            userAsked = j.requested && userAskedDelete(),
            permanent = j.irreversible || RiskGuard.irreversible(a.label, a.context, a.name, packageName, j.effect),
            bulk = j.bulk || userAskedBulkDelete(),
        )
    }

    /**
     * What the code knows of a screen SEND: whether it is the routine's saved message, which the user approved ahead of
     * time ([isSavedSend]). Never for a two-finger gesture.
     */
    private fun sendFacts(tool: String, args: JsonObject, screen: CompressedScreen, typedInto: Int?, typed: String?): ConfirmFacts =
        ConfirmFacts(preApproved = tool !in TWO_FINGER_TOOLS && isSavedSend(args, screen, typedInto, typed))

    /**
     * Whether the user's words ask to delete everything or many items ("전부 삭제", "delete all"). Such a request is
     * carried out one item at a time, and each single delete may look requested and not bulk to the model, so it keeps
     * the card on every step.
     */
    private fun userAskedBulkDelete(): Boolean {
        val words = norm(userWords.toString())
        return BULK_WORDS_CJK.any { it in words } || BULK_WORDS_EN.containsMatchIn(words)
    }

    /** True while the delegate helper's call runs: the helper never saw the user's words. */
    private var helperCall = false
    /** The step was chosen by the decision model, which labels no risk: keywords alone decide, as in a replay. */
    private var pilotCall = false

    /** This run's tool modules, from [ToolRegistry] unless a test passes its own list. */
    private val modules: List<ToolModule> = registry(
        ToolDeps(
            device, gate, confirming, files, memory, phone, messaging, routines, connectors,
            runTainted = { runThirdParty }, historyTainted = historyTainted, screen = ScreenModule(), context = appContext,
            // The modules skip a card for what the user asked for only where the mode lets that go (see [covers]).
            userAskedDelete = { userAskedDelete() && covers(RiskCategory.DELETE) },
            userAskedCall = { names, number -> userAskedCall(names, number) && covers(RiskCategory.SEND, noMessage = true) },
            userAskedAlarm = { userAskedAlarm() && covers(RiskCategory.CHANGE) },
            userAskedTimer = { userAskedTimer() && covers(RiskCategory.CHANGE) },
            userGaveContact = { name, number, email -> userGaveContact(name, number, email) && covers(RiskCategory.CHANGE) },
            sawCoordinates = { lat, lng -> sawCoordinates(lat, lng) },
        ),
    )

    /** Tools whose output is the user's own words or data (see [ToolModule.userText]). */
    private val userText: Set<String> = modules.flatMapTo(HashSet()) { it.userText }

    /** Every module's offered tools, in registry order (the model prompt; see ToolSpecsPinTest). */
    val specs: List<ToolSpec> = modules.flatMap { m -> m.offered.let { offered -> m.specs.filter { it.name in offered } } }

    /** [DeviceController.interruptions] when the screen was last read; a newer count makes indices stale. */
    private var seenInterruptions: Int? = null
    // A later re-read can belong to the user who took over the screen, even if it shows the same app.
    private var actionSession: Int? = null

    /** The app the last open_app / open_route opened; its settle is short when that app was already in front. */
    private var launchedPackage: String? = null

    /** Settle and screen-read time of the calls since the loop last reset it (step timing log). */
    val clock = ToolClock()

    /** Decimal numbers this run's tool results and screens showed, newest last (see [sawCoordinates]). */
    private val seenDecimals = ArrayDeque<Double>()

    private fun noteDecimals(text: String) {
        for (m in DECIMAL.findAll(text)) {
            seenDecimals.addLast(m.value.toDoubleOrNull() ?: continue)
            if (seenDecimals.size > MAX_SEEN_DECIMALS) seenDecimals.removeFirst()
        }
    }

    /**
     * Whether a tool result or screen this run showed [lat] and [lng] (each within [COORD_SLACK], about 50 m): from
     * get_location, geocode or a page. A places card's pins nothing showed were made up (see ReplyModule).
     */
    fun sawCoordinates(lat: Double, lng: Double): Boolean =
        seenDecimals.any { kotlin.math.abs(it - lat) <= COORD_SLACK } && seenDecimals.any { kotlin.math.abs(it - lng) <= COORD_SLACK }

    /** Set by a quick settle (see [Speculation]); the loop takes it after each step. */
    private var watch: ScreenWatch? = null

    /** Apps checked this run (see [checkedScreen]): true for a confirmed block, false for a previous success. */
    private val protectedApps = HashMap<String, Boolean>()

    private class ScreenRead(val tree: ScreenSnapshot, val session: Int?) {
        val screen = TreeCompressor.compress(tree)
        var captureSucceeded = false
    }

    private var lastRead: ScreenRead? = null

    /** The pending [ScreenWatch] of the last screen read, if that read ended early; clears it. */
    fun takeWatch(): ScreenWatch? = watch.also { watch = null }

    fun playingOrInCall(): Boolean = device.playingOrInCall()

    /** The live screen's hash (see [DeviceController.screenHash]). */
    suspend fun liveScreenHash(): Int? = device.screenHash()

    /** [picture]: the model asked to see a screenshot as well (get_screen's screenshot), so one is sent if allowed. */
    suspend fun observe(picture: Boolean = false): ToolResult {
        markThirdParty()
        return screenResult("", refresh(), asked = picture).also { noteDecimals(it.output) }
    }

    /**
     * [current] may be null; a tool that needs the screen then observes first. [fromHelper]: the delegate helper
     * made the call; its user_authorized never counts (it did not see what the user wrote).
     */
    suspend fun execute(
        call: InputItem.FunctionCall, current: CompressedScreen?, fromHelper: Boolean = false, fromPilot: Boolean = false,
        onFact: suspend (ActionFact) -> Unit = {},
    ): ToolResult {
        helperCall = fromHelper
        pilotCall = fromPilot
        if (call.name in DEVICE_TOOLS) actionSession = device.interruptions()
        return try {
            val result = withActionFacts(onFact) { record -> executeInner(call, current, record) }
            // Any output but the user's own answer, a memory tool's echo or the user's own contacts and alarms is text the user did not write.
            if (call.name !in userText) markThirdParty()
            noteDecimals(result.output)
            result.copy(deviceTool = call.name in DEVICE_TOOLS)
        } finally {
            helperCall = false
            pilotCall = false
        }
    }

    private suspend fun executeInner(
        call: InputItem.FunctionCall, current: CompressedScreen?, onFact: suspend (ActionFact) -> Unit,
    ): ToolResult =
        try {
            if (current != null && call.name in SCREEN_TOOLS && interruptedSinceRead()) return interrupted(onFact)
            val args = parseArgs(call.argumentsJson)
            if (call.name in TWO_FINGER_TOOLS) checkGestureTarget(args)
            if (current == null && call.name in SCREEN_TOOLS) markThirdParty()
            if (current == null && call.name in SCREEN_TOOLS && namesSpot(call.name, args)) {
                // An element number or point chosen before any screen was seen (a guess, or one remembered from an
                // earlier run) would hit whatever is there now: show the screen instead.
                onFact(ActionFact.ScreenUnavailable)
                return screenResult("STOPPED: $UNSEEN Nothing was done.", refresh()).copy(fact = ActionFact.ScreenUnavailable)
            }
            val screen = current ?: if (call.name in SCREEN_TOOLS) refresh() else null
            // An app that hides its screen from capture is never operated (see PROTECTED); leaving it is still allowed.
            if (screen != null && call.name in SCREEN_TOOLS &&
                (screen.captureBlocked || protectedApps[screen.packageName] == true)
            ) {
                throw WithheldScreen(screen)
            }
            dispatch(call, args, CallContext(screen, onFact))
        } catch (e: ScreenInterruptedException) {
            interrupted(onFact)
        } catch (e: WithheldScreen) {
            withheldResult("STOPPED: nothing was done.\n\n# Screen\n", e.screen)
        } catch (e: StaleTarget) {
            onFact(e.fact)
            screenResult("STOPPED: $STALE Nothing was done.", e.fresh).copy(fact = e.fact)
        } catch (e: SearchOpenedNoField) {
            screenResult("STOPPED: $SEARCH_NO_FIELD", e.fresh).copy(fact = ActionFact.TargetChanged)
        } catch (e: ServiceUnavailableException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: ArgException) {
            error("invalid arguments: ${e.message}")
        } catch (e: StepFail) {
            error(e.message ?: "failed").copy(fact = e.fact)
        } catch (e: Exception) {
            error(e.message ?: e.toString())
        }

    /** Routes the call to the first module that takes it (a module refuses a tool this run does not offer). */
    private suspend fun dispatch(call: InputItem.FunctionCall, args: JsonObject, context: ToolContext): ToolResult {
        val module = modules.firstOrNull { it.handles(call.name) } ?: return error("unknown tool ${call.name}")
        return module.run(call.name, args, context)
    }

    private inner class CallContext(
        override val screen: CompressedScreen?, private val onFact: suspend (ActionFact) -> Unit,
    ) : ToolContext {
        override suspend fun recordFact(fact: ActionFact) = onFact(fact)

        override suspend fun settled(head: String, afterTool: String?, launched: String?): ToolResult {
            if (afterTool != null) launchedPackage = launched
            recordFact(if (afterTool == null) ActionFact.Returned else dispatchedFact(afterTool))
            val result = this@ToolExecutor.settled(head, afterTool)
            return if (afterTool == null) result.copy(fact = ActionFact.Returned)
                else result.copy(fact = dispatchedFact(afterTool, result))
        }
    }

    /**
     * The screen tools. They stay in the executor because they share its screen state: the last read and its
     * interruption count, the element a step acted on, the app last launched and the settle after each step.
     */
    private inner class ScreenModule : ToolModule {
        override val specs: List<ToolSpec> get() = ScreenToolSpecs.all

        override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult {
            val current = context.screen
            if (name == "scroll") {
                val back = runCatching { args.int("back_to_part") }.getOrNull()
                if (back != null) return scanBack(back, context)
                val parts = runCatching { args.int("parts") }.getOrNull() ?: 1
                if (parts > 1) return scan(args, parts, context)
            }
            return when (name) {
                "list_apps" -> listApps(args.str("query"))
                "screenshot" -> screenshotTool()
                "get_screen" -> observe(picture = args.bool("screenshot") == true)
                "batch" -> batch(args, current ?: return error("no screen"), context)
                in BATCH_TOOLS -> {
                    // A list with no text (a shop's product cards) reads the same after a scroll whether it moved or
                    // not: its pixels tell. So does one long text in a small box. Taken only for those two, and only
                    // compared when no text changed.
                    val frameBefore = if (name == "scroll" && screenshots && current != null &&
                        (needsPicture(current) || runCatching { scrolledPart(args, current) }.getOrNull() != null)
                    ) {
                        device.captureFrame()
                    } else {
                        null
                    }
                    try {
                        step(name, args, current, context, frameBefore)
                    } finally {
                        frameBefore?.recycle()
                    }
                }
                // delegate is AgentLoop's (its helper model); it never reaches the executor while offered.
                else -> error("unknown tool $name")
            }
        }
    }

    /** One step of [BATCH_TOOLS] run on its own: the action, the settle, and what the result says changed. */
    private suspend fun step(
        name: String, args: JsonObject, current: CompressedScreen?, context: ToolContext, frameBefore: ScreenFrame?,
    ): ToolResult {
        inkWanted = name == "touch_path"
        try {
            return stepAlone(name, args, current, context, frameBefore)
        } finally {
            inkWanted = false
            inked?.before?.recycle()
            inked = null
        }
    }

    private suspend fun stepAlone(
        name: String, args: JsonObject, current: CompressedScreen?, context: ToolContext, frameBefore: ScreenFrame?,
    ): ToolResult {
        // The settle compares against the live screen the step acted on, when it read one.
        val result = runStep(name, args, current, onPartial = context::recordFact) ?: return cancelled()
        context.recordFact(dispatchedFact(name))
        val clickedAt = clickFallback
        val baseline = actedOn ?: current
        var settled = settled(result, name, baseline)
        val ink = inked?.let { inkHead(it, settled.screen) }
        if (ink != null) {
            settled = settled.copy(output = ink.replace("%s", result) + settled.output.removePrefix(result))
        } else if (unchanged(settled, baseline)) {
            // An app may report a click as done and do nothing: touch the same spot for real, once. A slow
            // app may still answer after the quick settle, so it looks once more before touching.
            if (clickedAt != null) {
                settled = settled(result, baseline = baseline)
                if (unchanged(settled, baseline) && device.tap(clickedAt.first, clickedAt.second)) {
                    settled = settled(result, name, baseline)
                }
            }
            if (unchanged(settled, baseline)) {
                val part = frameBefore != null && baseline != null && scrolledPart(args, baseline) != null
                val head = if (name in BY_EYE && args.int("index") == null && (name == "touch_path" || baseline?.let(::needsPicture) == true)) SEE_PICTURE_HEAD
                else when (frameBefore?.let { listMoved(it, args, baseline) }) {
                    null -> if (frameBefore == null) NO_CHANGE_HEAD else if (part) UNSURE_PART_HEAD else UNSURE_MOVE_HEAD
                    0 -> NO_CHANGE_HEAD
                    else -> if (part) PART_MOVE_HEAD else TEXTLESS_MOVE_HEAD
                }
                settled = settled.copy(output = head.replace("%s", result) + settled.output.removePrefix(result))
            }
        }
        return settled.copy(fact = dispatchedFact(name, settled))
    }

    /**
     * How far the scrolled list's pixels moved since [before] (0: not at all), null when that cannot be told (a
     * sideways scroll, a plain area, a page that changed as it moved, no picture). The list is the one scrolled, else
     * the largest on [screen].
     */
    private suspend fun listMoved(before: ScreenFrame, args: JsonObject, screen: CompressedScreen?): Int? {
        val direction = args.str("direction") ?: "down"
        if (direction != "down" && direction != "up") return null
        val s = screen ?: return null
        val w = s.displayWidth
        val h = s.displayHeight
        if (w <= 0 || h <= 0) return null
        val list = args.int("index")?.let { s.elements[it] }?.takeIf { it.scrollable }
            ?: s.elements.values.filter { it.scrollable && !it.horizontal && !it.covered }
                .maxByOrNull { (it.bounds.right - it.bounds.left).toLong() * (it.bounds.bottom - it.bounds.top) }
        val area = scrolledPart(args, s) ?: (list?.uncovered ?: list?.bounds ?: Bounds(0, 0, w, h)).clippedTo(w, h)
        if (area.isEmpty) return null
        val after = device.captureFrame() ?: return null
        return try {
            if (direction == "down") ScrollMeasure.byRows(before.rows(area), after.rows(area), area.bottom - area.top)
            else ScrollMeasure.byRows(after.rows(area), before.rows(area), area.bottom - area.top)
        } finally {
            after.recycle()
        }
    }

    /** The part of [screen] a scroll with [args] moves, when that is less than half of it (a widget, a box in a page). */
    private fun scrolledPart(args: JsonObject, screen: CompressedScreen): Bounds? {
        val direction = args.str("direction") ?: "down"
        val index = args.int("index")
        val x = args.int("x")
        val y = args.int("y")
        val box = when {
            index != null -> screen.elements[index]?.takeIf { it.scrollable }?.let { it.uncovered ?: it.bounds }
            x != null && y != null -> ScrollArea.at(x, y, direction, screen)
            else -> ScrollArea.small(direction, screen)?.second
        }?.clippedTo(screen.displayWidth, screen.displayHeight) ?: return null
        val part = (box.right - box.left).toLong() * (box.bottom - box.top)
        return box.takeIf { !it.isEmpty && 2 * part < screen.displayWidth.toLong() * screen.displayHeight }
    }

    // ---- single steps -------------------------------------------------------------------------

    /**
     * The live screen the last step acted on (read just before it), or null when it read none; the settle after
     * the step compares against it.
     */
    private var actedOn: CompressedScreen? = null
    private var tappedIndex: Int? = null

    // Keep the identifying data in this run only. The key carried by the UI event has no screen content.
    private data class TapTarget(val tool: String, val identity: Identity, val window: Int, val path: List<Int>, val viewId: String?, val session: Int?)
    private var lastTap: TapTarget? = null
    private var tapKey: Any? = null

    /** A checked result can back a step observation only when Android completed the underlying screen read. */
    internal fun canDescribeScreen(result: ToolResult): Boolean {
        val screen = result.screen ?: return false
        return actionSession == device.interruptions() && !screen.captureBlocked && lastRead?.tree?.truncated != true &&
            (result.screenshot != null || screen.elements.isNotEmpty())
    }

    private fun dispatchedFact(tool: String, result: ToolResult? = null): ActionFact {
        if (tool == "wait") return ActionFact.Waited
        val after = result?.screen
        val visible = result != null && canDescribeScreen(result)
        if (visible && tool == "open_app" && launchedPackage != null && after?.packageName == launchedPackage)
            return ActionFact.AppVisible
        val index = tappedIndex
        val before = actedOn
        if (tool !in setOf("tap", "long_press") || index == null || before == null)
            return ActionFact.Dispatched(tool, visible)
        val oldNode = before.elements.getValue(index)
        val id = identity(index, before) ?: return ActionFact.Dispatched(tool, visible)
        val target = TapTarget(tool, id, oldNode.windowId, oldNode.path, oldNode.viewId, actionSession)
        if (target != lastTap) tapKey = Any()
        lastTap = target
        if (visible && after != null && oldNode.checkable) {
            val next = sameElement(index, before, after)?.let { after.elements[it] }
            if (next != null && next.checkable && next.windowId == oldNode.windowId && next.path == oldNode.path &&
                next.viewId == oldNode.viewId && next.checked != oldNode.checked)
                return ActionFact.Checked(next.checked, tapKey)
        }
        val helperLabel = if (helperCall && visible && oldNode.visibleToUser && !containsPrivateField(oldNode)
        ) before.labels[index]?.takeIf { it.isNotBlank() } else null
        return ActionFact.Dispatched(tool, visible, tapKey, helperLabel)
    }

    // A container's displayed label can include its children's text. Never carry an input's contents with it.
    private fun containsPrivateField(node: UiNode): Boolean =
        node.editable || node.password || node.className?.endsWith("EditText") == true || isPasswordField(node) ||
            isSensitiveField(node) || node.children.any(::containsPrivateField)

    /**
     * Where the last step clicked an element through accessibility without a real touch, when nothing had to be
     * confirmed for it; null otherwise. A click the app reports as done but ignores is touched here once more.
     */
    private var clickFallback: Pair<Int, Int>? = null

    /** True when [result] shows exactly the screen [baseline] showed: not even a number moved. */
    private fun unchanged(result: ToolResult, baseline: CompressedScreen?): Boolean {
        val after = result.screen ?: return false
        return baseline != null && ScreenJournal.exactPrint(after) == ScreenJournal.exactPrint(baseline)
    }

    /** The live screen: [live] when the caller just read it (batch steps after the first), else read now. */
    private suspend fun liveScreen(live: CompressedScreen?): CompressedScreen =
        (live ?: requireVisible(readNow())).also { actedOn = it }

    /**
     * Runs one screen-changing tool. Returns its result line, or null when the user declined. [live] is a screen read
     * just now (batch steps after the first); without it a step that names an element reads the live screen
     * first and acts on the same element there (see [liveIndex]), so every check judges what is there now.
     */
    private suspend fun runStep(
        tool: String,
        args: JsonObject,
        screenOrNull: CompressedScreen?,
        live: CompressedScreen? = null,
        onPartial: suspend (ActionFact) -> Unit,
    ): String? {
        actedOn = null
        tappedIndex = null
        clickFallback = null
        when (tool) {
            "tap", "long_press" -> {
                val seen = need(screenOrNull)
                val before = liveScreen(live)
                val initial = liveTarget(args, seen, before)
                // A point, or an element with no label, is also judged by what is around it.
                val atPoint = args.int("index") == null
                val judgeAround = atPoint || initial.index?.let { before.fullLabels[it] }.isNullOrBlank()
                val gate = allowed(tool, initial.index, before, args, if (judgeAround) initial.x to initial.y else null)
                if (gate == Gate.DENIED) return null
                // A confirmation already re-read the screen. A change while the card was up precedes the tap.
                val now = if (gate == Gate.PASSED || gate == Gate.APPROVED_BEFORE) before else checkNotNull(lastRead).screen
                val t = if (now === before) initial else {
                    val fresh = if (atPoint) {
                        if (!sameContact(initial.x, initial.y, before, now)) throw StaleTarget(now)
                        pointTarget(initial.x, initial.y, now)
                    } else indexedTarget(checkNotNull(initial.index), before, now)
                    val oldNode = initial.index?.let { before.elements[it] }
                    val newNode = fresh.index?.let { now.elements[it] }
                    if (oldNode?.windowId != newNode?.windowId || oldNode?.path != newNode?.path ||
                        oldNode?.viewId != newNode?.viewId || oldNode?.checked != newNode?.checked) throw StaleTarget(now)
                    fresh
                }
                actedOn = now
                // An element is clicked as itself first (works under the touch blocker); a point, or an element
                // that cannot be clicked that way, gets a real touch.
                val long = tool == "long_press"
                // A point is never clicked as its element: the click goes to the nearest clickable parent, so a seek
                // bar, a map or a game canvas would get the player's or row's click instead of a touch at that spot.
                val clicked = !atPoint && t.index?.let { now.elements[it] }?.let { device.click(it, long) } == true
                // Never a second touch on something the user confirmed: that could send or pay twice.
                if (clicked && !long && gate == Gate.PASSED) clickFallback = t.x to t.y
                val ok = clicked || if (long) device.longPress(t.x, t.y) else device.tap(t.x, t.y)
                if (!ok) throw StepFail("$tool failed")
                tappedIndex = t.index
            }
            "type_text" -> {
                val seen = need(screenOrNull)
                val asked = args.requireInt("index")
                var now = liveScreen(live)
                element(asked, seen)
                var index = sameElement(asked, seen, now) ?: sameField(asked, seen, now) ?: sameSearch(asked, seen, now)
                    ?: throw StaleTarget(now, ActionFact.TargetMissing)
                var node = element(index, now)
                if (!node.editable) {
                    if (!searchLike(index, now)) throw StepFail("element [$asked] is not editable")
                    // Many apps show a search bar that is only a button (Amazon, Flipkart): a tap opens the real field,
                    // and the text goes there. The model used to be told to tap it and type again: two more calls.
                    if (allowed("tap", index, now, args) == Gate.DENIED) return null
                    val clicked = device.click(node, false) || device.tap(node.bounds.centerX, node.bounds.centerY)
                    if (!clicked) throw StepFail("$tool failed: the search button did not take the tap")
                    onPartial(dispatchedFact("tap"))
                    val opened = refresh("tap", now)
                    index = sameSearch(index, now, opened) ?: throw SearchOpenedNoField(opened)
                    now = opened
                    node = element(index, now)
                    actedOn = now
                }
                if (node.password || isPasswordField(node)) throw StepFail("password field — use hand_to_user")
                if (isSensitiveField(node)) throw StepFail("card or ID number field — use hand_to_user")
                val text = args.requireStr("text")
                // The code is the last check that it is really the person: what the bot read in a message is never typed.
                if (isCodeField(node) && !gaveCode(text)) throw StepFail("one-time code field — use hand_to_user; only a code the user told you may be typed")
                val submit = args.bool("submit") == true
                forgetSentMessage(now, node)
                val gated = allowed(tool, index, now, args, typed = text)
                if (gated == Gate.DENIED) return null
                if (submit && gated != Gate.CONFIRMED_SEND && gated != Gate.APPROVED_BEFORE && !isSearchField(node) &&
                    ConfirmPolicy.asks(RiskCategory.SEND, confirmMode, enterFacts(args, now, index, text))
                ) {
                    val label = preview(now.fullLabels[index].orEmpty(), LABEL_PREVIEW_CHARS)
                    val card = Confirmation(
                        RiskCategory.SEND, cardControl(tool, label, null, text), null, outgoing(now, node.windowId, index, text),
                    )
                    if (askToSend(now, card, typed = true) == Gate.DENIED) return null
                }
                if (!device.setText(node, text)) {
                    approvedSend = null
                    throw StepFail("$tool failed")
                }
                if (submit) {
                    onPartial(ActionFact.Dispatched(tool, canObserve = false))
                    if (!device.imeEnter(node)) throw StepFail("$tool failed", ActionFact.TextSubmitFailed)
                }
            }
            "scroll" -> {
                val direction = args.requireStr("direction")
                if (direction !in DIRECTIONS) throw ArgException("direction must be one of $DIRECTIONS")
                val now = liveScreen(live)
                val node = args.int("index")?.let { asked ->
                    val seen = need(screenOrNull)
                    element(liveIndex(asked, seen, now), now)
                }
                val amount = args.str("amount") ?: "page"
                val px = args.int("x")
                val py = args.int("y")
                val reach = when (amount) {
                    "nudge" -> SCROLL_NUDGE
                    "half" -> SCROLL_HALF
                    else -> null
                }
                // No place given: the one list that is not where the middle of the screen is (a widget, a sheet).
                val small = if (node == null && px == null) ScrollArea.small(direction, now) else null
                if (small != null) {
                    val (index, box) = small
                    if (!device.scrollBy(box, direction, reach ?: SCROLL_PAGE)) throw StepFail("$tool failed")
                    return "OK: scrolled inside [$index]"
                } else if (node == null && px == null && reach == null) {
                    if (!device.scroll(null, direction)) throw StepFail("$tool failed")
                } else if (node != null && px == null && reach == null) {
                    // A full page in an element: the app's own scroll action first, as before.
                    if (!device.scroll(node, direction)) throw StepFail("$tool failed")
                } else {
                    val box = node?.bounds ?: if (px != null && py != null) {
                        scrollAreaAt(px, py, direction, now)
                    } else null
                    if (!device.scrollBy(box, direction, reach ?: SCROLL_PAGE)) throw StepFail("$tool failed")
                }
            }
            "swipe" -> {
                need(screenOrNull)
                val duration = (args.int("duration_ms") ?: DEFAULT_SWIPE_MS).toLong()
                val x1 = args.requireInt("x1")
                val y1 = args.requireInt("y1")
                val x2 = args.requireInt("x2")
                val y2 = args.requireInt("y2")
                // A swipe that barely moves lands as a tap and is judged like one; a real swipe may be a slider
                // ("밀어서 결제"), so its start element and container are judged, never the text around it.
                val now = liveScreen(live)
                val asTap = hypot((x2 - x1).toDouble(), (y2 - y1).toDouble()) < TAP_SLOP_PX
                if (allowed(tool, pointTarget(x1, y1, now).index, now, args, x1 to y1, swipe = !asTap) == Gate.DENIED) return null
                if (!device.swipe(x1, y1, x2, y2, duration)) throw StepFail("$tool failed")
            }
            "pinch" -> {
                need(screenOrNull)
                val zoomIn = when (args.requireStr("zoom")) {
                    "in" -> true
                    "out" -> false
                    else -> throw ArgException("zoom must be in or out")
                }
                liveScreen(live)
                if (!device.pinch(args.requireInt("x"), args.requireInt("y"), zoomIn)) throw StepFail("$tool failed")
            }
            "touch_path" -> {
                val seen = need(screenOrNull)
                val now = liveScreen(live)
                val asked = touchPlan(args, seen, now)
                val fit = args.bool("fit") == true && !asked.hold
                if (!fit) overControls(asked, args, now)?.let { throw StepFail(it) }
                // Within a batch the surface found for its first stroke holds for the others.
                val look = fit || DrawSurface.isDrawing(asked) && (inkWanted || paper == null) || inkWanted && paper != null && !asked.hold ||
                    batchInk?.before == null && batchInk != null && !asked.hold && asked.strokes.any { it.length >= TAP_SLOP_PX }
                val frame = if (screenshots && look) device.captureFrame() else null
                val area = if (fit) frame?.let { plainArea(it, now) } else null
                val plan = area?.let { TouchPaths.fit(asked, it) } ?: asked
                val surface = if (plan.hold) null else surfaceFor(frame, plan, now)
                if (surface != null && DrawSurface.isDrawing(plan) && !DrawSurface.leaves(plan, surface) && frame != null && paper?.box != surface) {
                    paper = Paper(now, surface, DrawSurface.color(frame, surface))
                }
                val ink = batchInk
                if (frame != null) when {
                    inkWanted && (fit || DrawSurface.isDrawing(asked)) -> inked = Inked(frame, plan, area)
                    ink != null && ink.before == null -> ink.before = frame
                    else -> frame.recycle()
                }
                if (fit && area == null) throw StepFail("nothing was touched: this screen has no free area")
                if (!fit && surface != null) offSurface(surface, plan, args)?.let { throw StepFail(it) }
                // Where each finger comes down is judged like a tap or a swipe there; a drag also where it lets go.
                fun touches(s: TouchStroke) = s.length < TAP_SLOP_PX
                val downs = plan.strokes.map { it.points.first() to touches(it) } +
                    if (plan.hold) listOf(plan.strokes[0].points.last() to true) else emptyList()
                for ((at, tap) in downs) if (tap && !sameContact(at.first, at.second, seen, now)) throw StaleTarget(now)
                val judged = HashSet<Any>()
                for ((at, tap) in downs) {
                    val index = pointTarget(at.first, at.second, now).index
                    if (!judged.add((index?.takeIf { !now.fullLabels[it].isNullOrBlank() } ?: at) to tap)) continue
                    if (allowed(tool, index, now, args, at, swipe = !tap) == Gate.DENIED) return null
                }
                // A card may have been up meanwhile, and the screen under it may have moved on.
                val fresh = lastRead?.screen
                if (fresh != null && fresh !== now && downs.any { (at, _) -> !sameContact(at.first, at.second, now, fresh) }) throw StaleTarget(fresh)
                if (!device.touchPath(plan)) throw StepFail("$tool failed: it was cut short")
                if (!plan.hold) ink?.strokes?.addAll(plan.strokes)
            }
            in TWO_FINGER_TOOLS -> return twoFingerStep(tool, args, need(screenOrNull), live, seenInterruptions ?: device.interruptions())
            "press_key" -> {
                val action = KEYS[args.requireStr("key")] ?: throw ArgException("unknown key")
                if (!device.globalAction(action)) throw StepFail("$tool failed")
            }
            "open_app" -> {
                val pkg = args.str("package") ?: findPackage(args.str("name") ?: throw ArgException("package or name required"))
                launchedPackage = pkg
                if (!device.launchApp(pkg, fresh = args.bool("fresh") == true)) throw StepFail("$tool failed")
            }
            "open_uri" -> if (!device.openUri(args.requireStr("uri"))) throw StepFail("$tool failed")
            "wait" -> {
                // In short slices, so a new instruction from the user ends it at once.
                var left = args.requireInt("ms").coerceIn(0, MAX_WAIT_MS).toLong()
                while (left > 0 && !waitInterrupted()) {
                    val slice = minOf(left, WAIT_SLICE_MS)
                    delay(slice)
                    left -= slice
                }
            }
            else -> throw StepFail("unknown tool $tool")
        }
        return "OK"
    }

    /** The picture just before a drawn stroke, with the stroke, for [step] to see what it left; only for a step on its own. */
    private class Inked(val before: ScreenFrame, val plan: TouchPlan, val placedIn: Bounds?)
    private var inked: Inked? = null
    private var inkWanted = false

    /** What a batch drew, all of it, with the picture from before its first stroke. */
    private class BatchInk {
        var before: ScreenFrame? = null
        val strokes = ArrayList<TouchStroke>()
    }
    private var batchInk: BatchInk? = null

    /** What this run draws on: once lines are on it, the pixels alone no longer say where it ends. */
    private class Paper(screen: CompressedScreen, val box: Bounds, val color: Int) {
        private val app = screen.packageName
        private val width = screen.displayWidth
        private val height = screen.displayHeight

        fun isOn(screen: CompressedScreen) = app == screen.packageName && width == screen.displayWidth && height == screen.displayHeight
    }
    private var paper: Paper? = null

    /** Strokes sent back in a row for leaving the surface, and whether leaving it turned out to be meant. */
    private var strayed = 0
    private var strayingMeant = false

    private fun controls(screen: CompressedScreen): Map<Int, Bounds> {
        val display = screen.displayWidth.toLong() * screen.displayHeight
        return screen.elements.filterValues { it.clickable }.mapValues { (_, n) -> n.uncovered ?: n.bounds }
            .filterValues { b -> !b.isEmpty && SMALL_CONTROL * (b.right - b.left).toLong() * (b.bottom - b.top) <= display }
    }

    /** The surface [plan] is for: the one this run draws on already while it is still there, else what [frame] shows. */
    private fun surfaceFor(frame: ScreenFrame?, plan: TouchPlan, screen: CompressedScreen): Bounds? {
        val known = paper?.takeIf { it.isOn(screen) && (frame == null || DrawSurface.plainShare(frame, it.box, it.color) >= STILL_THERE) }?.box
        return known ?: frame?.let { DrawSurface.surface(it, controls(screen).values.toList(), drawable(it), plan) }
    }

    /**
     * What to say in place of a drawing that leaves its [surface], null to let it go: a page gives a stroke to whatever
     * it begins on, so one that begins outside a canvas leaves nothing on it, or presses something else. Tracing a photo
     * or a game's path is meant: the same call again goes through, and nothing after it is held up.
     */
    private fun offSurface(surface: Bounds, plan: TouchPlan, args: JsonObject): String? {
        if (strayingMeant || args.int("index") != null) return null
        if (!DrawSurface.leaves(plan, surface)) {
            strayed = 0
            return null
        }
        // A short move somewhere else altogether is no part of the drawing: a slider beside it.
        if (!DrawSurface.isDrawing(plan) && DrawSurface.inside(plan, surface) == 0.0) return null
        if (args == sentBack) {
            strayingMeant = true
            return null
        }
        if (strayed >= MAX_SENT_BACK) return null
        strayed++
        sentBack = args
        return "nothing was touched: this path leaves the free area, and what begins outside it leaves no line. ${ways(surface)}"
    }

    private fun drawable(frame: ScreenFrame) = Bounds(0, frame.height / 20, frame.width, frame.height - frame.height / 40)

    private fun plainArea(frame: ScreenFrame, screen: CompressedScreen): Bounds? {
        val controls = controls(screen).values.toList()
        // The room left on what it draws on already comes before a larger one beside it.
        return paper?.takeIf { it.isOn(screen) }?.let { DrawSurface.plain(frame, controls, it.box) }
            ?: DrawSurface.plain(frame, controls, drawable(frame))
    }

    /** What the same path can still do, in the tool's own terms. */
    private fun ways(free: Bounds?) = (free?.let { "The largest free area is ${said(it)}. " }.orEmpty()) +
        "fit=true places it in the free area; the same call again runs it as given"

    private fun said(b: Bounds) = "x ${b.left} to ${b.right - 1}, y ${b.top} to ${b.bottom - 1}"

    /** The first line of a drawn stroke's result, from the pixels along its way; null when they were not compared. */
    private suspend fun inkHead(drawn: Inked, screen: CompressedScreen?): String? {
        val after = device.captureFrame() ?: return null
        try {
            val share = DrawSurface.marked(drawn.before, after, drawn.plan)
            val percent = (share * 100).toInt()
            val where = drawn.placedIn?.let { "; it fills the largest free area, ${said(it)}" }.orEmpty()
            return when {
                share >= 0.6 -> "%s (the picture changed along the whole path$where)"
                share >= 0.2 -> "%s (the picture changed along $percent% of the path$where)"
                else -> "%s ($NO_LINE along the path: the picture is the same there" +
                    (if (drawn.placedIn != null) where else screen?.let { plainArea(after, it) }?.let { "; the largest free area is ${said(it)}" }.orEmpty()) + ")"
            }
        } finally {
            after.recycle()
        }
    }

    /** The last touch_path sent back by [overControls], and how many were in this run. */
    private var sentBack: JsonObject? = null
    private var sentBackTimes = 0

    /**
     * What to say in place of a stroke that runs over two or more buttons, null to let it go. On the phone a spiral
     * meant for a drawing app's canvas began on its tool bar and switched the brush to the hand. Joining dots that are
     * buttons is meant, so the same call again goes through, and so does everything after [MAX_SENT_BACK] of these.
     */
    private fun overControls(plan: TouchPlan, args: JsonObject, screen: CompressedScreen): String? {
        if (plan.hold || args.int("index") != null || args == sentBack || sentBackTimes >= MAX_SENT_BACK) return null
        val crossed = controls(screen).filterValues { b -> plan.strokes.any { it.length >= TAP_SLOP_PX && it.passes(b) } }.keys
        if (crossed.size < 2) return null
        sentBack = args
        sentBackTimes++
        return "nothing was touched: this path runs over buttons (${crossed.take(6).joinToString(" ") { "[$it]" }}). ${ways(null)}"
    }

    private fun touchPlan(args: JsonObject, seen: CompressedScreen, now: CompressedScreen): TouchPlan {
        val ms = args.int("duration_ms")
        val shape = args.str("shape")
        if (shape == null) {
            val strokes = (args["strokes"] as? JsonArray).orEmpty().map { s ->
                (s as? JsonArray ?: throw ArgException("strokes is a list of lists of numbers"))
                    .map { (it as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() ?: throw ArgException("strokes holds numbers only") }
            }
            return TouchPaths.ofPoints(
                strokes, now.displayWidth, now.displayHeight, args.bool("smooth") == true, args.bool("hold") == true,
                args.bool("together") == true, ms,
            )
        }
        val box = args.int("index")?.let { element(liveIndex(it, seen, now), now).let { n -> n.uncovered ?: n.bounds } }
            ?: Bounds(args.requireInt("x1"), args.requireInt("y1"), args.requireInt("x2"), args.requireInt("y2"))
        return TouchPaths.ofShape(
            shape, box.clippedTo(now.displayWidth, now.displayHeight), (SCRATCH_GAP_DP * now.density.coerceAtLeast(1f)).toInt(), ms,
        )
    }

    private fun checkGestureTarget(args: JsonObject?) {
        if (args?.containsKey("target") == true) throw ArgException("two-finger gestures take coordinates only")
    }

    private fun planTwoFinger(tool: String, args: JsonObject): TwoFingerGesture {
        val plan = if (tool == "rotate") {
            val degrees = args.requireInt("degrees")
            if (degrees !in 1..180) throw ArgException("degrees must be between 1 and 180")
            val angle = when (args.requireStr("direction")) {
                "clockwise" -> degrees
                "counterclockwise" -> -degrees
                else -> throw ArgException("direction must be clockwise or counterclockwise")
            }
            val spread = args.int("spread_px")
            if (spread != null && (spread <= 0 || args.prim("spread_px")?.isString == true)) {
                throw ArgException("spread_px must be a positive integer")
            }
            device.planRotate(args.requireInt("x"), args.requireInt("y"), angle, spread)
        } else {
            val x1 = args.requireInt("x1")
            val y1 = args.requireInt("y1")
            val x2 = args.requireInt("x2")
            val y2 = args.requireInt("y2")
            if (x1 == x2 && y1 == y2) throw ArgException("the swipe must move")
            device.planTwoFingerSwipe(x1, y1, x2, y2)
        }
        return plan ?: throw StepFail(
            if (tool == "rotate") "rotate does not fit here; choose a point away from the edges"
            else "two_finger_swipe does not fit here; choose a shorter swipe away from the edges",
        )
    }

    private suspend fun twoFingerStep(tool: String, args: JsonObject, seen: CompressedScreen, live: CompressedScreen?, session: Int): String? {
        fun checkSession() {
            if (device.interruptions() != session) throw ScreenInterruptedException()
        }
        checkSession()
        val duration = if (tool == "rotate") 400 else args.int("duration_ms") ?: DEFAULT_SWIPE_MS
        if (duration !in 1..10_000) throw ArgException("duration_ms must be between 1 and 10000")
        val plan = planTwoFinger(tool, args)
        suspend fun checkScreen(before: CompressedScreen, fresh: CompressedScreen) {
            // Each check needs its own capture: a past success cannot authorize a new view in the same app.
            val visible = requireVisible(fresh, freshCapture = true)
            if (visible !== fresh) throw StaleTarget(visible)
            if (before.packageName != fresh.packageName ||
                before.displayWidth != fresh.displayWidth || before.displayHeight != fresh.displayHeight ||
                plan.starts.any { (x, y) -> !sameContact(x, y, before, fresh) }
            ) throw StaleTarget(fresh)
        }
        fun confirmations(screen: CompressedScreen): List<Confirmation> {
            val contacts = plan.starts.map { (x, y) -> pointTarget(x, y, screen) }
            val checks = contacts.mapNotNull { contact ->
                requiredConfirmation(tool, contact.index, screen, args, contact.x to contact.y, swipe = plan.travelPx >= TAP_SLOP_PX)
            }
            // Two distinct buttons can have the same label. Show which contact lands on each.
            if (checks.size == 2 && checks[0].control == checks[1].control &&
                (contacts[0].index == null || contacts[0].index != contacts[1].index)
            ) {
                return checks.mapIndexed { i, check -> check.copy(control = "${check.control} ${plan.starts[i]}") }
            }
            return checks.distinct()
        }

        // checkScreen makes the one fresh capture check; probing here too would only add a rate-limited capture.
        val now = (live ?: readNow()).also { actedOn = it }
        checkScreen(seen, now)
        val checks = confirmations(now)
        if (checks.isNotEmpty()) {
            val strongest = checks.maxBy { RiskCombine.rank(it.category) }
            val summary = (listOfNotNull(strongest.effect) + checks.map { it.control }.distinct()).joinToString("\n")
            // The mode already decided in requiredConfirmation: every check here asks.
            if (!gate.confirm(strongest.category, summary)) return null
            // A confirmation can remain on screen while the app or controls under the two fingers change.
            checkSession()
            val fresh = readNow().also { actedOn = it }
            checkScreen(now, fresh)
            if (confirmations(fresh) != checks) throw StaleTarget(fresh)
        }
        checkSession()
        if (!device.executeTwoFinger(plan, duration.toLong())) throw StepFail("$tool failed")
        return if (plan is TwoFingerGesture.Rotation) {
            val (left, right) = plan.starts
            "OK — pivot (${plan.cx}, ${plan.cy}), finger starts $left and $right"
        } else "OK"
    }

    /**
     * Whether this step sends the routine's saved message ([fixedSend]): the model says the user authorized it, and the
     * live [screen] is the saved recipient's chat with exactly the saved text in its message field (for a type_text
     * with submit, [typed] about to go into [typedInto]); nothing typed earlier in the run counts.
     */
    private fun isSavedSend(args: JsonObject, screen: CompressedScreen, typedInto: Int?, typed: String?): Boolean {
        val saved = fixedSend ?: return false
        if (args.bool("user_authorized") != true || !trustUserAuthorized || historyTainted || helperCall) return false
        return saved.matches(screen, typedInto, typed)
    }

    /**
     * What the code knows of Enter in a field nothing calls a send: the routine's saved message, or a line in the user's
     * own words that goes into a list or a form and reaches nobody. For the second the model has to say so
     * (user_authorized), the words have to be in what the user typed or said in this run, and nothing on the screen may
     * look like a message box ([SendCard.isMessageBox]).
     */
    private fun enterFacts(args: JsonObject, screen: CompressedScreen, index: Int, text: String): ConfirmFacts {
        if (fixedSend != null) return sendFacts("type_text", args, screen, index, text)
        val asked = saidByUser(text) && args.bool("user_authorized") == true && trustUserAuthorized && !historyTainted && !helperCall
        return ConfirmFacts(userAsked = asked, noMessage = asked && !SendCard.isMessageBox(screen, element(index, screen)))
    }

    /** Whether [text] is in what the user typed or said in this run. */
    private fun saidByUser(text: String): Boolean = norm(text).let { it.isNotEmpty() && userWords.contains(it) }

    /** A message the user said yes to, and the app it is in. [retried]: that yes was used for a second try. */
    private class ApprovedSend(val app: String?, val message: SendCard) {
        var retried = false

        fun isFor(screen: CompressedScreen, other: SendCard): Boolean = app == screen.packageName && message.sameAs(other)
    }

    /**
     * The last message the user said yes to. Enter only breaks the line in some chats, and a tap on Send can miss: while
     * the same words still wait in the same chat, one more try shows no second card.
     */
    private var approvedSend: ApprovedSend? = null

    /** Messages approved earlier in this run that have left their field: sent, as far as the screen can tell. */
    private val sentMessages = ArrayList<ApprovedSend>()

    /** Before typing into [field]: a message approved there that is gone from it was sent, so its yes is used up. */
    private fun forgetSentMessage(screen: CompressedScreen, field: UiNode) {
        val approved = approvedSend ?: return
        if (approved.app == screen.packageName && outgoing(screen, field.windowId)?.sameWords(approved.message) == true) return
        sentMessages += approved
        approvedSend = null
    }

    /** What is about to go out of window [windowId], read off the screen (see [SendCard.on]). */
    private fun outgoing(
        screen: CompressedScreen, windowId: Int?, typedInto: Int? = null, typed: String? = null, says: Boolean? = null,
    ): SendCard? = SendCard.on(screen, windowId, typedInto, typed, says) { isSearchField(it) || isPasswordField(it) || isSensitiveField(it) }

    /**
     * A field named as a password or PIN (hint, description or view id) that is not flagged as one: a web view, a
     * "show password" toggle or a custom PIN pad. Only the user types into it.
     */
    private fun isPasswordField(node: UiNode): Boolean {
        val hay = listOfNotNull(node.hint, node.contentDescription, node.viewId).joinToString(" ").lowercase()
        return PASSWORD_FIELD.containsMatchIn(hay)
    }

    /** A field named as one for a one-time code: typed only when the user gave the code themselves ([gaveCode]). */
    private fun isCodeField(node: UiNode): Boolean =
        CODE_FIELD.containsMatchIn(listOfNotNull(node.hint, node.contentDescription, node.viewId).joinToString(" ").lowercase())

    /** Whether the user typed or said the code [text] in this run, however it was written down ("482 913"). */
    private fun gaveCode(text: String): Boolean {
        val code = text.lowercase().filter(Char::isLetterOrDigit)
        return code.isNotEmpty() && userWords.filter(Char::isLetterOrDigit).contains(code)
    }

    /** Whether [args] of screen tool [name] point at an element number or a screen position. */
    private fun namesSpot(name: String, args: JsonObject): Boolean = when (name) {
        in COORDINATE_GESTURES -> true
        "batch" -> (args["actions"] as? JsonArray).orEmpty().any { a ->
            val action = a as? JsonObject ?: return@any false
            val tool = (action["tool"] as? JsonPrimitive)?.content
            val step = action["args"] as? JsonObject
            tool in COORDINATE_GESTURES || (step != null && SPOT_KEYS.any { it in step })
        }
        else -> SPOT_KEYS.any { it in args }
    }

    private fun need(screen: CompressedScreen?): CompressedScreen = screen ?: throw StepFail("no screen")

    /** [APPROVED_BEFORE]: a second try at the message the user already said yes to (see [approvedSend]). */
    private enum class Gate { DENIED, PASSED, CONFIRMED_SEND, APPROVED_BEFORE, CONFIRMED_OTHER }

    /**
     * A card number, CVC or resident registration number field: only the user types these. Judged by what
     * names the field (hint, description, view id), never by what is typed in it (a draft may mention "카드번호").
     */
    private fun isSensitiveField(node: UiNode): Boolean {
        val hay = listOfNotNull(node.hint, node.contentDescription, node.viewId).joinToString(" ").lowercase()
        return SENSITIVE_FIELD.containsMatchIn(hay)
    }

    private fun isSearchField(node: UiNode): Boolean {
        val hay = listOfNotNull(node.contentDescription, node.hint, node.viewId, node.className)
            .joinToString(" ").lowercase()
        return SEARCH_MARKERS.any { it in hay }
    }

    /**
     * What is typed, quoted under a card that is not about a message (an amount, a form): the whole text with its line
     * breaks, only the outer whitespace trimmed. Nothing is cut short of [SEND_SHOWN_CHARS] code points, and past
     * that the card says how many more there are. A message has its own card ([SendCard]).
     */
    private fun quotedSend(s: String): String {
        val t = s.trim()
        val count = t.codePointCount(0, t.length)
        if (count <= SEND_SHOWN_CHARS) return "\"$t\""
        val more = count - SEND_SHOWN_CHARS
        return "\"" + t.substring(0, t.offsetByCodePoints(0, SEND_SHOWN_CHARS)) + "…\"" +
            tr(" ($more more characters)", " (${more}자 더 있음)")
    }

    /** Whitespace collapsed to single spaces, cut to [max] code points so emoji are never split. */
    private fun preview(s: String, max: Int): String {
        val t = s.replace(Regex("\\s+"), " ").trim()
        return if (t.codePointCount(0, t.length) <= max) t else t.substring(0, t.offsetByCodePoints(0, max)).trimEnd()
    }

    private suspend fun findPackage(name: String): String {
        val hit = AppMatch.find(name, device.installedApps())
            ?: throw StepFail("app not found: $name (list_apps shows the installed names)")
        return hit.packageName
    }

    private class Target(val x: Int, val y: Int, val index: Int?)

    /**
     * Where to touch on the live screen [now]. An index names the element the model saw on [seen]; it is tapped
     * only if that same element (class, label and bounds) is on [now], else [StaleTarget]. A point is taken as
     * is, and the element under it on [now] is what the risk gate judges.
     */
    private fun liveTarget(args: JsonObject, seen: CompressedScreen, now: CompressedScreen): Target {
        val index = args.int("index")
        if (index != null) return indexedTarget(index, seen, now)
        val x = args.int("x")
        val y = args.int("y")
        if (x == null || y == null) throw ArgException("index or x and y required")
        return pointTarget(x, y, now)
    }

    private fun indexedTarget(index: Int, seen: CompressedScreen, now: CompressedScreen): Target {
        val live = liveIndex(index, seen, now)
        val (x, y) = now.tapPoint(live)
        return Target(x, y, live)
    }

    /** The index on [now] of the element the model called [index] on [seen]; [StaleTarget] when it is gone. */
    /**
     * Where finish's point is on the screen now, read afresh: a list can still be settling after the last read (on the
     * phone the outline landed a row below the thing), or the user moved it. An element is found again as a tap would
     * find it ([sameElement]); a box with no element stands only if nothing on the screen moved. Null when it cannot
     * be placed for sure: no outline is better than a wrong one.
     */
    suspend fun livePoint(seen: CompressedScreen, element: Int?, box: List<Double>?): com.phoneuse.screen.Bounds? {
        if (seen.captureBlocked || (element == null && box == null)) return null
        val now = freshScreen() ?: return null
        if (element != null && FinishPoint.element(seen, element) != null) {
            return sameElement(element, seen, now)?.let { FinishPoint.element(now, it) }
        }
        return FinishPoint.resolve(seen, null, box)?.takeIf { now.packageName == seen.packageName && now.text == seen.text }
    }

    /** The screen as it is now, read afresh; null when it cannot be read or is protected. */
    /**
     * A plain picture of the screen for the decision model's final review, so it can tell an empty results page from
     * a full one when the list has no text. Null when screenshots are off or the app keeps its screen from us.
     */
    suspend fun reviewShot(): ByteArray? {
        if (!screenshots) return null
        // An API key on screen (hidden from the text): no picture of it goes to any model.
        if (lastRead?.screen?.secretHidden == true) return null
        val pkg = lastRead?.screen?.packageName
        if (pkg == null || protectedApps[pkg] == true) return null
        return try {
            device.screenshot()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /**
     * The picture for the reply, of [part] of the screen or all of it. It stays on this phone, but in a chat that is
     * kept: none of an app that is protected, of a key on the screen, or of our own app.
     */
    suspend fun resultPicture(part: com.phoneuse.screen.Bounds?): ByteArray? {
        if (!screenshots) return null
        val now = freshScreen() ?: return null
        if (now.secretHidden || now.packageName == null || now.packageName == RiskJudge.OWN_PACKAGE) return null
        return try {
            device.picture(ResultPicture.crop(now, part))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** The app in front now, from the window list (no screen read); null when it cannot tell. */
    suspend fun frontPackage(): String? = try {
        device.frontPackage()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    suspend fun freshScreen(): CompressedScreen? = try {
        refresh().takeUnless { it.captureBlocked || protectedApps[it.packageName] == true }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun liveIndex(index: Int, seen: CompressedScreen, now: CompressedScreen): Int {
        element(index, seen)
        return sameElement(index, seen, now) ?: throw StaleTarget(now, ActionFact.TargetMissing)
    }

    /**
     * The index on [now] of element [index] of [seen]:
     * - the same app, class, label and bounds: at the same index, else the one such element;
     * - else, when it only moved (a list scrolled a few pixels, a banner pushed it down): the same app, a non-blank
     *   class-and-label pair that is unique on both screens, the same width and height, and visible now.
     * Null otherwise (gone, blank label, duplicates, resized). The caller acts on the live element and the risk
     * gate judges that element, so a match never skips a confirmation.
     */
    private fun sameElement(index: Int, seen: CompressedScreen, now: CompressedScreen): Int? {
        val want = identity(index, seen) ?: return null
        if (identity(index, now) == want) return index
        now.elements.keys.singleOrNull { identity(it, now) == want }?.let { return it }

        if (seen.packageName != now.packageName) return null
        val node = seen.elements.getValue(index)
        val kind = kind(index, seen)
        if (kind.second.isNullOrBlank()) return null
        if (seen.elements.keys.count { kind(it, seen) == kind } != 1) return null
        val moved = now.elements.keys.singleOrNull { kind(it, now) == kind } ?: return null
        val b = now.elements.getValue(moved).bounds
        val sameSize = b.right - b.left == node.bounds.right - node.bounds.left &&
            b.bottom - b.top == node.bounds.bottom - node.bounds.top
        val visible = !b.isEmpty && b.right > 0 && b.bottom > 0 && b.left < now.displayWidth && b.top < now.displayHeight
        return moved.takeIf { sameSize && visible }
    }

    /**
     * For typing: the text field the model chose on [seen], found on [now] by its view id when that id is on exactly
     * one element of each screen of the same app and it is still a text field. A field the app relabelled or moved as
     * it settled (a browser's address bar while the page loads) keeps its id; a different field (a search box that
     * became a message box) does not. Null without an id.
     */
    private fun sameField(index: Int, seen: CompressedScreen, now: CompressedScreen): Int? {
        val node = seen.elements[index] ?: return null
        val id = node.viewId?.takeIf { node.editable && it.isNotBlank() } ?: return null
        if (seen.packageName != now.packageName || seen.elements.values.count { it.viewId == id } != 1) return null
        return now.elements.entries.singleOrNull { it.value.viewId == id }?.takeIf { it.value.editable }?.key
    }

    /**
     * For typing: a search box the model chose on [seen] whose screen has since become the app's search page (a tap on
     * a search bar opens a new page with a new field). Then the one search field on [now], the focused one if several
     * fields are up. Only search to search, in the same app: a query never goes into a message box.
     */
    private fun sameSearch(index: Int, seen: CompressedScreen, now: CompressedScreen): Int? {
        if (seen.packageName == null || seen.packageName != now.packageName || !searchLike(index, seen)) return null
        val fields = now.elements.entries.filter { it.value.editable && !it.value.password }
        val pick = fields.singleOrNull { it.value.focused } ?: fields.singleOrNull() ?: return null
        return pick.key.takeIf { isSearchField(pick.value) && !isSensitiveField(pick.value) }
    }

    /** A search field or a search bar shown as a button: by its id, hint or description, or its label. */
    private fun searchLike(index: Int, screen: CompressedScreen): Boolean {
        val node = screen.elements[index] ?: return false
        if (isSearchField(node)) return true
        val label = screen.fullLabels[index]?.lowercase() ?: return false
        return SEARCH_MARKERS.any { it in label }
    }

    private data class Identity(val packageName: String?, val className: String?, val label: String?, val bounds: Bounds)

    private fun identity(index: Int, screen: CompressedScreen): Identity? {
        val node = screen.elements[index] ?: return null
        return Identity(screen.packageName, node.className, screen.fullLabels[index], node.bounds)
    }

    private fun kind(index: Int, screen: CompressedScreen): Pair<String?, String?> =
        screen.elements[index]?.className to screen.fullLabels[index]

    /** A replacement control can occupy exactly the same place and show the same label. */
    private fun sameContact(x: Int, y: Int, before: CompressedScreen, fresh: CompressedScreen): Boolean {
        val was = pointTarget(x, y, before).index
        val now = pointTarget(x, y, fresh).index
        if (was == null || now == null) return was == now
        val oldNode = before.elements.getValue(was)
        val newNode = fresh.elements.getValue(now)
        return oldNode.windowId == newNode.windowId && oldNode.path == newNode.path &&
            oldNode.viewId == newNode.viewId && identity(was, before) == identity(now, fresh)
    }

    /** The smallest element containing (x, y), if any. */
    private fun pointTarget(x: Int, y: Int, screen: CompressedScreen): Target {
        val hit = screen.elements.entries
            .filter { (_, n) -> x >= n.bounds.left && x < n.bounds.right && y >= n.bounds.top && y < n.bounds.bottom }
            .minByOrNull { (_, n) -> (n.bounds.right - n.bounds.left).toLong() * (n.bounds.bottom - n.bounds.top) }
        return Target(x, y, hit?.key)
    }

    /**
     * Where to scroll for a point: the smallest element under it that scrolls that way (a carousel, widget, comment sheet),
     * else a modest area around the point, so the stroke stays where the model pointed.
     */
    private fun scrollAreaAt(x: Int, y: Int, direction: String, screen: CompressedScreen): com.phoneuse.screen.Bounds {
        ScrollArea.at(x, y, direction, screen)?.let { return it }
        val halfW = screen.displayWidth * 3 / 10
        val halfH = screen.displayHeight * 3 / 20
        return com.phoneuse.screen.Bounds(x - halfW, y - halfH, x + halfW, y + halfH).clippedTo(screen.displayWidth, screen.displayHeight)
    }

    private fun element(index: Int, screen: CompressedScreen): UiNode =
        screen.elements[index] ?: throw StepFail("no element [$index]")

    private data class Confirmation(
        val category: RiskCategory, val control: String, val effect: String?,
        /** The message a SEND puts out, when the screen shows one: the card is then about it. */
        val message: SendCard? = null,
        /** The same message was approved and sent earlier in this run. */
        val again: Boolean = false,
    ) {
        val summary: String get() = message?.summary(effect, again) ?: effect?.let { "$it\n$control" } ?: control
    }

    private suspend fun allowed(
        tool: String,
        index: Int?,
        screen: CompressedScreen,
        args: JsonObject,
        /** The touched point when the label alone may not tell (see [PointRisk]). */
        point: Pair<Int, Int>? = null,
        /** [point] starts a swipe: only its element and container are judged. */
        swipe: Boolean = false,
        /** type_text's text: shown on the card. */
        typed: String? = null,
    ): Gate {
        val assessed = assess(tool, index, screen, args, point, swipe)
        val classified = classifyIfUnsure(tool, screen, assessed, typed)
        val check = confirmationFor(tool, index, screen, args, typed, assessed, classified) ?: return Gate.PASSED
        if (check.category == RiskCategory.SEND) return askToSend(screen, check, typed != null)
        return if (confirmOnScreen(screen, check, typed != null)) Gate.CONFIRMED_OTHER else Gate.DENIED
    }

    /**
     * Asks about a message once: a second try at the one just approved, still waiting in its chat, goes without a card
     * (only where the screen names the chat, so another chat with the same draft is never taken for it). A message that
     * already went out in this run asks again, and the card says so.
     */
    private suspend fun askToSend(screen: CompressedScreen, card: Confirmation, typed: Boolean): Gate {
        val message = card.message ?: return if (confirmOnScreen(screen, card, typed)) Gate.CONFIRMED_SEND else Gate.DENIED
        val approved = approvedSend?.takeIf { it.isFor(screen, message) }
        if (approved != null && message.to != null && !approved.retried) {
            approved.retried = true
            return Gate.APPROVED_BEFORE
        }
        val again = sentMessages.any { it.isFor(screen, message) }
        if (!confirmOnScreen(screen, card.copy(again = again), typed)) return Gate.DENIED
        if (approved == null) approvedSend?.let { sentMessages += it }
        approvedSend = ApprovedSend(screen.packageName, message)
        return Gate.CONFIRMED_SEND
    }

    /**
     * What one touched control is, before the mode decides whether it asks: its [label], the keyword [match] (and the
     * dialog [context] that decided it), the [name] the card shows, whether the match came from what surrounds a point
     * or an unlabeled control ([fromPoint], see [PointRisk]) and the acting model's inline [judgment] (null: none).
     */
    private class Assessment(
        val label: String?, val match: RiskMatch?, val context: String?, val name: String, val fromPoint: Boolean,
        val judgment: RiskJudge.Judgment?,
    )

    private fun assess(
        tool: String, index: Int?, screen: CompressedScreen, args: JsonObject, point: Pair<Int, Int>?, swipe: Boolean,
    ): Assessment {
        val label = index?.let { screen.fullLabels[it] }
        var (match, context) = classify(tool, index, label, screen)
        var name = label?.takeIf { it.isNotBlank() }?.let { preview(it, LABEL_PREVIEW_CHARS) } ?: index?.let { "[$it]" } ?: "<unlabeled>"
        var fromPoint = false
        if (match == null && point != null) {
            PointRisk.judge(screen, point.first, point.second, swipe)?.let {
                match = RiskMatch(it.category, it.strong)
                context = it.context
                name = preview(it.name, LABEL_PREVIEW_CHARS)
                fromPoint = true
            }
        }
        // The model's own declaration may add risk or clear a weak keyword hit; without one the keywords decide alone.
        val judgment = if (inlineRisk && !replaying && !pilotCall && RiskJudge.judges(tool, screen.packageName)) RiskJudge.fromArgs(args) else null
        return Assessment(label, match, context, name, fromPoint, judgment)
    }

    /** The confirmation the step needs, or null; never asks the decision model (see [allowed] for the step that may). */
    private fun requiredConfirmation(
        tool: String, index: Int?, screen: CompressedScreen, args: JsonObject, point: Pair<Int, Int>?,
        swipe: Boolean, typed: String? = null,
    ): Confirmation? = confirmationFor(tool, index, screen, args, typed, assess(tool, index, screen, args, point, swipe), classified = null)

    /**
     * The card the step gets in [confirmMode], or null when it goes without one. The category is the keywords merged
     * with the acting model's declaration, or with the decision model's confident answer ([classified]) when there is
     * none; then [ConfirmPolicy] decides with what the code knows ([sendFacts], [deleteFacts]).
     */
    private fun confirmationFor(
        tool: String, index: Int?, screen: CompressedScreen, args: JsonObject, typed: String?, a: Assessment,
        classified: RiskJudge.Judgment?,
    ): Confirmation? {
        val cat = RiskCombine.combine(a.match, a.judgment ?: classified) ?: return null
        // Writing a draft sends nothing, whatever its field is called ("Send a message"): the tap on Send is what asks.
        if (cat == RiskCategory.SEND && tool == "type_text" && args.bool("submit") != true) return null
        val facts = when (cat) {
            RiskCategory.SEND -> sendFacts(tool, args, screen, index.takeIf { typed != null }, typed)
            RiskCategory.DELETE -> deleteFacts(tool, a, screen.packageName)
            else -> ConfirmFacts()
        }
        if (!ConfirmPolicy.asks(cat, confirmMode, facts)) return null
        val window = index?.let { screen.elements[it]?.windowId }
        val says = a.match?.takeIf { it.category == RiskCategory.SEND }?.strong
        val message = if (cat != RiskCategory.SEND || tool in TWO_FINGER_TOOLS) null
            else outgoing(screen, window, index.takeIf { typed != null }, typed, says)
        // Without the model's own words, the card still names what it acts on: the screen's headings.
        val effect = a.judgment?.effect ?: screenTopic(screen, a.label, window)?.let { "“${a.name}” · $it" }.takeIf { message == null }
        return Confirmation(cat, cardControl(tool, a.name, a.context, typed), effect, message)
    }

    /**
     * The decision model's confident answer ([riskClassifier], see [RiskQuestion]) for a step the code is unsure of: a
     * weak keyword match, or a control judged by what surrounds it ([PointRisk]), that the AI safety check would judge
     * but no model labelled (a decision-model step). Its answer merges like the acting model's ([RiskCombine]): it may
     * clear or replace a weak match, and only raise a strong one, so for a strong one it is asked only when raising
     * could bring a card the mode would otherwise skip. Null when not asked, unsure or failed: the keywords decide.
     * Never in a replay (whose keyword cards stand) or with the AI safety check off (keywords only).
     */
    private suspend fun classifyIfUnsure(tool: String, screen: CompressedScreen, a: Assessment, typed: String?): RiskJudge.Judgment? {
        val classifier = riskClassifier ?: return null
        val match = a.match ?: return null
        if (a.judgment != null || !inlineRisk || replaying || !RiskJudge.judges(tool, screen.packageName)) return null
        if (match.strong && (!a.fromPoint || ConfirmPolicy.asks(match.category, confirmMode))) return null
        return try {
            classifier(cardControl(tool, a.name, a.context, typed), screen.text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /**
     * What the screen is about, for a card: its first two plain texts near the top (a title and the item, such as
     * "App info · Offline Games"), never a control, a field or the touched label. With [windowId] (the touched
     * control's window) only that window counts: a dialog's own text, never another window's or the status bar's.
     * Null when there is none.
     */
    private fun screenTopic(screen: CompressedScreen, touched: String?, windowId: Int?): String? {
        val limit = screen.displayHeight * 0.4
        val texts = screen.elements.entries.sortedBy { it.key }.mapNotNull { (i, n) ->
            if (n.clickable || n.editable || n.bounds.top > limit) return@mapNotNull null
            if (windowId != null && n.windowId != windowId) return@mapNotNull null
            screen.fullLabels[i]?.trim()?.takeIf { it.length in 2..40 && it != touched && it.any(Char::isLetter) }
        }.distinct().take(2)
        return texts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /**
     * Shows a card the mode already asked for ([confirmationFor] or the type-and-send check decided), on [gate]. A yes
     * to a message is a yes to that chat and those words only: if either changed while the card was up, nothing is sent.
     */
    private suspend fun confirmOnScreen(before: CompressedScreen, card: Confirmation, typed: Boolean): Boolean {
        val session = device.interruptions()
        if (!gate.confirm(card.category, card.summary)) return false
        if (device.interruptions() != session) throw ScreenInterruptedException()
        val now = requireVisible(readNow(), freshCapture = true)
        if (now.packageName != before.packageName) throw StaleTarget(now)
        val message = card.message ?: return true
        val field = message.field ?: return true
        val chatMoved = SendCard.chatName(now, field) != SendCard.chatName(before, field)
        val rewritten = !typed && outgoing(now, field.windowId)?.text != message.text
        if (chatMoved || rewritten) throw StaleTarget(now)
        return true
    }

    /**
     * A generic affirmative ("확인", "OK", ...) says nothing by itself, so for a tap on one the
     * non-actionable text of the same window (the dialog's message) decides the category. The
     * second value is that context text when it was what decided, else null.
     */
    private fun classify(tool: String, index: Int?, label: String?, screen: CompressedScreen): Pair<RiskMatch?, String?> {
        val own = RiskGuard.match(label, screen.packageName)
        if (tool == "type_text" || index == null || label == null) return own to null
        if (GENERIC_AFFIRMATIVES.none { it.equals(label.trim(), ignoreCase = true) }) return own to null
        val windowId = screen.elements[index]?.windowId ?: return own to null
        val context = screen.elements.entries
            .filter { (i, n) -> i != index && n.windowId == windowId && !n.isActionable }
            .mapNotNull { (i, _) -> screen.fullLabels[i] }
            .joinToString(" ")
        // The button's word goes along ("Allow" + "...wants to access your account"); the field-clear exemption
        // is for a button's own label only, never for a dialog's text.
        val fromContext = RiskGuard.match("$label $context", screen.packageName, allowFieldClear = false) ?: return own to null
        return fromContext to context
    }

    /** Describes one touched control under the confirmation card's effect. */
    private fun cardControl(tool: String, name: String, context: String?, typed: String?): String {
        val dialog = context?.let { " — \"${preview(it, CONTEXT_PREVIEW_CHARS)}\"" }.orEmpty()
        val text = typed?.let { " — " + quotedSend(it) }.orEmpty()
        return "$tool: $name$dialog$text"
    }

    // ---- batch --------------------------------------------------------------------------------

    /**
     * Replays a saved route ([actions], batch steps naming elements by label; see RouteReplay). Labels must match
     * exactly, and no step carries the model's risk judgment, so the keyword checks decide alone: a replay never
     * clears a card the step would get from the keywords.
     */
    suspend fun replayRoute(actions: JsonArray, current: CompressedScreen?, onFact: suspend (ActionFact) -> Unit = {}): ToolResult {
        actionSession = device.interruptions()
        val screen = current ?: requireVisible(readNow())
        replaying = true
        try {
            return batch(JsonObject(mapOf("actions" to actions)), screen, CallContext(screen, onFact)).copy(deviceTool = true)
        } finally {
            replaying = false
            // A replay skips execute(), which marks screen text as text the user did not write: mark it here.
            markThirdParty()
        }
    }

    /** True while [replayRoute] runs. */
    private var replaying = false

    private suspend fun batch(args: JsonObject, current: CompressedScreen, context: ToolContext): ToolResult {
        val ink = BatchInk().also { batchInk = it }
        try {
            val result = batchSteps(args, current, context)
            val before = ink.before ?: return result
            val plan = TouchPlan(ink.strokes)
            if (!DrawSurface.isDrawing(plan)) return result
            val after = device.captureFrame() ?: return result
            val share = try {
                DrawSurface.marked(before, after, plan)
            } finally {
                after.recycle()
            }
            // Each step says only that the finger moved: whether a line came of it is said first, for all of them.
            return when {
                share >= 0.6 -> result
                share >= 0.2 -> result.copy(output = "The strokes left a mark on ${(share * 100).toInt()}% of their way\n${result.output}")
                else -> result.copy(output = "$NO_LINE along the strokes: the picture is the same there\n${result.output}")
            }
        } finally {
            ink.before?.recycle()
            batchInk = null
        }
    }

    private suspend fun batchSteps(args: JsonObject, current: CompressedScreen, context: ToolContext): ToolResult {
        val actions = args["actions"] as? JsonArray ?: throw ArgException("actions must be an array")
        if (actions.isEmpty()) throw ArgException("actions is empty")
        // A gesture's coordinates refer to the initial screen. Reject a malformed batch before moving it.
        actions.forEachIndexed { i, action ->
            val step = action as? JsonObject ?: return@forEachIndexed
            if ((step["tool"] as? JsonPrimitive)?.content in TWO_FINGER_TOOLS) {
                if (i != 0) throw ArgException("a two-finger gesture must be the first step in a batch")
                checkGestureTarget(step["args"] as? JsonObject)
            }
        }
        val lines = ArrayList<String>()
        var sent = 0
        var stop: ActionFact? = null
        fun batchResult(result: ToolResult) =
            result.copy(fact = ActionFact.Batch(sent, actions.size, stop, canDescribeScreen(result)))
        var working = current
        var finalScreen: CompressedScreen? = null
        // The last step that ran; the UI is settled after it before the next step and before the final read.
        var acted: String? = null
        for ((i, action) in actions.withIndex()) {
            val n = i + 1
            val obj = action as? JsonObject
            if (obj == null) {
                stop = ActionFact.Failed
                return batchResult(error("invalid arguments: action $n must be an object"))
            }
            val tool = try {
                obj.requireStr("tool")
            } catch (e: ArgException) {
                stop = ActionFact.Failed
                return batchResult(error("invalid arguments: ${e.message}"))
            }
            var stepArgs = obj["args"] as? JsonObject ?: JsonObject(emptyMap())
            // The helper only sees the text tree. It cannot use the visual transform tools indirectly via batch.
            // Nor can it leave the app through batch (open_app, open_uri), which its own tool list leaves out.
            if (tool !in BATCH_TOOLS || (helperCall && (tool in TWO_FINGER_TOOLS || tool !in Helper.TOOLS))) {
                stop = ActionFact.Failed
                lines += "$n. $tool: ERROR: not allowed in batch"
                break
            }
            try {
                val target = stepArgs.str("target")?.takeIf { it.isNotBlank() && stepArgs.int("index") == null }
                if (n >= 2 && interruptedSinceRead()) {
                    stop = ActionFact.Interrupted
                    lines += "$n. $tool: STOPPED: $INTERRUPTED"
                    break
                }
                if (target != null) {
                    // A label on a screen the model has not seen yet: wait for it to appear, then act on it there.
                    // The first step looks on the live screen too: the model's screen may be seconds old, and the
                    // risk gate and the touch must see what is there now.
                    val start = if (n >= 2) refresh(afterTool = acted, baseline = working) else readNow()
                    val (seen, found) = awaitTarget(target, start, exact = replaying)
                    working = seen
                    if (found == null) {
                        context.recordFact(ActionFact.Batch(sent, actions.size, ActionFact.TargetMissing, readable = false))
                        val result = screenResult("", seen)
                        stop = if (result.screen?.captureBlocked == true) ActionFact.ScreenUnavailable else ActionFact.TargetMissing
                        val reason = if (result.screen?.captureBlocked == true) "screen capture failed"
                            else "timed out waiting for \"$target\""
                        lines += "$n. $tool: STOPPED: $reason"
                        return batchResult(result.copy(output = lines.joinToString("\n") + "\n\n" + result.output))
                    }
                    stepArgs = JsonObject(stepArgs + ("index" to JsonPrimitive(found)))
                } else if (n >= 2) {
                    val next = refresh(afterTool = acted, baseline = working)
                    // A two-finger gesture can change what the app allows to be captured without changing the tree.
                    val fresh = if (tool in SCREEN_TOOLS) requireVisible(next, freshCapture = acted in TWO_FINGER_TOOLS) else next
                    val index = stepArgs.int("index")
                    if (index != null) {
                        // Indices refer to the screen the model saw; find that same element now.
                        // Typing after a tap on a search bar: the search page it opened has the field (see sameSearch).
                        val now = if (fresh.packageName == current.packageName) {
                            relocate(index, current, fresh) ?: if (tool == "type_text") sameSearch(index, current, fresh) else null
                        } else null
                        if (now == null) {
                            stop = ActionFact.TargetMissing
                            lines += "$n. $tool: STOPPED: screen changed at step $n"
                            finalScreen = fresh
                            break
                        }
                        if (now != index) stepArgs = JsonObject(stepArgs + ("index" to JsonPrimitive(now)))
                    }
                    working = fresh
                }
                val result = runStep(tool, stepArgs, working, live = if (n >= 2 || target != null) working else null) { fact ->
                    context.recordFact(ActionFact.Batch(sent, actions.size, fact, readable = false))
                }
                if (result == null) {
                    stop = ActionFact.Declined
                    lines += "$n. $tool: CANCELLED by user"
                    break
                }
                lines += "$n. $tool: $result"
                sent++
                context.recordFact(ActionFact.Batch(sent, actions.size, null, readable = false))
                acted = tool
                actedOn?.let { working = it }
            } catch (e: ScreenInterruptedException) {
                stop = ActionFact.Interrupted
                lines += "$n. $tool: STOPPED: $INTERRUPTED"
                break
            } catch (e: WithheldScreen) {
                stop = ActionFact.ScreenUnavailable
                lines += "$n. $tool: STOPPED: nothing was done."
                return batchResult(withheldResult(lines.joinToString("\n") + "\n\n# Screen\n", e.screen))
            } catch (e: StaleTarget) {
                stop = e.fact
                lines += "$n. $tool: STOPPED: $STALE"
                finalScreen = e.fresh
                break
            } catch (e: SearchOpenedNoField) {
                stop = ActionFact.TargetChanged
                lines += "$n. $tool: STOPPED: $SEARCH_NO_FIELD"
                finalScreen = e.fresh
                break
            } catch (e: ServiceUnavailableException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: ArgException) {
                stop = ActionFact.Failed
                lines += "$n. $tool: ERROR: invalid arguments: ${e.message}"
                break
            } catch (e: Exception) {
                stop = (e as? StepFail)?.fact ?: ActionFact.Failed
                lines += "$n. $tool: ERROR: ${e.message ?: e.toString()}"
                break
            }
        }
        if (stop != null) context.recordFact(ActionFact.Batch(sent, actions.size, stop, readable = false))
        return batchResult(screenResult(lines.joinToString("\n"), finalScreen ?: refresh(afterTool = acted, baseline = working)))
    }

    /**
     * The screen on which an element labelled [label] shows, and its index there: [first], else screens re-read
     * every [TARGET_POLL_MS] until [TARGET_WAIT_MS] has passed (a new screen still loading). When it never shows,
     * the last screen read and null.
     */
    private suspend fun awaitTarget(label: String, first: CompressedScreen, exact: Boolean = false): Pair<CompressedScreen, Int?> {
        var screen = first
        var waited = 0L
        val session = seenInterruptions ?: device.interruptions()
        while (true) {
            if (device.interruptions() != session) throw ScreenInterruptedException()
            // While there is time, only the label itself counts: a dialog's "OK" still drawing must not be beaten by
            // "Cookies" or "Bookmarks" underneath it. A label that only contains the target is taken on the last look.
            val final = waited >= TARGET_WAIT_MS
            fun find(on: CompressedScreen) = findLabel(label, on, exact)
                ?.takeIf { exact || final || labelKey(on.fullLabels[it].orEmpty()) == labelKey(label) }
            val index = find(screen)
            if (index != null) {
                // Poll the tree locally. Check capture on the match, then use the index from that same tree.
                val visible = requireVisible(screen, freshCapture = true)
                val confirmedIndex = if (visible === screen) index else find(visible)
                if (confirmedIndex != null) return visible to confirmedIndex
                screen = visible
            }
            if (waited >= TARGET_WAIT_MS) return screen to null
            delay(TARGET_POLL_MS)
            waited += TARGET_POLL_MS
            screen = readNow()
        }
    }

    /**
     * The index in [fresh] of the element [index] of [old]: same window, child path and label;
     * failing that, a label that names exactly one element on both screens. Null if it is gone.
     */
    private fun relocate(index: Int, old: CompressedScreen, fresh: CompressedScreen): Int? {
        val node = element(index, old)
        val label = old.fullLabels[index]
        fresh.elements.entries
            .firstOrNull { (i, n) -> n.windowId == node.windowId && n.path == node.path && fresh.fullLabels[i] == label }
            ?.let { return it.key }
        if (label.isNullOrBlank() || old.fullLabels.values.count { it == label } != 1) return null
        return fresh.fullLabels.entries.singleOrNull { it.value == label }?.key
    }

    // ---- non-step tools -----------------------------------------------------------------------

    private suspend fun listApps(query: String?): ToolResult {
        val apps = device.installedApps().filter {
            query.isNullOrBlank() || it.label.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
        return ToolResult(apps.joinToString("\n") { "${it.label} (${it.packageName})" }, null, null, null, fact = ActionFact.Returned)
    }

    /** The last scan: the list it scrolled, which way, and how many scrolls each later part took. */
    private class ScanRecord(val list: UiNode?, val direction: String, val parts: Int)
    private var lastScan: ScanRecord? = null

    /**
     * scroll with parts: scrolls [parts] - 1 times in one call and returns everything seen. Part 1 is the screen as
     * it was; each later part lists only what that scroll revealed, with its place on the page (y counted from the
     * top of part 1's screen, measured from how far the page really moved: see [ScrollMeasure]). With screenshots on,
     * one picture of part 1 and, for each later part, a strip of only the rows it revealed: the page read in one call
     * and without the same rows sent twice. The screen ends on the last part; back_to_part returns to an earlier one.
     */
    private suspend fun scan(args: JsonObject, parts: Int, context: ToolContext): ToolResult {
        val direction = args.str("direction") ?: "down"
        if (direction != "down" && direction != "up") return error("parts scans up or down only")
        val count = parts.coerceIn(2, MAX_SCAN_PARTS)
        var screen = readNow()
        if (screen.captureBlocked) return error("the screen is protected; scroll one screen at a time")
        val w = screen.displayWidth
        val h = screen.displayHeight
        val list = args.int("index")?.let { screen.elements[it] }?.takeIf { it.scrollable }
            ?: screen.elements.values.filter { it.scrollable && !it.horizontal && !it.covered }
                .maxByOrNull { (it.bounds.right - it.bounds.left).toLong() * (it.bounds.bottom - it.bounds.top) }
        val area = (list?.uncovered ?: list?.bounds ?: Bounds(0, 0, w, h)).clippedTo(w, h)
        val pictures = screenshots && args.bool("pictures") != false
        val shots = ArrayList<ByteArray>()
        var frame = if (pictures) device.captureFrame() else null
        frame?.jpeg(0, h)?.let(shots::add)
        val down = direction == "down"
        val out = StringBuilder()
        out.append("Part 1: the screen before scanning (page y 0-").append(h).append(").\n")
        var page = 0
        var done = 1
        var ended = false
        try {
            for (k in 2..count) {
                if (!device.scroll(list, direction)) break
                context.recordFact(dispatchedFact("scroll"))
                val next = refresh("scroll", screen)
                val nextFrame = if (pictures) device.captureFrame() else null
                val measured = ScrollMeasure.byNodes(screen, next, area)?.let { if (down) it else -it }
                    ?: frame?.let { f -> nextFrame?.let { n ->
                        if (down) ScrollMeasure.byRows(f.rows(area), n.rows(area), area.bottom - area.top)
                        else ScrollMeasure.byRows(n.rows(area), f.rows(area), area.bottom - area.top)
                    } }
                if (measured == 0) {
                    nextFrame?.recycle()
                    ended = true
                    break
                }
                val moved = measured ?: (area.bottom - area.top)
                page += if (down) moved else -moved
                done = k
                // What this scroll revealed: the band at the area's leading edge as tall as the move.
                val band = if (down) Bounds(area.left, (area.bottom - moved).coerceAtLeast(area.top), area.right, area.bottom)
                    else Bounds(area.left, area.top, area.right, (area.top + moved).coerceAtMost(area.bottom))
                out.append("\nPart ").append(k).append(": scrolled ").append(direction).append(' ').append(moved).append("px")
                if (measured == null) out.append(" (about: the move could not be measured)")
                out.append("; new on the page at y ").append(band.top + page).append('-').append(band.bottom + page).append(":\n")
                var lines = 0
                for ((i, node) in next.elements) {
                    val b = node.bounds
                    if (b.centerY < band.top || b.centerY >= band.bottom || b.centerX < area.left || b.centerX > area.right) continue
                    val label = next.fullLabels[i]?.trim().orEmpty().take(SCAN_LABEL_CHARS)
                    if (label.isEmpty()) continue
                    out.append("- \"").append(label).append("\" (").append(b.centerX).append(',').append(b.centerY + page).append(")\n")
                    if (++lines >= SCAN_LINES_PER_PART) break
                }
                if (lines == 0) out.append("(no text here: see its picture)\n")
                nextFrame?.jpeg(band.top, band.bottom)?.let(shots::add)
                frame?.recycle()
                frame = nextFrame
                screen = next
            }
        } finally {
            frame?.recycle()
        }
        lastScan = ScanRecord(list, direction, done)
        val head = buildString {
            append("OK: scanned ").append(done).append(" part").append(if (done == 1) "" else "s")
            if (ended) append("; the page ends here")
            append(". Page y counts from the top of part 1's screen; the screen now shows part ").append(done)
            append(", so page y Y is at screen y Y - (").append(page).append("). ")
            append("To point at or tap a thing from an earlier part, first scroll with back_to_part.")
            if (shots.isNotEmpty()) append(" Pictures, in order: part 1, then the new strip of each later part.")
        }
        val result = ToolResult(
            "$head\n\n$out\n# Screen (part $done, now)\n${screen.text}",
            screen, null, null, deviceTool = true, extraShots = shots,
        )
        return result.copy(fact = dispatchedFact("scroll", result))
    }

    /** scroll with back_to_part: the same scrolls the last scan made, the other way, back to part [part]. */
    private suspend fun scanBack(part: Int, context: ToolContext): ToolResult {
        val scan = lastScan ?: return error("no scan to go back in; scroll with parts first")
        val steps = scan.parts - part.coerceIn(1, scan.parts)
        val back = if (scan.direction == "down") "up" else "down"
        var screen = readNow()
        for (i in 0 until steps) {
            if (!device.scroll(scan.list, back)) break
            context.recordFact(dispatchedFact("scroll"))
            screen = refresh("scroll", screen)
        }
        lastScan = ScanRecord(scan.list, scan.direction, scan.parts - steps)
        val result = ToolResult("OK: back at part ${scan.parts - steps}.\n\n# Screen\n${screen.text}", screen, null, null, deviceTool = true)
        return result.copy(fact = dispatchedFact("scroll", result))
    }

    /** What the app shows in [shot], as a number (see [DeviceController.look]). */
    fun look(shot: ByteArray?): Int? = shot?.let(device::look)

    /** The app [pictureFirst] was shown for: a tool picked there since then is no reason to show it again. */
    private var picturedApp: String? = null

    /** Whether [call], a touch_path, needs no picture first: the screen's pixels themselves say whether it stays on the surface. */
    fun knowsSurface(call: InputItem.FunctionCall, screen: CompressedScreen?): Boolean =
        "\"fit\"" in call.argumentsJson || screen != null && (paper?.isOn(screen) == true || picturedApp != null && picturedApp == screen.packageName)

    /**
     * In place of a touch_path aimed at a screen the model has no picture of: the picture. On the phone it drew a
     * spiral over a drawing app's tools, where its list of elements had no word of the free canvas beside them.
     */
    suspend fun pictureFirst(): ToolResult? {
        if (!screenshots) return null
        val shot = screenshotTool()
        if (shot.screenshot == null) return null
        picturedApp = shot.screen?.packageName
        return shot.copy(output = PICTURE_FIRST + shot.output.removePrefix("OK"))
    }

    private suspend fun screenshotTool(): ToolResult {
        if (!screenshots) return error("screenshots are off in settings (text only); use get_screen")
        val (screen, shot) = checkedScreen(readNow(), Capture.PLAIN)
        return ToolResult("OK\n\n# Screen\n${screen.text}", screen, shot, null, fact = ActionFact.Read)
    }

    // ---- results ------------------------------------------------------------------------------

    /**
     * Waits for the UI, then reads the screen. [afterTool] is the action just taken, if any: then the wait is the
     * settle after an action (see [DeviceController.settleAfterAction]), [baseline] being the screen it acted on.
     */
    private suspend fun refresh(afterTool: String? = null, baseline: CompressedScreen? = null): CompressedScreen {
        seenInterruptions = device.interruptions()
        watch = null
        val waitStart = System.nanoTime()
        var remaining = 0L
        val how = when (afterTool) {
            // Nothing acted (a plain read, or the user had the screen), or "wait" already waited.
            null, "wait" -> {
                device.waitForIdle()
                null
            }
            else -> if (Speculation.enabled) {
                val quick = device.settleQuick(baseline?.text, settleKind(afterTool, baseline))
                remaining = quick.remainingMs
                quick.how
            } else {
                device.settleAfterAction(baseline?.text, settleKind(afterTool, baseline))
            }
        }
        clock.settled(sinceMs(waitStart), how)
        val readStart = System.nanoTime()
        val screen = readTree()
        clock.read(sinceMs(readStart), screen.text.length)
        if (remaining > 0) watch = ScreenWatch(screen.text.hashCode(), remaining, ScreenJournal.fingerprint(screen))
        return screen
    }

    /**
     * The live screen's [ScreenJournal.fingerprint] (digits left out), read without waiting and without touching
     * the interruption count; for the speculative watch, which ignores a ticking clock or a progress number.
     */
    suspend fun liveFingerprint(): Int = ScreenJournal.fingerprint(TreeCompressor.compress(device.snapshot()))

    private fun sinceMs(startNs: Long) = (System.nanoTime() - startNs) / 1_000_000

    /** Opening the app that is already in front changes little, so it settles like a tap. */
    private fun settleKind(tool: String, baseline: CompressedScreen?): SettleKind = when (tool) {
        "open_app", "open_route" ->
            if (launchedPackage != null && launchedPackage == baseline?.packageName) SettleKind.ACTION else SettleKind.APP
        "open_uri" -> SettleKind.LINK
        else -> SettleKind.ACTION
    }

    /** Reads the live screen now, without waiting (the model took seconds to answer; the UI has had its time). */
    private suspend fun readNow(): CompressedScreen {
        seenInterruptions = device.interruptions()
        val readStart = System.nanoTime()
        val screen = readTree()
        clock.read(sinceMs(readStart), screen.text.length)
        return screen
    }

    /** Reuse a checked read only while the complete tree, including window IDs and bounds, still matches. */
    private suspend fun readTree(): CompressedScreen {
        val tree = device.snapshot()
        val previous = lastRead
        if (previous != null && previous.session == seenInterruptions && !tree.truncated &&
            tree.packageName != null && tree.roots.isNotEmpty() && previous.tree == tree
        ) return previous.screen
        return ScreenRead(tree, seenInterruptions).also { lastRead = it }.screen
    }

    private suspend fun settled(head: String, afterTool: String? = null, baseline: CompressedScreen? = null): ToolResult {
        val screen = refresh(afterTool, baseline)
        // The action changed nothing the list can show: only a picture tells whether it worked (a video paused, a
        // like turned red, a reel moved on) or why not.
        val unchanged = afterTool != null && afterTool != "wait" && baseline != null && baseline.text == screen.text
        return screenResult(head, screen, unchanged)
    }

    private suspend fun screenResult(head: String, screen: CompressedScreen, unchanged: Boolean = false, asked: Boolean = false): ToolResult {
        val prefix = if (head.isEmpty()) "# Screen\n" else "$head\n\n# Screen\n"
        return try {
            // Smart screenshots still send one when the model asked to look: it can name what the text misses. Never
            // when an API key is on screen (hidden from the text too): the bot must not see a key it helps create.
            val picture = screenshots && !screen.secretHidden && (asked || !autoShots || unchanged || needsPicture(screen))
            val (visible, image) = checkedScreen(screen, if (picture) Capture.MARKED else Capture.PROBE)
            ToolResult(prefix + visible.text, visible, image, null, fact = ActionFact.Read)
        } catch (e: WithheldScreen) {
            withheldResult(prefix, e.screen)
        }
    }

    /**
     * The screenshot that goes with every screen read (vision first): each listed element that can be acted on is
     * outlined and tagged with its number, so what the model sees matches the list it acts by.
     */
    private suspend fun markedScreenshot(screen: CompressedScreen): ByteArray? {
        val start = System.nanoTime()
        return device.markedScreenshot(marks(screen)).also { clock.shot(sinceMs(start)) }
    }

    /**
     * Text first, a picture only where text falls short (cost: a screen list is a few hundred tokens, a picture
     * more): few labelled elements, hardly any text, or a large part of the screen that no listed element covers,
     * which is a video, photo, map, game or canvas the list cannot describe.
     */
    private fun needsPicture(screen: CompressedScreen): Boolean =
        lastRead?.tree?.truncated == true ||
            screen.labels.values.count { it.isNotBlank() } < MIN_LABELS || screen.text.length < MIN_SCREEN_CHARS ||
            visualGap(screen)

    /**
     * True when a band of at least [VISUAL_GAP] of the screen's height has no listed element in it. Containers
     * covering most of the screen do not count as covering it (a reel's whole-screen video holder has a label but
     * says nothing of what plays). The status and navigation bars are left out.
     */
    private fun visualGap(screen: CompressedScreen): Boolean {
        val w = screen.displayWidth
        val h = screen.displayHeight
        if (w <= 0 || h <= 0) return false
        val top = (h * 0.05f).toInt()
        val bottom = (h * 0.94f).toInt()
        val bands = BooleanArray(GAP_BANDS)
        val bandH = (bottom - top).toFloat() / GAP_BANDS
        for (n in screen.elements.values) {
            val b = (n.uncovered ?: n.bounds).clippedTo(w, h)
            if (b.isEmpty) continue
            val area = (b.right - b.left).toLong() * (b.bottom - b.top)
            if (area > w.toLong() * h / 2) continue
            val from = ((b.top - top) / bandH).toInt().coerceIn(0, GAP_BANDS - 1)
            val to = ((b.bottom - 1 - top) / bandH).toInt().coerceIn(0, GAP_BANDS - 1)
            if (b.bottom <= top || b.top >= bottom) continue
            for (i in from..to) bands[i] = true
        }
        var run = 0
        var longest = 0
        for (covered in bands) {
            run = if (covered) 0 else run + 1
            longest = maxOf(longest, run)
        }
        return longest >= (GAP_BANDS * VISUAL_GAP).toInt()
    }

    /** The elements a marked screenshot tags: the actionable ones, or every listed one on a screen with none. */
    private fun marks(screen: CompressedScreen): List<ScreenMark> {
        val tagged = screen.elements.filterValues { it.isActionable }.ifEmpty { screen.elements }
        return tagged.entries.take(MAX_MARKS).map { (i, n) ->
            ScreenMark(i, (n.uncovered ?: n.bounds).clippedTo(screen.displayWidth, screen.displayHeight), !screen.fullLabels[i].isNullOrBlank())
        }
    }

    private enum class Capture { PROBE, MARKED, PLAIN }

    /** A past success cannot authorize a new view in the same app. Each published image doubles as its check. */
    private suspend fun checkedScreen(
        screen: CompressedScreen, capture: Capture, retryFor: String? = null,
    ): Pair<CompressedScreen, ByteArray?> {
        val pkg = screen.packageName
        val read = lastRead
        read?.captureSucceeded = false
        if (protectedApps[pkg] == true) throw WithheldScreen(screen)
        val image = when (capture) {
            Capture.PROBE -> null
            Capture.MARKED -> markedScreenshot(screen)
            Capture.PLAIN -> device.rulerScreenshot()
        }
        val visible = if (capture == Capture.PROBE) device.canCaptureScreen() else image != null
        if (visible) {
            if (pkg != null) protectedApps[pkg] = false
            if (read?.screen === screen) read.captureSucceeded = true
            return screen to image
        }
        if (pkg == null) throw WithheldScreen(screen)
        val previouslyVisible = protectedApps.remove(pkg) == false
        if (retryFor != null) {
            if (pkg == retryFor) protectedApps[pkg] = true
            throw WithheldScreen(screen)
        }
        // Stop on the first failure in a previously visible app. A fresh read can recover or confirm the block.
        if (previouslyVisible) throw WithheldScreen(screen)
        delay(PROTECTED_RETRY_MS)
        // Do not pair a successful retry with labels from a window whose capture failed.
        return checkedScreen(readNow(), capture, retryFor = pkg)
    }

    private suspend fun requireVisible(screen: CompressedScreen, freshCapture: Boolean = false): CompressedScreen {
        val session = seenInterruptions ?: device.interruptions()
        if (session != device.interruptions()) throw ScreenInterruptedException()
        val read = lastRead
        if (!freshCapture && read?.screen === screen && read.captureSucceeded) return screen
        val (visible, _) = checkedScreen(screen, Capture.PROBE)
        if (session != device.interruptions()) throw ScreenInterruptedException()
        if (visible.packageName != screen.packageName) throw StaleTarget(visible)
        return visible
    }

    /** Journals and later tool calls get the same redacted screen and recovery instructions as the model. */
    private fun withheldResult(prefix: String, screen: CompressedScreen): ToolResult {
        watch = null
        lastRead = null
        val notice = if (protectedApps[screen.packageName] == true) PROTECTED else CAPTURE_FAILED
        val text = "app: ${screen.packageName}\n$notice"
        val masked = CompressedScreen(
            text, emptyMap(), emptyMap(), screen.packageName, emptyMap(),
            screen.displayWidth, screen.displayHeight, screen.density, captureBlocked = true,
        )
        return ToolResult(prefix + text, masked, null, null, fact = ActionFact.ScreenUnavailable)
    }

    private fun error(reason: String) = ToolResult("ERROR: $reason", null, null, null, fact = ActionFact.Failed)

    private fun cancelled() = ToolResult("CANCELLED by user", null, null, null, fact = ActionFact.Declined)

    private fun interruptedSinceRead(): Boolean = seenInterruptions.let { it != null && it != device.interruptions() }

    /** Nothing done: the screen the model aimed at may be gone; it gets the fresh screen to retry on. */
    private suspend fun interrupted(onFact: suspend (ActionFact) -> Unit): ToolResult {
        onFact(ActionFact.Interrupted)
        return screenResult("STOPPED: $INTERRUPTED Nothing more was done; use the screen below.", refresh()).copy(fact = ActionFact.Interrupted)
    }

    // ---- argument helpers ---------------------------------------------------------------------

    private fun parseArgs(json: String): JsonObject {
        if (json.isBlank()) return JsonObject(emptyMap())
        val element = try {
            Json.parseToJsonElement(json)
        } catch (e: Exception) {
            throw ArgException("bad JSON")
        }
        return element as? JsonObject ?: throw ArgException("arguments must be a JSON object")
    }

    companion object {
        const val MIN_LABELS = 6
        /** Half-stroke of a sized scroll, as a share of the box: a few lines, about half, about a page. */
        private const val SCROLL_NUDGE = 0.1f
        /** A scan reads at most this many parts in one call (the screen plus three scrolls). */
        const val MAX_SCAN_PARTS = 4
        private const val SCAN_LINES_PER_PART = 60
        private const val SCAN_LABEL_CHARS = 160
        private const val SCROLL_HALF = 0.22f
        private const val SCROLL_PAGE = 0.38f
        private const val GAP_BANDS = 40
        /** An unlisted band this tall (share of the screen height) gets a picture. */
        private const val VISUAL_GAP = 0.3f
        const val MIN_SCREEN_CHARS = 300
        /** At most this many tags on a marked screenshot; past it they hide the screen they label. */
        private const val MAX_MARKS = 120

        private const val PROTECTED_RETRY_MS = 400L
        private const val CAPTURE_FAILED = "Screen capture failed. Call get_screen to check again before acting."

        /** In place of the screen of an app that blocks screen capture. */
        const val PROTECTED =
            "PROTECTED APP: this app blocks screen capture (as banking, ticketing and payment apps do), so it is " +
                "not operated: its screen is not read and taps, typing and scrolling in it are refused. Do not try " +
                "other ways in. Finish now: tell the user this app protects its screen, so they need to do this " +
                "part in the app themselves, and give them whatever else they asked for that you could do."
        private const val SEND_SHOWN_CHARS = 2_000
        private const val CONTEXT_PREVIEW_CHARS = 80
        private const val LABEL_PREVIEW_CHARS = 120
        /** A field named as a password or PIN; "암호화폐" (crypto) is not one. */
        private val PASSWORD_FIELD = Regex(
            """비밀\s*번호|암호(?!화)|패스워드|(?<![a-z])(password|passcode|passwd|pwd|pin)(?![a-z])""" +
                """|パスワード|暗証番号|密码|密碼|كلمة\s*(?:المرور|السر)|رمز\s*المرور|الرقم\s*السري|पासवर्ड|пароль""" +
                """|(?<!\p{L})(?:contraseña|senha|mot\s*de\s*passe|passwort|kennwort|wachtwoord|hasło|şifre|kata\s*sandi|mật\s*khẩu)(?!\p{L})""",
        )

        /** A field for a one-time code. Not "confirmation code": airlines call a booking that. */
        private val CODE_FIELD = Regex(
            """(?<![a-z])(?:otp|2fa|one[\s_-]*time[\s_-]*(?:pass\w*|code|pin)|(?:verification|authentication|sms)[\s_-]*code)(?![a-z])""" +
                """|인증\s*(?:번호|코드)|認証コード|認証番号|验证码|驗證碼|رمز\s*(?:التحقق|التأكيد)|ओटीपी|सत्यापन\s*कोड|код\s*подтверждения""" +
                """|c[oó]digo\s*de\s*verifica|code\s*de\s*v[eé]rification|bestätigungscode""",
        )
        private val SPOT_KEYS = listOf("index", "x", "y", "x1", "y1")
        private const val UNSEEN = "you have not seen the screen yet, so element numbers and positions are guesses; choose on the screen below."

        /** Whitespace collapsed to single spaces, trimmed, lower case (comparing sent text with the user's words). */
        private fun norm(s: String) = s.replace(Regex("\\s+"), " ").trim().lowercase()

        /** Delete verbs in the user's own words (normalized, see [norm]) that make a DELETE skippable ([userAskedDelete]). */
        private val DELETE_VERBS_CJK = listOf("삭제", "지워", "지우", "제거", "없애", "빼줘", "빼 줘", "削除", "删除", "刪除")
        private val DELETE_VERBS_EN = Regex("""(?<![a-z])(?:delete|remove|erase|clear)""")

        /** A phone number as people write it inside a sentence: digits with spaces, dashes, dots or brackets between them. */
        private val NUMBER_TOKEN = Regex("""\+?[0-9][0-9 ().\-]*[0-9]""")

        /**
         * Whether [words] hold [number] written as one number: the same digits, or the same line with or without its
         * country code. Digits scattered over the message (a time, a count, a date) never add up to one.
         */
        private fun saysNumber(words: String, number: String): Boolean {
            val wanted = SmsTool.normalizeNumber(number) ?: return false
            return NUMBER_TOKEN.findAll(words).any { token ->
                SmsTool.normalizeNumber(token.value)?.let { ContactAdder.sameNumber(it, wanted) } == true
            }
        }

        /**
         * Whether [words] hold [name] (2+ letters) as a word of its own: not the tail of a longer word ("민수" in
         * "김민수"), nor the head of a longer Latin one ("min" in "minsu"). What follows a Korean name is a particle.
         */
        private fun saysName(words: String, name: String): Boolean {
            val wanted = norm(name)
            if (wanted.length < 2) return false
            val latinEnd = wanted.last().let { it in 'a'..'z' || it in '0'..'9' }
            var at = words.indexOf(wanted)
            while (at >= 0) {
                val before = words.getOrNull(at - 1)
                val after = words.getOrNull(at + wanted.length)
                val runsOn = latinEnd && after != null && (after in 'a'..'z' || after in '0'..'9')
                if (before?.isLetterOrDigit() != true && !runsOn) return true
                at = words.indexOf(wanted, at + 1)
            }
            return false
        }

        /** Phrases with a call word in them that ask about calls, or not to call, instead of asking to place one. */
        private val NOT_A_CALL = listOf(
            "전화번호", "전화 번호", "통화 기록", "통화기록", "통화 내역", "통화내역", "부재중", "전화 왔", "전화왔", "전화 온", "전화온",
            "전화하지", "전화 하지", "통화하지", "통화 하지", "전화했", "전화 했", "통화했", "통화 했", "전화받", "전화 받", "통화 녹음", "통화녹음",
            "電話番号", "着信", "电话号码", "電話號碼", "未接", "phone number", "call log", "call history", "missed call",
        )
        private val NOT_A_CALL_EN = Regex("""(?<![a-z])(?:don['’]?t|do not|never|did(?:n['’]?t)?)(?![a-z])[^.?!]*?(?<![a-z])call""")
        private val CALL_WORDS_CJK = listOf(
            "전화", "통화", "걸어줘", "걸어 줘", "걸어주", "걸어 주", "걸어봐", "걸어 봐", "電話", "かけて", "电话", "打给", "打給", "拨打", "撥打",
        )
        private val CALL_WORDS_EN = Regex("""(?<![a-z])(?:call|dial)(?![a-z])""")

        /** Asking to stop, remove or look at an alarm is not asking for a new one; these are taken out before the alarm words are looked for. */
        private val NOT_AN_ALARM = listOf(
            Regex("""알람[을은이도]?\s*(?:좀\s*|다\s*|모두\s*|전부\s*)*(?:꺼|끄|삭제|지워|지우|취소|해제|없애|몇|언제|있|확인|보여|알려)"""),
            Regex("""(?:アラーム|目覚まし)[をはが]?\s*(?:消|止|解除|キャンセル|削除|オフ)"""),
            Regex("""(?:关闭|取消|删除|關閉|刪除|停止)[^,.。，]{0,6}(?:闹钟|鬧鐘)"""),
            Regex("""(?<![a-z])(?:cancel|delete|remove|dismiss|turn off|disable|stop|snooze|next|what|when|which|any)(?![a-z])[a-z ]{0,20}alarm"""),
        )
        private val ALARM_WORDS_CJK = listOf("알람", "깨워", "모닝콜", "アラーム", "目覚まし", "起こして", "闹钟", "鬧鐘", "叫醒")
        private val ALARM_WORDS_EN = Regex("""(?<![a-z])(?:alarms?|wake)(?![a-z])""")

        /** The same for a timer. */
        private val NOT_A_TIMER = listOf(
            Regex("""타이머[를은이도]?\s*(?:좀\s*|다\s*|모두\s*|전부\s*)*(?:꺼|끄|취소|중지|멈|정지|삭제|지워|지우|해제|없애|얼마|몇|확인)"""),
            Regex("""タイマー[をはが]?\s*(?:消|止|解除|キャンセル|削除|オフ)"""),
            Regex("""(?:关闭|取消|删除|關閉|刪除|停止|暂停|暫停)[^,.。，]{0,6}(?:计时|計時|定时)"""),
            Regex("""(?<![a-z])(?:cancel|delete|remove|dismiss|stop|pause|reset|turn off|how much|how long)(?![a-z])[a-z ]{0,20}timer"""),
        )
        private val TIMER_WORDS_CJK = listOf("타이머", "タイマー", "计时", "計時", "定时", "倒计时")
        private val TIMER_WORDS_EN = Regex("""(?<![a-z])(?:timers?|countdown)(?![a-z])""")

        /** Words for "all / many" in the user's request that make a delete bulk ([userAskedBulkDelete]). */
        private val BULK_WORDS_CJK = listOf(
            "전부", "모두", "모든", "싹 ", "싹다", "다 지", "다 삭제", "다 없애", "다 제거", "다 빼", "다지워", "다삭제",
            "全部", "すべて", "全て", "所有",
        )
        private val BULK_WORDS_EN = Regex("""(?<![a-z])(?:all|every|everything|each)(?![a-z])""")

        private val SENSITIVE_FIELD = Regex(
            """카드\s*번호|주민\s*(등록)?\s*번호|보안\s*코드|외국인\s*등록\s*번호|(?<![a-z])(cvc|cvv|card[\s_-]*(number|no)|security[\s_-]*code|ssn)(?![a-z])""",
        )
        /**
         * A field whose name (hint, description or view id) asks for a password, a PIN, a card or ID number, a
         * security code or a one-time code. Screen recording uses it too: what is typed there is never kept.
         */
        internal fun isSecretFieldName(name: String): Boolean =
            name.lowercase().let { PASSWORD_FIELD.containsMatchIn(it) || SENSITIVE_FIELD.containsMatchIn(it) || CODE_FIELD.containsMatchIn(it) }

        private val SEARCH_MARKERS = listOf(
            "검색", "찾기", "search", "query", "url_bar", "location_bar", "omnibox",
            "بحث", "検索", "搜索", "搜尋", "buscar", "pesquisar", "rechercher", "suchen", "खोज", "поиск",
        )
        private const val MAX_WAIT_MS = 5000
        private const val WAIT_SLICE_MS = 100L
        private const val DEFAULT_SWIPE_MS = 300

        /** Swipes shorter than this land as taps, and the risk gate judges them as taps. */
        private const val TAP_SLOP_PX = 24.0
        /** Between the lines of a zigzag: about what a fingertip rubs clear. */
        private const val SCRATCH_GAP_DP = 22
        /** Steps aimed at a point of the picture: in a game or on a canvas the list never shows what they did. */
        private val BY_EYE = setOf("tap", "long_press", "swipe", "pinch", "touch_path")
        internal const val SEE_PICTURE = "(the list cannot show what this did: the picture does)"
        private const val SEE_PICTURE_HEAD = "%s $SEE_PICTURE"
        private val GENERIC_AFFIRMATIVES = listOf(
            "확인", "예", "네", "계속", "동의", "허용", "OK", "Yes", "Continue", "Confirm", "Done", "Accept", "Allow",
            "はい", "確認", "続ける", "同意する", "许可", "許可", "确认", "确定", "確定", "继续", "繼續", "同意", "允许", "允許",
            "موافق", "نعم", "حسنًا", "حسنا", "تأكيد", "متابعة", "السماح", "ठीक है", "हाँ", "हां", "जारी रखें", "पुष्टि करें", "अनुमति दें",
            "ОК", "Да", "Подтвердить", "Продолжить", "Разрешить", "Aceptar", "Confirmar", "Continuar", "Sí", "Sim", "Aceitar", "Permitir",
            "Confirmer", "Continuer", "Accepter", "Oui", "Autoriser", "Conferma", "Continua", "Accetta", "Consenti",
            "Bestätigen", "Weiter", "Ja", "Zulassen", "Doorgaan", "Toestaan", "Potwierdź", "Tak", "Tamam", "Evet", "Onayla", "Devam", "İzin ver",
            "Ya", "Oke", "Lanjutkan", "Konfirmasi", "Izinkan", "Đồng ý", "Xác nhận", "Tiếp tục", "Cho phép", "ตกลง", "ยืนยัน",
        )
        private const val INTERRUPTED = "the user used voice input or touched the screen, so it may have changed and element numbers are stale."
        private val DIRECTIONS = setOf("up", "down", "left", "right")
        private val KEYS = mapOf(
            "back" to GlobalAction.BACK,
            "home" to GlobalAction.HOME,
            "recents" to GlobalAction.RECENTS,
            "notifications" to GlobalAction.NOTIFICATIONS,
            "quick_settings" to GlobalAction.QUICK_SETTINGS,
        )
        private const val STALE = "the screen changed since you read it, so element numbers are stale; choose again on the screen below."

        /** A number with two or more decimals, as coordinates are written. */
        private val DECIMAL = Regex("""-?\d{1,3}\.\d{2,}""")
        private const val MAX_SEEN_DECIMALS = 4000
        private const val COORD_SLACK = 0.0005
        private val TWO_FINGER_TOOLS = setOf("rotate", "two_finger_swipe")
        private val COORDINATE_GESTURES = setOf("swipe", "pinch", "touch_path") + TWO_FINGER_TOOLS
        private val SCREEN_TOOLS = setOf("tap", "long_press", "type_text", "scroll", "batch") + COORDINATE_GESTURES
        /** Tools that act on or read the phone screen; their results carry deviceTool=true. */
        val DEVICE_TOOLS: Set<String> = setOf(
            "tap", "long_press", "type_text", "scroll", "swipe", "pinch", "rotate", "two_finger_swipe", "touch_path", "press_key", "open_app", "open_uri", "batch",
            "get_screen", "screenshot", "wait", "open_route", "run_route",
        )
        /** How long a batch step's target label may take to appear, and how often the screen is re-read. */
        const val TARGET_WAIT_MS = 3000L
        const val TARGET_POLL_MS = 150L

        /**
         * The element labelled [label] on [screen]: an exact label (ignoring case and spacing) before one that
         * contains it, an actionable element before plain text, the first in reading order. Null if none.
         */
        /**
         * [exact] is a replay's search: the label must match one element only, compared as [labelKey] compares, or
         * nothing is found, so a replay stops rather than tap a look-alike ("Ann A" for "Anna", #63).
         */
        fun findLabel(label: String, screen: CompressedScreen, exact: Boolean = false): Int? {
            val want = labelKey(label)
            if (want.isEmpty()) return null
            val hits = screen.fullLabels.entries.filter { if (exact) labelKey(it.value) == want else labelKey(it.value).contains(want) }
            if (exact && hits.size != 1) return null
            return hits.sortedWith(
                compareBy<Map.Entry<Int, String>>(
                    { labelKey(it.value) != want },
                    { screen.elements[it.key]?.isActionable != true },
                ),
            ).firstOrNull()?.key
        }

        /** How labels are compared when a step finds one by name: case and spaces ignored. A route's labels use it too. */
        fun labelKey(t: String) = t.lowercase().replace(SPACES, "")

        private val SPACES = Regex("\\s+")

        /** The first line of a step's result when the screen did not change; %s is the usual line ("OK"). */
        private const val NO_CHANGE_HEAD = "%s (no visible change)"
        /** type_text tapped a search button that opened no single search field; nothing was typed. */
        private const val SEARCH_NO_FIELD = "the element was a search button: it was tapped, but no single search " +
            "field opened, so nothing was typed. Type into the field on the screen below."
        /** The list's text did not change but its pixels moved: its items have no text (a shop's product cards). */
        private const val TEXTLESS_MOVE_HEAD = "%s (the list moved, but its items have no text: see the picture)"
        /** The list's text did not change and its pixels cannot tell (a plain or changing area). */
        private const val UNSURE_MOVE_HEAD = "%s (no text changed: the picture shows whether the list moved)"

        /** A small area moved, but its text reads the same: one long text in a box. */
        private const val PART_MOVE_HEAD = "%s (that part scrolled, though its text reads the same here)"
        private const val UNSURE_PART_HEAD = "%s (the text reads the same: only a screenshot shows whether that part scrolled)"

        private const val PICTURE_FIRST = "ERROR: nothing was touched yet: there was no picture of this screen to aim by. Here it is"

        private const val MAX_SENT_BACK = 3

        /** The share of a known drawing surface that must still have its colour for it to be the same. */
        private const val STILL_THERE = 0.3
        /** In the first line of a drawn stroke that left nothing. */
        internal const val NO_LINE = "NO MARK was left"
        /** A button takes at most one part in this many of the screen; a larger clickable thing is a canvas or a page. */
        private const val SMALL_CONTROL = 20

        private val BATCH_TOOLS = setOf(
            "tap", "long_press", "type_text", "scroll", "swipe", "pinch", "rotate", "two_finger_swipe", "touch_path", "press_key", "open_app", "open_uri", "wait",
        )
    }
}
