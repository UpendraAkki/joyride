package com.phoneuse.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.phoneuse.app.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Hears one dictation at a time and exposes what the mic UI draws as [state]. The downloaded model for the language
 * ([VoicePacks]) hears it on the phone; without one, Android's SpeechRecognizer does, without the system dialog.
 * The recognised text goes to [onText] once per session. Main thread only; call [destroy] when the UI goes.
 */
class VoiceRecognizer(
    private val context: Context,
    private val onText: (String) -> Unit,
    private val onPartial: (String) -> Unit,
    private val onInterrupted: (String) -> Unit,
    private val onAudioActivity: () -> Unit,
) {
    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())

    /** Words the recognizer should expect (app names, commands): it hears them right more often. Android 13+. */
    var biasing: List<String> = emptyList()

    /** How sure the recognizer was of the last final text (0..1), when it said. */
    var lastConfidence: Float? = null
        private set

    /** The phone's own model heard it, which waits until the person has finished ([EndOfTalk]). */
    val waitsForEnd: Boolean get() = dictation is LocalDictation
    private var recognizer: SpeechRecognizer? = null
    private var recognizerEngine: VoiceEngine? = null

    /** The session in flight, or the last one. It keeps the mic open across the service's own endings. */
    private var dictation: Dictation? = null

    /** The language of that session. */
    private var language = ""

    /** While the downloaded model can not listen here (Android gives the app only silence), Android's recognizer does. */
    private val local = LocalTries()

    /** Bumped by every start and cancel, so callbacks from an older session are ignored. */
    private var session = 0

    /** True when only the system dialog can hear [languageTag] here; the caller then shows it. */
    fun needsDialog(languageTag: String): Boolean = localVoice(languageTag) == null && engine == VoiceEngine.Dialog

    private fun localVoice(languageTag: String): VoicePacks.Voice? = if (local.may(SystemClock.uptimeMillis())) VoicePacks.ready(languageTag) else null

    /** True when the downloaded model hears [languageTag] here, which knows by itself when a sentence is over. */
    fun hearsItself(languageTag: String): Boolean = localVoice(languageTag) != null

    /** Android's own recognizer on this device; [VoiceEngine.Dialog] means there is only the system dialog. */
    val engine: VoiceEngine by lazy { detectEngine(context) }

    /**
     * Opens the mic. It waits [waitSeconds] for the first words and [pauseSeconds] after the last ones, however
     * early the recognition service ends an utterance. A screen that sends what it hears without a tap passes
     * [SERVICE_PAUSE]: it then ends when the service does, a second or two after the last word.
     */
    fun start(
        languageTag: String,
        waitSeconds: Int = SettingsStore.DEFAULT_DICTATION_WAIT_SECONDS,
        pauseSeconds: Int = waitSeconds,
    ) {
        val deadlineMs = SystemClock.uptimeMillis() + DictationFlow.MAX_SESSION_MS
        begin(VoiceStart(languageTag, waitSeconds, pauseSeconds, deadlineMs))
    }

    private fun begin(start: VoiceStart) {
        language = start.languageTag
        val local = localVoice(start.languageTag)
        if (local != null) return beginLocal(local, start)
        val engine = engine
        if (engine == VoiceEngine.Dialog) {
            emit(VoiceEvent.Failed(VoiceError.UNAVAILABLE))
            return
        }
        val id = ++session
        main.removeCallbacksAndMessages(null)
        dictation?.close()
        // Two apps can not listen at once: ours would leave the recognizer only silence.
        SpeechMic.drop()
        val r = recognizerFor(engine) ?: run {
            emit(VoiceEvent.Start)
            emit(VoiceEvent.Failed(VoiceError.UNAVAILABLE))
            return
        }
        emit(VoiceEvent.Start)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, start.languageTag)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, start.languageTag)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && biasing.isNotEmpty()) {
            intent.putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, ArrayList(biasing.take(MAX_BIASING)))
        }
        // A draft input asks the service to listen on through pauses. No other request carries a length or a
        // silence extra: without a segmented session they put Google's service into a mode whose final is empty.
        val segmented = asksForSegments(Build.VERSION.SDK_INT, start.pauseSeconds, engine)
        if (segmented) intent.withSegmentedSession()
        // A start that fails is reported through the listener, like any other recognizer error.
        val started = DictationSession(r, intent, start, segmented, Listener(id, start))
        dictation = started
        started.listen()
    }

    private fun beginLocal(voice: VoicePacks.Voice, start: VoiceStart) {
        val id = ++session
        main.removeCallbacksAndMessages(null)
        dictation?.close()
        emit(VoiceEvent.Start)
        val started = LocalDictation(context.applicationContext, voice, start, Listener(id, start), onLanguage = { if (id == session) language = it }) {
            if (id == session) {
                val again = local.failed(SystemClock.uptimeMillis())
                if (!again) Log.w(TAG, "the downloaded voice can't listen here; using the phone's recognizer")
                main.postDelayed({ if (id == session) begin(start) }, if (again) AGAIN_MS else 0L)
            }
        }
        dictation = started
        started.listen()
    }

    /** Done: stop listening and keep what was said (the final text follows shortly). */
    fun stop() {
        if (!_state.value.listening) return
        emit(VoiceEvent.EndOfSpeech)
        awaitFinal()
        dictation?.stop()
    }

    /** Some engines never return a final. Recover their last words if they stop responding. */
    private fun awaitFinal() {
        val id = session
        main.removeCallbacksAndMessages(null)
        main.postDelayed({
            if (id == session && _state.value.phase == VoicePhase.PROCESSING) {
                finish(emptyList(), timedOut = true)
            }
        }, FINAL_WAIT_MS)
    }

    /** Cancel: drop what was heard. */
    fun cancel() {
        session++
        main.removeCallbacksAndMessages(null)
        dictation?.close()
        emit(VoiceEvent.Reset)
    }

    /** An external UI change ends recording but keeps any words already shown. */
    fun interrupt() {
        val heard = _state.value.partial
        cancel()
        if (heard.isNotBlank()) onInterrupted(heard)
    }

    /** Shows [error] inline without running the recognizer (permission denied, no dialog either). */
    fun fail(error: VoiceError) {
        emit(VoiceEvent.Start)
        emit(VoiceEvent.Failed(error))
    }

    /** Clears an error message once it has been shown. */
    fun clearError() {
        if (_state.value.phase == VoicePhase.ERROR) emit(VoiceEvent.Reset)
    }

    fun destroy() {
        interrupt()
        releaseRecognizer()
    }

    private fun releaseRecognizer() {
        dictation?.close()
        dictation = null
        recognizer?.let { runCatching { it.destroy() } }
        recognizer = null
    }

    private fun recognizerFor(engine: VoiceEngine): SpeechRecognizer? {
        recognizer?.let { if (recognizerEngine == engine) return it }
        releaseRecognizer()
        recognizer = try {
            when (engine) {
                is VoiceEngine.Service -> SpeechRecognizer.createSpeechRecognizer(context, ComponentName(engine.packageName, engine.className))
                VoiceEngine.OnDevice -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else null
                VoiceEngine.Dialog -> null
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "speech recognizer could not be created", e)
            null
        }
        recognizerEngine = engine
        return recognizer
    }

    private fun finish(results: List<String>, timedOut: Boolean = false) {
        val heard = finalText(_state.value, results)?.removeSuffix("...")?.removeSuffix("…")?.trim()?.ifEmpty { null }
        val text = if (heard != null && Locale.forLanguageTag(language).language == "en") SpokenNumbers.fix(heard) else heard
        session++
        main.removeCallbacksAndMessages(null)
        // A provider that never sent a terminal callback may still own the mic. Give a retry a new listener and service session.
        if (timedOut) releaseRecognizer()
        if (text == null) {
            emit(VoiceEvent.Failed(VoiceError.NO_MATCH))
        } else {
            emit(VoiceEvent.Final(results))
            onText(text)
        }
    }

    private fun emit(event: VoiceEvent) {
        _state.value = _state.value.reduce(event)
    }

    private inner class Listener(private val id: Int, private val start: VoiceStart) : RecognitionListener {
        private var nextAudioReport = 0L

        private fun reportAudioActivity() {
            val now = SystemClock.elapsedRealtime()
            if (now >= nextAudioReport) {
                nextAudioReport = now + AUDIO_REPORT_INTERVAL_MS
                onAudioActivity()
            }
        }

        private fun current(block: () -> Unit) {
            if (id == session) block()
        }

        override fun onReadyForSpeech(params: Bundle?) = current { emit(VoiceEvent.Ready) }
        override fun onBeginningOfSpeech() = current {
            emit(VoiceEvent.Ready)
            reportAudioActivity()
        }
        override fun onRmsChanged(rmsdB: Float) = current {
            emit(VoiceEvent.Rms(rmsdB))
            if (_state.value.listening && rmsdB >= 2f) reportAudioActivity()
        }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = current {
            if (_state.value.listening) {
                emit(VoiceEvent.EndOfSpeech)
                awaitFinal()
            }
        }
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) = current {
            val previous = _state.value.partial
            texts(partialResults).firstOrNull()?.let { emit(VoiceEvent.Partial(it)) }
            val heard = _state.value.partial
            if (heard != previous && heard.isNotBlank()) onPartial(heard)
        }

        override fun onResults(results: Bundle?) = current {
            lastConfidence = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()?.takeIf { it >= 0f }
            if (dictation is LocalDictation) local.worked()
            finish(texts(results))
        }

        override fun onError(error: Int) = current {
            if (dictation is LocalDictation && error == SpeechRecognizer.ERROR_NO_MATCH) local.worked()
            if (dictation !is LocalDictation && SpeechMic.held && _state.value.partial.isBlank() && voiceErrorOf(error) == VoiceError.NO_MATCH) VoicePacks.quiet()
            val retry = start.reconnectAfter(error, _state.value)
            // A manual stop that ends in "no match" still has whatever was heard.
            if (_state.value.partial.isNotBlank() && voiceErrorOf(error) == VoiceError.NO_MATCH) {
                finish(emptyList())
            } else if (retry != null) {
                // Destroying another recognizer of this app (the assistant's voice sheet has its own) can shut the
                // speech service down under this one. A kept recognizer then fails every start until it is made anew.
                releaseRecognizer()
                begin(retry)
            } else {
                val heard = _state.value.partial
                session++
                main.removeCallbacksAndMessages(null)
                emit(VoiceEvent.Failed(voiceErrorOf(error)))
                // Words of another language, heard as this one, are nonsense.
                if (heard.isNotBlank() && error != LocalDictation.ERROR_OTHER_LANGUAGE) onInterrupted(heard)
            }
        }

        private fun texts(bundle: Bundle?): List<String> =
            bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
    }

    companion object {
        private const val TAG = "VoiceRecognizer"
        private const val AUDIO_REPORT_INTERVAL_MS = 10_000L
        private const val MAX_BIASING = 100

        /** Before the downloaded voice is tried again after it failed. */
        private const val AGAIN_MS = 200L

        /** How long to wait after speech ends before using the latest partial. */
        const val FINAL_WAIT_MS = 4_000L

        /** A pause of zero seconds: the recognition service decides when the speaker has finished. */
        const val SERVICE_PAUSE = 0

        fun detectEngine(context: Context): VoiceEngine {
            val services = runCatching {
                context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
                    .mapNotNull { it.serviceInfo?.let { s -> s.packageName to s.name } }
            }.getOrDefault(emptyList())
            val onDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
            return pickVoiceEngine(services, context.packageName, onDevice)
        }
    }
}
