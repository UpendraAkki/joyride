package com.phoneuse.live

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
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
import com.phoneuse.app.ReadAloud
import com.phoneuse.assist.AssistSender
import com.phoneuse.assist.AssistSession
import com.phoneuse.assist.SubmitResult
import com.phoneuse.i18n.tr
import com.phoneuse.overlay.DockCard
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.voice.VoiceError
import com.phoneuse.voice.VoicePhase
import com.phoneuse.voice.VoiceRecognizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Live mode: the phone keeps listening, hands-free. Whatever is said becomes a new task, or an instruction or an
 * answer for the task that is running, and questions, confirmations and answers are spoken back. It uses the
 * phone's own speech recognition and text-to-speech, so it costs nothing and works with every AI provider.
 *
 * The microphone is closed while the phone itself plays sound (the spoken reply, a video the agent opened), so
 * nothing the phone says can turn into an instruction. A confirmation card is never answered by voice: approving
 * a payment, a send or a delete stays a tap.
 */
object LiveVoice {
    private const val TAG = "LiveVoice"
    private const val TICK_MS = 400L
    private const val AFTER_SOUND_MS = 700L
    private const val WAIT_SECONDS = 30

    private val main = Handler(Looper.getMainLooper())
    private val _on = MutableStateFlow(false)
    val on: StateFlow<Boolean> = _on.asStateFlow()

    private var recognizer: VoiceRecognizer? = null
    private var quietUntil = 0L
    private var lastCard: DockCard? = null
    private var pill: TextView? = null
    private var pillText = ""

    fun toggle(context: Context) {
        if (_on.value) turnOff() else turnOn(context)
    }

    fun turnOn(context: Context): Unit = onMain {
        if (_on.value) return@onMain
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
        recognizer = VoiceRecognizer(service, onText = ::onText, onPartial = {}, onInterrupted = {}, onAudioActivity = {})
        lastCard = service.overlay?.state?.value?.card
        _on.value = true
        say(service, tr("Live is on. What should I do?", "라이브가 켜졌어요. 무엇을 할까요?"))
        main.post(tick)
    }

    fun turnOff(): Unit = onMain {
        if (!_on.value) return@onMain
        _on.value = false
        main.removeCallbacks(tick)
        recognizer?.destroy()
        recognizer = null
        hidePill()
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (!_on.value) return
            val service = PhoneUseAccessibilityService.instance
            val r = recognizer
            if (service == null || r == null) {
                turnOff()
                return
            }
            runCatching { step(service, r) }.onFailure { Log.w(TAG, "live step failed", it) }
            main.postDelayed(this, TICK_MS)
        }
    }

    private fun step(service: PhoneUseAccessibilityService, r: VoiceRecognizer) {
        val now = SystemClock.uptimeMillis()
        val audio = service.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val sound = ReadAloud.speaking.value || com.phoneuse.voice.NaturalVoice.speaking.value || audio.isMusicActive
        val state = r.state.value
        if (sound) {
            if (state.active) r.cancel()
            quietUntil = now + AFTER_SOUND_MS
        } else if (now >= quietUntil) {
            when (state.phase) {
                VoicePhase.IDLE -> r.start(languageTag(), WAIT_SECONDS, VoiceRecognizer.SERVICE_PAUSE)
                VoicePhase.ERROR -> when (state.error) {
                    VoiceError.PERMISSION, VoiceError.UNAVAILABLE, VoiceError.LANGUAGE -> {
                        Toast.makeText(service, state.error?.message, Toast.LENGTH_LONG).show()
                        turnOff()
                        return
                    }
                    else -> {
                        r.clearError()
                        quietUntil = now + TICK_MS
                    }
                }
                else -> Unit
            }
        }
        announce(service)
        val running = AppGraph.runner.running.value
        val heard = r.state.value.partial
        showPill(
            service,
            visible = !running,
            text = when {
                heard.isNotBlank() -> heard
                sound -> tr("Live · waiting for sound to stop", "라이브 · 소리가 멈추길 기다려요")
                else -> tr("● Live · listening — tap to turn off", "● 라이브 · 듣는 중 — 탭하면 꺼져요")
            },
        )
    }

    /** Says a new question, confirmation or hand-off out loud, once. */
    private fun announce(service: PhoneUseAccessibilityService) {
        val card = service.overlay?.state?.value?.card
        if (card == lastCard) return
        lastCard = card
        when (card) {
            is DockCard.Ask -> say(service, card.question)
            is DockCard.Confirm -> say(service, tr("I need your OK. ", "확인이 필요해요. ") + card.summary + tr(". Tap Approve or Cancel on screen.", ". 화면에서 승인 또는 취소를 눌러 주세요."))
            is DockCard.HandOff -> say(service, card.reason)
            null -> Unit
        }
    }

    private fun onText(text: String) {
        val service = PhoneUseAccessibilityService.instance ?: return
        val runner = AppGraph.runner
        when (val heard = LiveRouter.route(text)) {
            null -> Unit
            LiveRouter.Heard.Off -> {
                say(service, tr("Live is off.", "라이브를 껐어요."))
                turnOff()
            }
            LiveRouter.Heard.Stop -> if (runner.running.value) {
                runner.stop()
                say(service, tr("Stopped.", "멈췄어요."))
            }
            is LiveRouter.Heard.Say -> if (runner.running.value) {
                val overlay = service.overlay
                when (val card = overlay?.state?.value?.card) {
                    is DockCard.Confirm -> say(service, tr("Please tap Approve or Cancel on screen.", "화면에서 승인 또는 취소를 눌러 주세요."))
                    is DockCard.Ask -> overlay?.onCardResult?.invoke(card.id, heard.text)
                    else -> if (!runner.steer(heard.text)) say(service, tr("I couldn't take that right now.", "지금은 받을 수 없어요."))
                }
            } else {
                val result = AssistSession.sender.submit(heard.text, null) {}
                if (result is SubmitResult.Blocked) say(service, result.reason)
            }
        }
    }

    /** Reads the answer of a finished task, shortened to what is worth hearing. */
    fun sayAnswer(context: Context, answer: String): Unit = say(context, LiveRouter.spokenAnswer(answer))

    private fun say(context: Context, text: String) {
        if (text.isBlank()) return
        recognizer?.cancel()
        quietUntil = SystemClock.uptimeMillis() + AFTER_SOUND_MS
        ReadAloud.speak(context, text, languageTag())
    }

    private fun languageTag(): String = AppGraph.voiceLanguage.value?.tag ?: Locale.getDefault().toLanguageTag()

    private fun showPill(service: PhoneUseAccessibilityService, visible: Boolean, text: String) {
        if (!visible) {
            hidePill()
            return
        }
        val existing = pill
        if (existing != null) {
            if (text != pillText) {
                pillText = text
                existing.text = text
            }
            return
        }
        val dm = service.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt()
        val view = TextView(service).apply {
            this.text = text
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.START
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            background = GradientDrawable().apply {
                cornerRadius = dp(18f).toFloat()
                setColor(0xF21A1C20.toInt())
                setStroke(dp(1.5f), 0xFFE4572E.toInt())
            }
            setOnClickListener { turnOff() }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(44f)
            title = "PhoneUse live"
        }
        val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (runCatching { wm.addView(view, params) }.isSuccess) {
            pill = view
            pillText = text
        }
    }

    private fun hidePill() {
        val view = pill ?: return
        pill = null
        runCatching { (view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(view) }
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }
}
