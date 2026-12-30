package com.phoneuse.live

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import com.phoneuse.app.AppGraph
import com.phoneuse.app.ChatCard
import com.phoneuse.app.ChatUserGate
import com.phoneuse.app.ReadAloud
import com.phoneuse.app.said
import com.phoneuse.app.tell
import com.phoneuse.assist.AssistSender
import com.phoneuse.assist.AssistSession
import com.phoneuse.assist.SubmitResult
import com.phoneuse.i18n.tr
import com.phoneuse.overlay.DockCard
import com.phoneuse.overlay.OverlayUserGate
import com.phoneuse.overlay.UserHands
import com.phoneuse.risk.RiskCategory
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.voice.VoiceError
import com.phoneuse.voice.VoicePhase
import com.phoneuse.voice.VoiceRecognizer
import com.phoneuse.voice.speechLanguageTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Live mode: the phone keeps listening, hands-free, also while a task runs. Whatever is said becomes a new task,
 * or an instruction or an answer for the task that is running. It uses the phone's own speech recognition, so it
 * costs nothing and works with every AI provider. It never talks back: what it heard and what it is doing are
 * shown on the control bar.
 *
 * Other apps are asked to be quiet when it is turned on, as for a call; what they played goes on when it ends. The
 * microphone is closed while the phone itself plays sound (a video the agent opened), during a call and behind the
 * lock screen, so nothing the phone plays, no one on the phone and nobody near a phone left on a table can give it an
 * instruction. "Stop" and "wait" act at once, before anything else said. A message shown with its text and recipient
 * can be sent with a spoken "yes"; everything else that needs an OK (paying, security, deleting) stays a tap.
 */
object LiveVoice {
    private const val TAG = "LiveVoice"
    private const val TICK_MS = 120L

    /** A second tap sooner than this is a finger that bounced, not a change of mind. */
    private const val BOUNCE_MS = 350L

    /** The pill comes up once it is wanted this long: not for the moment between a task's end and the chat. */
    private const val PILL_AFTER_MS = 350L
    private const val WAIT_SECONDS = 30

    /** Quiet after the last word that ends a sentence, where the recognizer does not tell. */
    private const val OTHER_PAUSE_SECONDS = 2
    private const val NOTICE_MS = 2500L

    /** How long the task holds still for someone who began with "stop", "wait" or "no", while they finish. */
    private const val HOLD_STILL_MS = 2_500L

    /** A "yes" sooner than this after a card came up was not about it. */
    private const val CARD_SEEN_MS = 1_200L
    private const val LOCK_EVERY_MS = 1_000L

    /** After "stop", how long the next words still go on in the stopped task's chat, without a "yes" first. */
    private const val AFTER_STOP_MS = 15_000L

    private val main = Handler(Looper.getMainLooper())
    private val _on = MutableStateFlow(false)
    val on: StateFlow<Boolean> = _on.asStateFlow()

    /** What is being heard right now, word by word; empty between sentences. */
    private val _heard = MutableStateFlow("")
    val heard: StateFlow<String> = _heard.asStateFlow()

    /** How loud the voice is, 0..1, for the waveform. */
    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level.asStateFlow()

    /** True while the microphone is open (not while the phone plays sound). */
    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening.asStateFlow()

    /** A short line for the user ("Stopped", "Say yes or no"); empty when there is none. */
    private val _notice = MutableStateFlow("")
    val notice: StateFlow<String> = _notice.asStateFlow()

    /** Something was said and is waiting for the pause to end: [startNow] sends it at once. */
    private val _pending = MutableStateFlow(false)
    val pending: StateFlow<Boolean> = _pending.asStateFlow()

    /** The microphone is closed because the phone itself is playing sound. */
    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _inCall = MutableStateFlow(false)

    /** Paused for a call, and not for some other sound. */
    val inCall: StateFlow<Boolean> = _inCall.asStateFlow()

    /**
     * The chat on the app's own screen, while it shows what Live hears (LiveDock): what is said there goes into that
     * chat like typed text, and the answer comes back to it. False when it could not take the words. The pill over
     * other apps stays away meanwhile.
     */
    @Volatile
    var chat: ((String) -> Boolean)? = null

    /** [chat], while the app is in front. */
    private fun shownChat(): ((String) -> Boolean)? = chat?.takeIf { AppGraph.uiVisible.value }

    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The words the recognizer should expect ([expectedWords]); null until they were read once. */
    @Volatile
    private var words: List<String>? = null

    private var recognizer: VoiceRecognizer? = null
    private var ear = LiveEar()
    private var turnedAt = 0L
    private var focus: AudioFocusRequest? = null

    /** Where the sound of the phone is asked about, from the first time Live is on. */
    private var sounds: AudioManager? = null
    private var pillWantedAt = 0L
    private var noticeUntil = 0L
    private var pill: android.view.View? = null
    private var pillLabel: TextView? = null
    private var pillStart: android.view.View? = null

    /**
     * What the person is saying, joined across their pauses; it goes as one instruction once they have finished (see
     * [Utterance]). Start on the pill sends it at once; nothing has to be tapped.
     */
    private val utterance = Utterance()

    /**
     * The chat of a task just stopped by voice. Words said right after a "stop" are the new instruction: they run at
     * once in that chat, which keeps the steps the stopped task took as context.
     */
    private var stoppedChat: Long? = null
    private var stoppedUntil = 0L
    private var pillText = ""

    private var locked = false
    private var lockReadAt = 0L

    /** The approval last seen on screen and since when, so a word said just before it is no answer to it. */
    private var cardKey: String? = null
    private var cardAt = 0L

    /**
     * Reads the app names Live should expect. It opens every installed app's label, so it runs in the background, and
     * early (when the Live button first shows): turning Live on then never waits for it.
     */
    fun prepare(context: Context) {
        if (words != null) return
        val app = context.applicationContext
        background.launch { words = expectedWords(app) }
    }

    fun toggle(context: Context) {
        if (_on.value) turnOff() else turnOn(context)
    }

    fun turnOn(context: Context): Unit = onMain {
        if (_on.value || bounced()) return@onMain
        val service = PhoneUseAccessibilityService.instance
        if (service == null) {
            Toast.makeText(context.applicationContext, AssistSender.NO_SERVICE, Toast.LENGTH_SHORT).show()
            return@onMain
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            runCatching {
                context.startActivity(Intent(context, MicPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return@onMain
        }
        // Lit at once; the microphone opens as soon as the expected words are known, which is usually right now.
        _on.value = true
        turnedAt = SystemClock.uptimeMillis()
        ear = LiveEar()
        pillWantedAt = 0L
        // Music and videos stop for them to speak, and go on when Live ends.
        takeFocus(service)
        com.phoneuse.stats.Stats.count(com.phoneuse.stats.Step.LIVE_STARTED)
        val known = words
        val app = service.applicationContext
        background.launch {
            // Read again each time: an app installed since then has a name too.
            val fresh = expectedWords(app)
            words = fresh
            if (known == null) main.post { listen(fresh) }
        }
        if (known != null) listen(known)
    }

    /** Opens the microphone; nothing when Live was turned off meanwhile. */
    private fun listen(expected: List<String>) {
        if (!_on.value || recognizer != null) return
        val service = PhoneUseAccessibilityService.instance ?: return end()
        recognizer = VoiceRecognizer(service, onText = ::onText, onPartial = {}, onInterrupted = {}, onAudioActivity = {}).also {
            it.biasing = expected
        }
        sounds?.registerAudioPlaybackCallback(playback, main)
        // One microphone, open from here on: it does not go off and on between sentences.
        com.phoneuse.voice.SpeechMic.hold(true)
        main.post(tick)
    }

    /** Something began or stopped playing: looked at now, not at the next tick, so nothing of it is heard. */
    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            if (!_on.value || recognizer == null) return
            main.removeCallbacks(tick)
            main.post(tick)
        }
    }

    private fun takeFocus(context: Context) {
        dropFocus()
        val audio = context.applicationContext.getSystemService(AudioManager::class.java) ?: return
        sounds = audio
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            // Whoever plays next was asked to: it is not fought over. While it sounds, the microphone is closed.
            .setOnAudioFocusChangeListener({ change -> if (change == AudioManager.AUDIOFOCUS_LOSS) focus = null }, main)
            .build()
        if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = request
    }

    private fun dropFocus() {
        focus?.let { sounds?.abandonAudioFocusRequest(it) }
        focus = null
    }

    /** Quiets what is playing, so they can speak now. */
    private fun talkNow() {
        val service = PhoneUseAccessibilityService.instance ?: return
        if (_on.value && _paused.value && !_inCall.value) takeFocus(service)
    }

    private fun bounced(): Boolean = SystemClock.uptimeMillis() - turnedAt < BOUNCE_MS

    /** The person's tap. */
    fun turnOff(): Unit = onMain { if (!bounced()) end() }

    private fun end() {
        if (!_on.value) return
        _on.value = false
        turnedAt = SystemClock.uptimeMillis()
        main.removeCallbacks(tick)
        sounds?.unregisterAudioPlaybackCallback(playback)
        com.phoneuse.voice.SpeechMic.hold(false)
        dropFocus()
        utterance.clear()
        recognizer?.destroy()
        recognizer = null
        _heard.value = ""
        _level.value = 0f
        _listening.value = false
        _notice.value = ""
        _pending.value = false
        _paused.value = false
        hidePill()
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (!_on.value) return
            val service = PhoneUseAccessibilityService.instance
            val r = recognizer
            if (service == null || r == null) {
                end()
                return
            }
            runCatching { step(service, r) }.onFailure { Log.w(TAG, "live step failed", it) }
            main.postDelayed(this, if (locked) LOCK_EVERY_MS else TICK_MS)
        }
    }

    /**
     * Listens for the next sentence. The downloaded voice ends it by itself; Google's recognizer, which would close and
     * open the microphone with a beep every two seconds of quiet, is asked for one long session instead.
     */
    private fun open(r: VoiceRecognizer) {
        val tag = languageTag()
        r.start(tag, WAIT_SECONDS, if (r.hearsItself(tag)) VoiceRecognizer.SERVICE_PAUSE else OTHER_PAUSE_SECONDS)
    }

    private fun step(service: PhoneUseAccessibilityService, r: VoiceRecognizer) {
        val now = SystemClock.uptimeMillis()
        val state = r.state.value
        if (behindLock(service, now)) {
            if (state.active) r.cancel()
            com.phoneuse.voice.SpeechMic.drop()
            utterance.clear()
            ear.rest(now, LiveEar.AFTER_MS)
            _heard.value = ""
            _level.value = 0f
            _listening.value = false
            _pending.value = false
            hidePill()
            return
        }
        val card = approval(service)
        if (card?.key != cardKey) {
            cardKey = card?.key
            cardAt = now
        }
        val audio = service.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // Some recognizers switch to the communication mode themselves: only a call that was there first counts.
        val inCall = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_RINGTONE ||
            audio.mode == AudioManager.MODE_IN_COMMUNICATION && !state.active
        val sound = ReadAloud.speaking.value || audio.isMusicActive || inCall || talks(audio)
        when (ear.hear(now, sound, state.partial, state.phase == VoicePhase.LISTENING, state.phase == VoicePhase.STARTING)) {
            LiveEar.Mic.CLOSE -> {
                if (state.active) {
                    r.cancel()
                    // Their own words from before the sound still count.
                    if (!inCall) ear.saidBefore.takeIf { it.isNotBlank() }?.let { utterance.add(it, now) }
                }
                com.phoneuse.voice.SpeechMic.drop()
            }
            LiveEar.Mic.MAY_OPEN -> when (state.phase) {
                VoicePhase.IDLE -> open(r)
                VoicePhase.ERROR -> when (state.error) {
                    VoiceError.PERMISSION, VoiceError.UNAVAILABLE, VoiceError.LANGUAGE -> {
                        Toast.makeText(service, state.error?.message, Toast.LENGTH_LONG).show()
                        end()
                        return
                    }
                    // Nobody spoke for a while: it listens on at once, or the next words are lost.
                    VoiceError.NO_MATCH -> {
                        r.clearError()
                        open(r)
                    }
                    else -> {
                        r.clearError()
                        ear.rest(now, 500L)
                    }
                }
                else -> Unit
            }
            LiveEar.Mic.KEEP, LiveEar.Mic.REST -> Unit
        }
        val face = ear.face(now, inCall)
        val now2 = r.state.value
        _level.value = if (now2.listening) now2.level else 0f
        _listening.value = face == LiveEar.Face.LISTENING
        _paused.value = face == LiveEar.Face.PAUSED
        // Kept while the pause ends, so the reason does not change under the reader.
        if (sound || face != LiveEar.Face.PAUSED) _inCall.value = inCall
        if (_notice.value.isNotEmpty() && now >= noticeUntil) _notice.value = ""
        val speaking = now2.partial.isNotBlank()
        // They are talking again: a notice ("go ahead…", "stopped…") gives way to their words.
        if (speaking) _notice.value = ""
        if (speaking && AppGraph.runner.running.value && LiveRouter.holdsBack(now2.partial)) UserHands.hold(HOLD_STILL_MS)
        if (utterance.shouldPrompt(now, speaking)) {
            val line = tr("Go ahead, I'm still listening…", "계속 말씀하세요, 듣고 있어요…")
            note(line, Utterance.HOLD_MS - Utterance.PROMPT_MS)
            // During a task it goes on the cursor's card, where the person is looking.
            if (AppGraph.runner.running.value) service.overlay?.state?.update { said(it, line) }
        }
        if (utterance.done(now, speaking)) dispatch(service, utterance.take())
        val saying = listOf(utterance.text, now2.partial).filter { it.isNotBlank() }.joinToString(" ")
        _heard.value = saying
        _pending.value = !utterance.isEmpty
        // One place at a time: the control bar during a task, the app's own Live button while it is in front.
        val wanted = !AppGraph.runner.running.value && shownChat() == null
        if (!wanted) pillWantedAt = 0L else if (pillWantedAt == 0L) pillWantedAt = now
        showPill(
            service,
            visible = wanted && now - pillWantedAt >= PILL_AFTER_MS,
            ask = !utterance.isEmpty,
            text = when {
                _notice.value.isNotEmpty() && !speaking -> _notice.value
                saying.isNotBlank() -> saying
                face == LiveEar.Face.PAUSED && _inCall.value -> tr("Paused during your call", "통화 중에는 멈춤")
                face == LiveEar.Face.PAUSED -> tr("Sound is playing. Tap to talk", "소리가 나고 있어요. 눌러서 말하기")
                face == LiveEar.Face.OPENING -> tr("One moment…", "잠깐만요…")
                else -> tr("Listening… say what to do", "듣는 중… 할 일을 말해 주세요")
            },
        )
    }

    /** Someone else's voice from the phone that is no music: directions, or a screen reader. */
    private fun talks(audio: AudioManager): Boolean = audio.activePlaybackConfigurations.any {
        it.audioAttributes.usage == AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE ||
            it.audioAttributes.usage == AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY
    }

    private fun note(text: String, ms: Long = NOTICE_MS) {
        _notice.value = text
        noticeUntil = SystemClock.uptimeMillis() + ms
    }

    /** Names the recognizer should expect: the apps on this phone, and the words that control Live. */
    private fun expectedWords(context: Context): List<String> = runCatching {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = context.packageManager.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(context.packageManager).toString().trim() }
            .filter { it.length in 2..30 }
            .distinct()
        listOf("stop", "wait", "carry on", "cancel", "stop listening", "yes", "no", "send it", "open", "search for", "scroll down", "go back") + apps
    }.getOrDefault(emptyList())

    /** The phone is locked: whoever is near it may not be its owner, and nobody sees what it hears. */
    private fun behindLock(service: Context, now: Long): Boolean {
        if (now - lockReadAt >= LOCK_EVERY_MS) {
            lockReadAt = now
            locked = service.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        }
        return locked
    }

    /** The approval waiting on the screen, over an app or in the chat, and how to answer it. */
    private class Approval(val key: String, val category: RiskCategory, val timed: Boolean, val answer: (Boolean) -> Unit)

    private fun approval(service: PhoneUseAccessibilityService): Approval? {
        val overlay = service.overlay
        (overlay?.state?.value?.card as? DockCard.Confirm)?.let { c ->
            return Approval("dock ${c.id}", c.category, c.alarm != null) { yes ->
                overlay?.onCardResult?.invoke(c.id, if (yes) OverlayUserGate.CONFIRM_YES else OverlayUserGate.CONFIRM_NO)
            }
        }
        val gate = AppGraph.runner.chatGate
        return (gate.card.value as? ChatCard.Confirm)?.let { c ->
            Approval("chat ${c.id}", c.category, c.alarm != null) { yes ->
                gate.answer(c.id, if (yes) ChatUserGate.CONFIRM_YES else ChatUserGate.CONFIRM_NO)
            }
        }
    }

    /**
     * Whether [text] answered the approval on screen. "No" always does. "Yes" does for a message only, which the card
     * shows with its recipient, and only when it was clearly heard and the card had been there to read.
     */
    private fun answered(card: Approval, text: String): Boolean {
        val yes = LiveRouter.sendIt(text) ?: return false
        utterance.clear()
        UserHands.handBack()
        val confidence = recognizer?.lastConfidence ?: 0f
        when {
            !yes -> card.answer(false)
            card.category != RiskCategory.SEND || card.timed ->
                note(tr("This one needs your finger. Tap the button if you want it", "이건 직접 눌러 주셔야 해요. 원하시면 버튼을 눌러 주세요"))
            SystemClock.uptimeMillis() - cardAt < CARD_SEEN_MS || confidence > 0f && confidence < LiveRouter.MIN_CONFIDENCE ->
                note(tr("Say “yes” to send it, or “no”", "보내려면 “네”, 아니면 “아니요”라고 해 주세요"))
            else -> card.answer(true)
        }
        return true
    }

    /** One piece of speech, ended by a pause: "stop", "wait" and "stop listening" act at once; anything else is gathered. */
    private fun onText(text: String) {
        val service = PhoneUseAccessibilityService.instance ?: return
        val runner = AppGraph.runner
        val heard = LiveRouter.route(text)
        val card = approval(service)
        if (card != null && heard != LiveRouter.Heard.Stop && heard != LiveRouter.Heard.Off && answered(card, text)) return
        when (heard) {
            null -> Unit
            LiveRouter.Heard.Wait, LiveRouter.Heard.GoOn -> when {
                // "No" and "go ahead" are answers to a question, and words like any others when nothing is going on.
                !runner.running.value || asking(service) -> utterance.add(text, SystemClock.uptimeMillis(), recognizer?.waitsForEnd == true)
                heard == LiveRouter.Heard.Wait -> {
                    utterance.clear()
                    UserHands.hold(UserHands.WAIT_MS, show = true)
                }
                else -> {
                    utterance.clear()
                    UserHands.handBack()
                }
            }
            LiveRouter.Heard.Off -> {
                utterance.clear()
                end()
            }
            LiveRouter.Heard.Stop -> {
                utterance.clear()
                if (runner.running.value) {
                    stoppedChat = runner.activeConversation.value
                    stoppedUntil = SystemClock.uptimeMillis() + AFTER_STOP_MS
                    runner.stop()
                    note(tr("Stopped. What should I do instead?", "멈췄어요. 대신 뭘 할까요?"))
                }
            }
            is LiveRouter.Heard.Say -> {
                // Background talk the recognizer was unsure of is not part of what the person says.
                val confidence = recognizer?.lastConfidence
                if (confidence != null && confidence > 0f && confidence < LiveRouter.MIN_CONFIDENCE) return
                utterance.add(text, SystemClock.uptimeMillis(), recognizer?.waitsForEnd == true)
            }
        }
    }

    /**
     * What the person said, once they finished. During a task it answers an open question or becomes the task's new
     * instruction, which comes first (see AgentRunner.steer); otherwise it starts a task at once: in the chat of a task
     * just stopped by voice (which keeps what it did), or a new one.
     */
    private fun dispatch(service: PhoneUseAccessibilityService, text: String) {
        if (text.isBlank()) return
        val runner = AppGraph.runner
        // Whatever they wanted to say is said: the task goes on with it.
        UserHands.handBack()
        val shown = shownChat()
        val stopped = stoppedChat?.takeIf { SystemClock.uptimeMillis() < stoppedUntil }
        // "Continue" is enough where there is something to go on with: the chat on screen, or a task just stopped.
        val goesOn = (shown != null || stopped != null) && LiveRouter.route(text) == LiveRouter.Heard.GoOn
        if (!goesOn && !asking(service) && !LiveRouter.clear(text, null)) {
            // One stray word is never a task, but silence would look broken to someone who meant it.
            note(tr("Say a little more, like “open YouTube”", "조금 더 말해 주세요. 예: “유튜브 열어 줘”"))
            return
        }
        if (runner.running.value) {
            // While something waits for an OK, only words about it count ("no, to Anna"): talk in the room is neither
            // an answer nor an instruction.
            approval(service)?.takeUnless { LiveRouter.corrects(text) }?.let { open ->
                note(
                    if (open.category == RiskCategory.SEND) tr("Say “yes” to send it, or “no”", "보내려면 “네”, 아니면 “아니요”라고 해 주세요")
                    else tr("Tap a button to answer, or say “no”", "버튼을 누르거나 “아니요”라고 해 주세요"),
                )
                return
            }
            // The chat on screen knows whether this answers its question or steers its run.
            if (shown?.invoke(text) != true && !runner.tell(text)) note(tr("Couldn't take that right now", "지금은 받을 수 없어요"))
            return
        }
        if (shown != null) {
            stoppedChat = null
            if (!shown(text)) note(AssistSender.BUSY)
            return
        }
        stoppedChat = null
        val result = AssistSession.sender.submit(text, stopped) {}
        if (result is SubmitResult.Blocked) note(result.reason)
    }

    /** A question is open, which one word can answer ("Blue"). */
    private fun asking(service: PhoneUseAccessibilityService): Boolean =
        AppGraph.runner.chatGate.card.value is ChatCard.Ask || service.overlay?.state?.value?.card is DockCard.Ask

    /** Start: sends what was said without waiting for the pause to end. */
    fun startNow(): Unit = onMain {
        val service = PhoneUseAccessibilityService.instance ?: return@onMain
        if (utterance.isEmpty) return@onMain
        _pending.value = false
        dispatch(service, utterance.take())
    }

    private fun languageTag(): String = speechLanguageTag(AppGraph.voiceLanguage.value ?: com.phoneuse.app.SettingsStore.DEFAULT_VOICE_LANGUAGE, Locale.getDefault())

    /** The idle control bar: a capsule at the bottom with what is being heard and a button that ends Live. */
    private fun showPill(service: PhoneUseAccessibilityService, visible: Boolean, text: String, ask: Boolean = false) {
        if (!visible) {
            hidePill()
            return
        }
        if (pill != null) {
            if (text != pillText) {
                pillText = text
                pillLabel?.text = text
            }
            pillStart?.visibility = if (ask) android.view.View.VISIBLE else android.view.View.GONE
            return
        }
        val dm = service.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt()
        val label = TextView(service).apply {
            this.text = text
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.START
            // Always as wide: End would move from under the finger with every word.
            setWidth(dp(230f))
            setPadding(dp(8f), dp(9f), dp(14f), dp(9f))
            setOnClickListener { talkNow() }
        }
        val dot = android.view.View(service).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF347AFF.toInt())
            }
        }
        val end = TextView(service).apply {
            this.text = tr("End", "종료")
            setTextColor(0xFFFF6B5E.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(16f), 0, dp(16f), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(20f).toFloat()
                setColor(0x33FF6B5E)
            }
            contentDescription = tr("Turn off live voice", "라이브 음성 끄기")
            setOnClickListener { turnOff() }
        }
        val start = TextView(service).apply {
            this.text = tr("Start", "시작")
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(16f), 0, dp(16f), 0)
            background = GradientDrawable().apply {
                cornerRadius = dp(20f).toFloat()
                setColor(0xFF347AFF.toInt())
            }
            contentDescription = tr("Start this task", "이 작업 시작")
            visibility = if (ask) android.view.View.VISIBLE else android.view.View.GONE
            setOnClickListener { startNow() }
        }
        val row = android.widget.LinearLayout(service).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18f), dp(6f), dp(6f), dp(6f))
            background = GradientDrawable().apply {
                cornerRadius = dp(28f).toFloat()
                setColor(0xF2101114.toInt())
                setStroke(dp(1f), 0x33FFFFFF)
            }
            addView(dot, android.widget.LinearLayout.LayoutParams(dp(9f), dp(9f)))
            addView(label, android.widget.LinearLayout.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT))
            addView(start, android.widget.LinearLayout.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, dp(40f)).apply { marginEnd = dp(6f) })
            addView(end, android.widget.LinearLayout.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, dp(40f)))
            alpha = 0f
            translationY = dp(24f).toFloat()
        }
        // A breathing dot says the microphone is live without drawing a frame more than it needs.
        dot.animate().alpha(0.35f).setDuration(800).withEndAction(object : Runnable {
            override fun run() {
                if (pill !== row) return
                dot.animate().alpha(if (dot.alpha < 0.6f) 1f else 0.35f).setDuration(800).withEndAction(this).start()
            }
        }).start()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(20f)
            title = "PhoneUse live"
        }
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (runCatching { wm.addView(row, params) }.isSuccess) {
            pill = row
            pillLabel = label
            pillStart = start
            pillText = text
            row.animate().alpha(1f).translationY(0f).setDuration(220).start()
        }
    }

    private fun hidePill() {
        val view = pill ?: return
        pill = null
        pillLabel = null
        pillStart = null
        // It fades as it came; a new one may already be coming up beside it.
        view.animate().alpha(0f).translationY(view.height / 3f).setDuration(160).withEndAction {
            runCatching { (view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(view) }
        }.start()
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}
