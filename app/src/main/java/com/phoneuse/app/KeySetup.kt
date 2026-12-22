package com.phoneuse.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.phoneuse.i18n.tr
import com.phoneuse.service.PhoneUseAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

    data class State(val phase: Phase, val message: String? = null)

    private val _state = MutableStateFlow(State(Phase.IDLE))
    val state: StateFlow<State> = _state.asStateFlow()

    /** The run ended: the next time the app has focus it reads the clipboard. */
    @Volatile
    var awaitingClipboard: Boolean = false
        private set

    /** Asked for while control (the accessibility service) was off: starts as soon as it is on. */
    @Volatile
    var pendingStart: Boolean = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The provider the person had before the run, put back if no key came of it. */
    private class Before(val mode: AuthMode, val compatible: Pair<String, String>)

    /** Google's API keys: "AIza" and 35 more. */
    private val GEMINI_KEY = Regex("""AIza[0-9A-Za-z_\-]{35}""")

    /** How long the run may take before the app stops waiting on it (sign-in by hand included). */
    private const val RUN_LIMIT_MS = 15 * 60_000L

    /** The instruction the button sends: an ordinary task, nothing added to the bot's prompt. */
    fun task(): String = tr(
        """
        Get me a free Gemini API key from Google AI Studio.
        1. Open https://aistudio.google.com/apikey in Chrome.
        2. If Google asks me to sign in, pick an account or create one, hand that part to me and wait. Never type a password or a code yourself.
        3. If AI Studio asks me to accept its terms or shows a welcome screen, ask me before agreeing.
        4. Create a new API key. If it asks for a project, use the default one or create one.
        5. As soon as the new key is on screen, stop. Don't read the key, don't copy it and don't type it anywhere. Hand it to me with exactly: "Tap Copy next to your new key, then tap Done."
        6. After I tap Done, finish with a short "Got it."
        """.trimIndent(),
        """
        Google AI Studio에서 무료 Gemini API 키를 받아 줘.
        1. Chrome에서 https://aistudio.google.com/apikey 를 열어.
        2. Google이 로그인, 계정 선택이나 계정 만들기를 요청하면 그 부분은 나에게 넘기고 기다려. 비밀번호나 코드는 절대 직접 입력하지 마.
        3. AI Studio가 약관 동의나 환영 화면을 보여 주면 동의하기 전에 나에게 물어봐.
        4. 새 API 키를 만들어. 프로젝트를 물으면 기본 프로젝트를 쓰거나 새로 만들어.
        5. 새 키가 화면에 보이면 바로 멈춰. 키를 읽거나 복사하거나 어디에도 입력하지 마. 정확히 이렇게 나에게 넘겨: "새 키 옆의 복사를 누른 다음 완료를 누르세요."
        6. 내가 완료를 누르면 짧게 "받았어요."라고 하고 끝내.
        """.trimIndent(),
    )

    /** True while the run is going or its key is being checked. */
    fun busy(): Boolean = _state.value.phase == Phase.RUNNING || _state.value.phase == Phase.CHECKING

    /**
     * Starts the run. Returns null when it started, or what to tell the person. Control must be on (the caller asks
     * for it first, with Play's disclosure, and sets [pendingStart]).
     */
    suspend fun start(context: Context, settings: SettingsStore): String? {
        if (busy()) return null
        pendingStart = false
        if (!PhoneUseAccessibilityService.connected.value) {
            pendingStart = true
            return tr("Turn on control first, then I'll start.", "먼저 제어를 켜 주세요. 그러면 바로 시작할게요.")
        }
        if (AppGraph.runner.running.value) return tr("Wait for the current task to finish.", "지금 작업이 끝난 뒤에 해 주세요.")
        val before = Before(settings.authMode.first(), settings.compatibleCredentials())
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
        val app = context.applicationContext
        scope.launch { follow(app, settings, before) }
        return null
    }

    /** Waits for the run to end, then brings the app back to take the key from the clipboard. */
    private suspend fun follow(app: Context, settings: SettingsStore, before: Before) {
        try {
            withTimeoutOrNull(RUN_LIMIT_MS) { AppGraph.runner.running.first { !it } }
        } finally {
            HostedPlan.setupRun = false
        }
        awaitingClipboard = true
        // The person decides from here: a key on the clipboard is taken once the app has focus. Until then the
        // provider stays on our AI only if they had nothing else.
        if (before.mode != AuthMode.COMPATIBLE || before.compatible.first != HostedPlan.OPENAI_BASE) pendingRestore = before
        val open = Intent(app, com.phoneuse.ui.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        try {
            // The bound accessibility service lets the app come to the front from the background.
            (PhoneUseAccessibilityService.instance ?: app).startActivity(open)
        } catch (e: Exception) {
            Log.w(TAG, "couldn't bring the app back: ${e.javaClass.simpleName}")
        }
        _state.value = State(Phase.CHECKING)
    }

    @Volatile
    private var pendingRestore: Before? = null

    /**
     * Called when the app gets focus after the run (or the person taps "Paste from clipboard"): reads the copied key,
     * checks it with Google, saves it and switches to it, then clears the clipboard.
     */
    suspend fun takeFromClipboard(context: Context, settings: SettingsStore = AppGraph.settings) {
        awaitingClipboard = false
        _state.value = State(Phase.CHECKING)
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val text = runCatching { clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString() }
            .getOrNull().orEmpty()
        val key = GEMINI_KEY.find(text)?.value
        if (key == null) {
            _state.value = State(
                Phase.NEED_PASTE,
                tr(
                    "I couldn't find your key on the clipboard. In AI Studio, tap Copy next to your key, then come back and tap Paste.",
                    "클립보드에서 키를 찾지 못했어요. AI Studio에서 키 옆의 복사를 누른 뒤 돌아와서 붙여넣기를 눌러 주세요.",
                ),
            )
            return
        }
        val works = runCatching { ModelProviders.listModels(AuthMode.GEMINI, key, AppGraph.http).isNotEmpty() }
        // Google answered and said no (empty list, or a 4xx): not a working key. A network failure is not a no.
        val refused = works.getOrNull() == false || (works.exceptionOrNull() as? com.phoneuse.model.ModelException)?.status?.let { it in 400..499 } == true
        if (refused) {
            _state.value = State(
                Phase.NEED_PASTE,
                tr("Google didn't accept that key. Copy it again in AI Studio, then tap Paste.", "Google이 그 키를 받지 않았어요. AI Studio에서 다시 복사한 뒤 붙여넣기를 눌러 주세요."),
            )
            return
        }
        // Offline (the check failed to run) still saves a key that has Google's shape; a wrong one says so on first use.
        settings.setProviderKey(AuthMode.GEMINI, key)
        settings.setAuthMode(AuthMode.GEMINI)
        pendingRestore = null
        // The key no longer sits where any app can paste it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { clipboard?.clearPrimaryClip() }
        _state.value = State(Phase.DONE, tr("Your free Gemini key is saved and working.", "무료 Gemini 키를 저장했고 잘 작동해요."))
    }

    /** The person went to copy the key by hand: it is read when the app has focus again. */
    fun readOnReturn() {
        awaitingClipboard = true
    }

    /** The person gave up on the key (closed the dialog without one): their old provider comes back. */
    suspend fun dismiss(settings: SettingsStore = AppGraph.settings) {
        awaitingClipboard = false
        pendingRestore?.let { restore(settings, it) }
        pendingRestore = null
        _state.value = State(Phase.IDLE)
    }

    private suspend fun restore(settings: SettingsStore, before: Before) {
        // Back to what they had; a person who had nothing set up stays on our AI (the free tries).
        if (before.mode == AuthMode.COMPATIBLE && before.compatible.first.isNotEmpty() && before.compatible.first != HostedPlan.OPENAI_BASE) {
            settings.saveCompatibleServer(before.compatible.first, before.compatible.second)
        }
        val hadKey = before.mode != AuthMode.COMPATIBLE && ModelProviders.secretName(before.mode)?.let { settings.providerKey(before.mode).first().isNotBlank() } != false
        if (hadKey || before.mode == AuthMode.COMPATIBLE && before.compatible.first.isNotEmpty()) settings.setAuthMode(before.mode)
    }

    private const val TAG = "KeySetup"
}
