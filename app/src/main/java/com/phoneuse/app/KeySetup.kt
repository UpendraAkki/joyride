package com.phoneuse.app

import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.Log
import com.phoneuse.auth.KeyShapes
import com.phoneuse.i18n.tr
import com.phoneuse.live.LiveVoice
import com.phoneuse.model.ModelException
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.stats.Fact
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Step
import com.phoneuse.stats.Via
import com.phoneuse.stats.Why
import com.phoneuse.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Get it for me": the bot fetches the person's free Gemini key. It runs one ordinary task on our AI (a setup run,
 * which never uses a demo task) with the instruction in [task]: open AI Studio in Chrome, hand sign-in to the person,
 * create a key, and stop with "Tap Copy, then Done". The key is never seen by any model: text that looks like a key
 * is hidden from the screen the model reads, and no picture of that screen is sent (TreeCompressor, ToolExecutor).
 * When the run ends the app comes back to the front, takes the key from the clipboard (Android lets only the
 * focused app read it), checks it with Google, saves it encrypted, switches to it, and clears the clipboard.
 */
object KeySetup {
    enum class Phase { IDLE, RUNNING, CHECKING, DONE, NEED_PASTE, FAILED }

    /** [preview] is the key found, as it may be shown: its two ends ([KeyShapes.masked]). */
    data class State(val phase: Phase, val message: String? = null, val preview: String? = null)

    private val _state = MutableStateFlow(State(Phase.IDLE))
    val state: StateFlow<State> = _state.asStateFlow()

    private val _asked = MutableStateFlow(false)

    /** Someone tapped "Get my free key" somewhere in the app: the sheet that explains and starts it is open. */
    val asked: StateFlow<Boolean> = _asked.asStateFlow()

    /** The first run shows the whole set-up on its own page, so the sheet over the app stays away. */
    val inline = MutableStateFlow(false)

    /** Opens the set-up sheet. */
    fun ask() {
        _asked.value = true
    }

    /** The run ended: the next time the app has focus it reads the clipboard. */
    @Volatile
    var awaitingClipboard: Boolean = false
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** How the key gets here, for the counting: fetched together, copied by the person alone, or typed. */
    @Volatile
    private var via = Via.GUIDE

    /** What the person had before the run: our AI takes its place meanwhile. */
    private class Before(
        val mode: AuthMode,
        /** It was there to work with. Who had nothing yet keeps our AI, and with it the free tasks. */
        val worked: Boolean,
        /** A server of their own, in use or not; null without one. */
        val server: Server?,
    )

    private class Server(val baseUrl: String, val key: String, val model: String)

    /** How long the run may take before it is ended (sign-in by hand included). */
    private const val RUN_LIMIT_MS = 15 * 60_000L

    /** How long a stopped run has to come to its end. */
    private const val STOP_LIMIT_MS = 20_000L

    /** The instruction the button sends: an ordinary task, nothing added to the bot's prompt. */
    fun task(): String = tr(
        """
        Get me a free Gemini API key from Google AI Studio.
        1. Open https://aistudio.google.com/apikey in Chrome.
        2. If Google asks me to sign in, pick an account or create one, hand that part to me and wait. Never type a password or a code yourself.
        3. If AI Studio asks me to accept its terms or shows a welcome screen, ask me before agreeing.
        4. If a key is already listed (a new account gets one by itself), use that one: open it so its Copy button shows. If there is none, tap Create API key; if it asks for a project, use the default one or create one.
        5. As soon as a key and its Copy button are on screen, stop. Don't read the key, don't copy it and don't type it anywhere. Hand it to me with exactly: "Tap Copy next to your key, then tap Done."
        6. After I tap Done, finish with a short "Got it."
        """.trimIndent(),
        """
        Google AI Studio에서 무료 Gemini API 키를 받아 줘.
        1. Chrome에서 https://aistudio.google.com/apikey 를 열어.
        2. Google이 로그인, 계정 선택이나 계정 만들기를 요청하면 그 부분은 나에게 넘기고 기다려. 비밀번호나 코드는 절대 직접 입력하지 마.
        3. AI Studio가 약관 동의나 환영 화면을 보여 주면 동의하기 전에 나에게 물어봐.
        4. 이미 키가 있으면(새 계정에는 자동으로 하나 생겨) 그 키를 열어서 복사 버튼이 보이게 해. 없으면 API 키 만들기를 눌러. 프로젝트를 물으면 기본 프로젝트를 쓰거나 새로 만들어.
        5. 키와 복사 버튼이 화면에 보이면 바로 멈춰. 키를 읽거나 복사하거나 어디에도 입력하지 마. 정확히 이렇게 나에게 넘겨: "키 옆의 복사를 누른 다음 완료를 누르세요."
        6. 내가 완료를 누르면 짧게 "받았어요."라고 하고 끝내.
        """.trimIndent(),
    )

    /** True while the run is going or its key is being checked. */
    fun busy(): Boolean = _state.value.phase == Phase.RUNNING || _state.value.phase == Phase.CHECKING

    /**
     * Starts the run. Returns null when it started, or what to tell the person. Control must be on (the caller goes
     * through ControlGate, which asks for it with Play's disclosure).
     */
    suspend fun start(context: Context, settings: SettingsStore): String? {
        if (busy()) return null
        if (!PhoneUseAccessibilityService.connected.value) return tr("Turn on control first, then I'll start.", "먼저 제어를 켜 주세요. 그러면 바로 시작할게요.")
        if (AppGraph.runner.running.value) return tr("Wait for the current task to finish.", "지금 작업이 끝난 뒤에 해 주세요.")
        val (url, key) = settings.compatibleCredentials()
        val before = Before(
            settings.authMode.first(), worked = AppGraph.runner.resolveBackend() != null,
            server = if (url.isEmpty() || HostedPlan.isHosted(url)) null else Server(url, key, settings.compatibleModel()),
        )
        // Our AI runs the setup: the token comes from the server the first time, then the provider points at it.
        HostedPlan.startTrial(context, settings)?.let { return it }
        HostedPlan.setupRun = true
        _state.value = State(Phase.RUNNING)
        val started = AppGraph.runner.send(null, task(), Source.APP)
        if (!started) {
            HostedPlan.setupRun = false
            restore(settings, before)
            _state.value = State(Phase.IDLE)
            return tr("Couldn't start. Try again in a moment.", "시작하지 못했어요. 잠시 뒤 다시 해 주세요.")
        }
        _asked.value = false
        via = Via.GUIDE
        // They are about to sign in: nothing listens to that.
        LiveVoice.turnOff()
        Stats.count(Step.KEY_GUIDE_STARTED)
        val app = context.applicationContext
        scope.launch { follow(app, settings, before) }
        return null
    }

    /** Stops a set-up that is running; what was copied by then is still taken. */
    fun stop() {
        if (_state.value.phase == Phase.RUNNING) AppGraph.runner.stop()
    }

    /** Waits for the run to end, then brings the app back to take the key from the clipboard. */
    private suspend fun follow(app: Context, settings: SettingsStore, before: Before) {
        try {
            if (withTimeoutOrNull(RUN_LIMIT_MS) { AppGraph.runner.running.first { !it } } == null) {
                // Nobody came back to it. It ends here: left running, its next calls would be tasks like any others.
                AppGraph.runner.stop()
                withTimeoutOrNull(STOP_LIMIT_MS) { AppGraph.runner.running.first { !it } }
            }
        } finally {
            HostedPlan.setupRun = false
        }
        finished = AppGraph.runner.lastRun.value?.outcome == RunOutcome.FINISHED
        awaitingClipboard = true
        // The person decides from here: a key on the clipboard is taken once the app has focus. What they had
        // before comes back when they go on without one.
        pendingRestore = before
        _state.value = State(Phase.CHECKING)
        // Still in front (the run ended before it left the app): no focus change will come, so the key is read now.
        if (MainActivity.focused) {
            takeFromClipboard(app, settings)
            return
        }
        try {
            // The bound accessibility service lets the app come to the front from the background.
            MainActivity.front(PhoneUseAccessibilityService.instance ?: app)
        } catch (e: Exception) {
            Log.w(TAG, "couldn't bring the app back: ${e.javaClass.simpleName}")
        }
    }

    /** Whether the last set-up run got to its end; when it didn't, a missing key is no fault of the person's. */
    @Volatile
    private var finished = true

    @Volatile
    private var pendingRestore: Before? = null

    /** When the last thing looked at was copied (the clipboard's own time). */
    @Volatile
    private var seen = 0L

    private fun copiedAt(clipboard: ClipboardManager?): Long =
        runCatching { clipboard?.primaryClipDescription?.timestamp }.getOrNull() ?: 0L

    /**
     * Whether something was copied since the last look, so that one more is worth it. It asks for the time only: Android
     * tells the person about every real look at what they copied.
     */
    fun copiedSince(context: Context): Boolean = copiedAt(context.getSystemService(ClipboardManager::class.java)) > seen

    /**
     * Called when the app gets focus after the run (or the person taps Paste): reads the copied key, checks it with
     * Google, saves it and switches to it, then clears the clipboard. Read here and now (Android lets only the focused
     * app read it); the check goes on by itself, also when the screen that asked is gone.
     */
    fun takeFromClipboard(context: Context, settings: SettingsStore = AppGraph.settings) {
        awaitingClipboard = false
        _state.value = State(Phase.CHECKING)
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        seen = copiedAt(clipboard)
        val text = runCatching { clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() }
            .getOrNull().orEmpty()
        scope.launch {
            // The key no longer sits where any app can paste it.
            if (save(text, settings) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { clipboard?.clearPrimaryClip() }
        }
    }

    /** The person copied the key themselves and says so. */
    fun paste(context: Context, settings: SettingsStore = AppGraph.settings) {
        via = Via.COPIED
        takeFromClipboard(context, settings)
    }

    /** A key the person typed or pasted into the box themselves: checked and saved the same way. */
    fun takeTyped(text: String, settings: SettingsStore = AppGraph.settings) {
        via = Via.TYPED
        awaitingClipboard = false
        _state.value = State(Phase.CHECKING)
        scope.launch { save(text, settings) }
    }

    /** Checks the key in [text] with Google and saves it. False when there is none, or Google refused it. */
    private suspend fun save(text: String, settings: SettingsStore): Boolean {
        val key = KeyShapes.geminiKey(text)
        if (key == null) {
            Stats.count(Step.KEY_FAILED, Fact.via(via), Fact.why(if (finished) Why.NO_KEY else Why.NOT_FINISHED))
            _state.value = when {
                via == Via.TYPED -> State(
                    Phase.NEED_PASTE,
                    tr("That doesn't look like a Gemini key. It is long and starts with AQ. or AIza.", "Gemini 키가 아닌 것 같아요. 키는 길고 AQ. 또는 AIza로 시작해요."),
                )
                finished -> State(
                    Phase.NEED_PASTE,
                    tr(
                        "I couldn't find a copied key. In AI Studio, tap Copy next to your key, then come back here.",
                        "복사된 키를 찾지 못했어요. AI Studio에서 키 옆의 복사를 누른 뒤 여기로 돌아와 주세요.",
                    ),
                )
                else -> State(
                    Phase.FAILED,
                    tr(
                        "I couldn't get all the way there. Open AI Studio, tap Copy next to your key and come back: I'll do the rest.",
                        "끝까지 가지 못했어요. AI Studio를 열어 키 옆의 복사를 누르고 돌아오면 나머지는 제가 할게요.",
                    ),
                )
            }
            finished = true
            return false
        }
        Stats.count(Step.KEY_PASTED, Fact.via(via))
        val preview = KeyShapes.masked(key)
        _state.value = State(Phase.CHECKING, preview = preview)
        var answer = tryKey(key)
        // Google can take a few seconds to switch a brand-new key on, and refuses it until then.
        for (wait in NEW_KEY_WAITS_MS) {
            if (answer != Answer.REFUSED) break
            delay(wait)
            answer = tryKey(key)
        }
        if (answer == Answer.REFUSED) {
            Stats.count(Step.KEY_FAILED, Fact.via(via), Fact.why(Why.KEY_REFUSED))
            _state.value = State(
                Phase.NEED_PASTE,
                if (via == Via.TYPED) tr("Google didn't accept that key. Is every letter right?", "Google이 그 키를 받지 않았어요. 글자가 모두 맞는지 확인해 주세요.")
                else tr("Google didn't accept that key. Copy it again in AI Studio, then come back here.", "Google이 그 키를 받지 않았어요. AI Studio에서 다시 복사한 뒤 여기로 돌아와 주세요."),
            )
            return false
        }
        // Offline (the check failed to run) still saves a key that has Google's shape; a wrong one says so on first use.
        settings.setProviderKey(AuthMode.GEMINI, key)
        settings.setAuthMode(AuthMode.GEMINI)
        // Their own server isn't in use now, but it is still theirs.
        pendingRestore?.server?.let { settings.saveCompatibleServer(it.baseUrl, it.key, it.model) }
        pendingRestore = null
        Stats.count(Step.KEY_SAVED, Fact.via(via))
        _state.value = State(Phase.DONE, tr("Your key is saved and working.", "키를 저장했고 잘 작동해요."), preview)
        return true
    }

    private enum class Answer { WORKS, REFUSED, UNKNOWN }

    /** Lists the models with [key]: Google's own word on whether it works. */
    private suspend fun tryKey(key: String): Answer = try {
        if (ModelProviders.listModels(AuthMode.GEMINI, key, AppGraph.http).isNotEmpty()) Answer.WORKS else Answer.REFUSED
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A 4xx is a no, except "too many requests"; a network failure is no answer at all.
        val status = (e as? ModelException)?.status
        if (status != null && status in 400..499 && status != 429) Answer.REFUSED else Answer.UNKNOWN
    }

    private val NEW_KEY_WAITS_MS = listOf(2_000L, 4_000L, 8_000L)

    /** The person went to copy the key by hand: it is read when the app has focus again. */
    fun readOnReturn() {
        via = Via.COPIED
        awaitingClipboard = true
    }

    /** The sheet was closed: after a key was saved, or without one, and then the person's old provider comes back. */
    suspend fun dismiss(settings: SettingsStore = AppGraph.settings) {
        _asked.value = false
        startOver(settings)
    }

    /** Back to the offer, with what they had before: they want it fetched after all. */
    suspend fun startOver(settings: SettingsStore = AppGraph.settings) {
        awaitingClipboard = false
        pendingRestore?.let { restore(settings, it) }
        pendingRestore = null
        _state.value = State(Phase.IDLE)
    }

    /** Back to what worked before. Who had nothing that did stays on our AI, with what is left of the free tasks. */
    private suspend fun restore(settings: SettingsStore, before: Before) {
        if (!before.worked) return
        before.server?.let { settings.saveCompatibleServer(it.baseUrl, it.key, it.model) }
        settings.setAuthMode(before.mode)
    }

    private const val TAG = "KeySetup"
}
