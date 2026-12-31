package com.phoneuse.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.util.Log
import com.phoneuse.app.AppGraph
import com.phoneuse.app.SettingsStore
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.log10
import kotlin.math.sqrt

/** One tap of the mic, whichever recognizer hears it. */
internal interface Dictation {
    fun listen()

    /** Done: keep what was said. */
    fun stop()

    /** Cancel: drop it. Nothing is reported after this. */
    fun close()
}

/**
 * The thread the speech model lives on. It stays loaded for a while after a dictation, so the next one starts at once,
 * and while the app is in front; then it gives its memory (about 100 MB) back.
 */
internal object SpeechThread {
    private const val KEEP_MS = 60_000L
    private const val ALSO_MS = 1_500L
    private val thread = Executors.newSingleThreadScheduledExecutor { Thread(it, "speech") }

    /** The voices in memory, the one used last at the end. */
    private val engines = LinkedHashMap<VoicePack, Long>()

    /** Two, for people who go back and forth between two languages, where the phone has the memory for it. */
    private val most: Int by lazy { if (VoicePacks.roomForTwo()) 2 else 1 }
    private var unload: ScheduledFuture<*>? = null
    private var languages = 0L

    /**
     * Gets everything a dictation needs ready, so the first words show as they are said: loading takes most of a second
     * on a middling phone. It then stays while the app is in front.
     */
    fun warm(context: Context) {
        val app = context.applicationContext
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        run {
            if (!VoicePacks.anyReady()) return@run
            val first = VoicePacks.ready(speechLanguageTag(AppGraph.voiceLanguage.value ?: SettingsStore.DEFAULT_VOICE_LANGUAGE, Locale.getDefault()))?.pack
            if (first != null) engineFor(first)
            if (VoicePacks.chosen().size != 1) languages()
            SpokenNames.of(app)
            // The other language they speak: going over to it then takes no loading either. Later, so a tap right now goes first.
            if (first != null && most > 1) thread.schedule({ alsoWarm(first) }, ALSO_MS, TimeUnit.MILLISECONDS)
        }
    }

    private fun alsoWarm(first: VoicePack) {
        if (!AppGraph.uiVisible.value || engines.size != 1 || first !in engines) return
        val other = VoicePacks.likely().mapNotNull { VoicePacks.ready(it)?.pack }.firstOrNull { it != first } ?: return
        engineFor(other)
        // The first one stays the one used last.
        engineFor(first)
    }

    fun run(work: () -> Unit) {
        thread.execute {
            unload?.cancel(false)
            try {
                work()
            } catch (e: Exception) {
                Log.w("SpeechThread", "dictation failed", e)
            }
            unload = thread.schedule(::free, KEEP_MS, TimeUnit.MILLISECONDS)
        }
    }

    /** Drops [pack] from memory, before its files go. */
    fun forget(pack: VoicePack) = thread.execute { engines.remove(pack)?.let(SpeechEngine::unload) }

    /** On this thread only. */
    fun engineFor(pack: VoicePack): Long {
        val here = engines.remove(pack)
        if (here == null) while (engines.size >= most) SpeechEngine.unload(engines.remove(engines.keys.first())!!)
        val engine = here ?: SpeechEngine.load(VoicePacks.model(pack).path, VoicePacks.vad().path)
        if (engine != 0L) engines[pack] = engine
        return engine
    }

    /** The model that tells languages apart, 0 without one. On this thread only. */
    fun languages(): Long {
        if (languages == 0L && VoicePacks.languages().exists()) languages = SpeechEngine.loadLanguages(VoicePacks.languages().path, VoicePacks.vad().path)
        return languages
    }

    private fun free() {
        if (AppGraph.uiVisible.value) {
            unload = thread.schedule(::free, KEEP_MS, TimeUnit.MILLISECONDS)
            return
        }
        drop()
    }

    private fun drop() {
        if (languages != 0L) SpeechEngine.unloadLanguages(languages)
        languages = 0L
        engines.values.forEach(SpeechEngine::unload)
        engines.clear()
    }
}

/**
 * A dictation heard on the phone by the downloaded model: nothing that is said leaves it. Reports to [listener] on the
 * main thread like Android's recognizer does. [onUnavailable] is told instead when it can't work here (no microphone, or
 * Android gives this app only silence), so the phone's own recognizer can take over.
 *
 * It starts in [voice]'s language. While they speak, [LanguagePick] tells which one it really is; when that is another
 * one whose voice is here, everything said so far is heard again with it, and nothing has to be repeated.
 */
internal class LocalDictation(
    private val context: Context,
    private val voice: VoicePacks.Voice,
    private val start: VoiceStart,
    private val listener: RecognitionListener,
    private val onLanguage: (String) -> Unit,
    private val onUnavailable: () -> Unit,
) : Dictation {
    private val main = Handler(Looper.getMainLooper())
    private val sound = LinkedBlockingQueue<ShortArray>()

    @Volatile private var closed = false

    @Volatile private var recording = true

    override fun listen() {
        SpeechMic.listen(ear)
        SpeechThread.run(::hear)
    }

    override fun stop() = enough()

    override fun close() {
        closed = true
        enough()
    }

    private fun tell(block: () -> Unit) {
        main.post { if (!closed) block() }
    }

    // Not one of SpeechRecognizer's codes, on purpose: only this app's own listeners are given it.
    @SuppressLint("WrongConstant")
    private fun tellOtherLanguage() = tell { listener.onError(ERROR_OTHER_LANGUAGE) }

    private fun giveUp(why: String) {
        Log.w(TAG, "the downloaded voice stopped: $why")
        enough()
        tell {
            closed = true
            onUnavailable()
        }
    }

    /** The microphone. It opens before the model is loaded, so the first words are never lost. */
    private val ear = object : SpeechMic.Ear {
        override fun ready() = tell { listener.onReadyForSpeech(null) }

        override fun part(pcm: ShortArray) {
            if (!recording) return
            sound.put(pcm)
            val db = loudness(pcm, pcm.size)
            tell { listener.onRmsChanged(db) }
        }

        override fun failed(why: String) {
            giveUp(why)
            sound.put(END)
        }
    }

    private fun enough() {
        if (!recording) return
        recording = false
        SpeechMic.leave(ear)
        sound.put(END)
    }

    /** One language's hearing of everything said so far. */
    private var dictation = 0L

    private fun open(v: VoicePacks.Voice): Boolean {
        val engine = SpeechThread.engineFor(v.pack)
        dictation = if (engine == 0L) 0L else SpeechEngine.open(engine, v.language, SpokenNames.of(context).toTypedArray())
        return dictation != 0L
    }

    private fun shut() {
        if (dictation != 0L) SpeechEngine.close(dictation)
        dictation = 0L
    }

    private fun hear() {
        if (closed) return
        if (!open(voice)) return giveUp("${voice.pack.name} not loaded")
        try {
            val end = EndOfTalk(start.waitSeconds * 1_000L, start.pauseSeconds * 1_000L)
            val chosen = VoicePacks.chosen()
            // One chosen language is never anything else.
            val apart = if (chosen.size == 1) 0L else SpeechThread.languages()
            val pick = LanguagePick(voice.language, chosen, VoicePacks.likely(), VoicePacks.around().toSet()) { VoicePacks.ready(it) != null }
            val said = Said()
            var shown = ""
            var spoke = false
            while (!closed) {
                val part = nextSound() ?: break
                said.add(part)
                var hearing = Hearing(SpeechEngine.push(dictation, part, part.size))
                if (hearing.failed) return giveUp("not heard")
                if (hearing.spoke && !spoke) {
                    spoke = true
                    pick.from(said.size)
                    tell { listener.onBeginningOfSpeech() }
                }
                if (apart != 0L && spoke && pick.due(said.size)) {
                    val other = pick.hear(tellApart(apart, said, chosen), said.size)
                    if (other != null) {
                        // Its voice is not here: they are told at once, not after a long sentence.
                        hearing = switchTo(other, said) ?: break
                        if (hearing.failed) return giveUp("$other not loaded")
                    }
                }
                val text = if (spoke) SpeechEngine.text(dictation, 0).orEmpty() else ""
                // Until the language is known the words may be nonsense: they show once it is.
                if (text != shown && text.isNotBlank() && (apart == 0L || pick.shows)) {
                    shown = text
                    tell { listener.onPartialResults(words(text)) }
                }
                if (end.over(hearing, text.isNotBlank(), said.size * 1_000L / RATE, pauseOf(pick.language))) {
                    enough()
                    break
                }
            }
            enough()
            if (closed) return
            tell { listener.onEndOfSpeech() }
            if (apart != 0L && spoke) {
                // All of it now, for something short, or a language that has no voice here.
                val last = pick.end(tellApart(apart, said, chosen))
                if (VoicePacks.ready(pick.language) == null) {
                    if (!SpeechMic.held || stray.believe(pick.language, android.os.SystemClock.uptimeMillis())) VoicePacks.heard(pick.language)
                    return tellOtherLanguage()
                }
                if (last != null && switchTo(last, said)?.failed == true) return giveUp("$last not loaded")
            }
            val text = if (spoke) SpeechEngine.text(dictation, 1).orEmpty() else ""
            if (text.isNotBlank()) stray.forget()
            if (text.isNotBlank() && pick.sure) VoicePacks.spoke(pick.language)
            tell { if (text.isBlank()) listener.onError(SpeechRecognizer.ERROR_NO_MATCH) else listener.onResults(words(text)) }
        } finally {
            shut()
        }
    }

    /** Hears everything said so far again in [language]; null when its voice is not here, and nothing changes. */
    private fun switchTo(language: String, said: Said): Hearing? {
        val other = VoicePacks.ready(language) ?: return null
        shut()
        // No room for it just now: better heard as before than not at all.
        val opened = open(other)
        if (!opened && !open(voice)) return Hearing(-1)
        if (opened) tell { onLanguage(language) } else Log.w(TAG, "${other.pack.name} not loaded; on with ${voice.pack.name}")
        return Hearing(SpeechEngine.push(dictation, said.pcm, said.size))
    }

    /** How long they may stop within a sentence. Only some voices hear that a sentence is not finished. */
    private fun pauseOf(language: String): Int =
        if (VoicePacks.packFor(language)?.pack?.hearsUnfinished == true) EndOfTalk.OPEN_MS else EndOfTalk.UNKNOWN_MS

    /** What the languages model makes of everything said so far. */
    private fun tellApart(model: Long, said: Said, among: List<String>): String? =
        SpeechEngine.languages(model, said.pcm, said.size, among.joinToString(","))

    /** Everything recorded. */
    private class Said {
        var pcm = ShortArray(RATE * 8)
        var size = 0

        fun add(part: ShortArray) {
            if (size + part.size > pcm.size) pcm = pcm.copyOf(maxOf(pcm.size * 2, size + part.size))
            part.copyInto(pcm, size)
            size += part.size
        }
    }

    /** Everything recorded since the last call, so a slow moment is caught up in one go; null at the end. */
    private fun nextSound(): ShortArray? {
        val parts = mutableListOf(sound.take())
        sound.drainTo(parts)
        val size = parts.sumOf { it.size }
        if (parts.last() === END) {
            if (size == 0) return null
            sound.put(END)
        }
        val all = ShortArray(size)
        var at = 0
        for (p in parts) {
            p.copyInto(all, at)
            at += p.size
        }
        return all
    }

    private fun words(text: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
    }

    companion object {
        /** Beside SpeechRecognizer's own codes: they spoke a language whose voice is not here ([VoicePacks.now]). */
        const val ERROR_OTHER_LANGUAGE = 100
        private const val TAG = "LocalDictation"

        /** On the speech thread only. */
        private val stray = StrayLanguage()
        const val RATE = 16_000

        private val END = ShortArray(0)

        /** On the scale of Android's recognizers, about -2 (quiet) to 10 (loud), which the waveform expects. */
        private fun loudness(pcm: ShortArray, n: Int): Float {
            var sum = 0.0
            for (i in 0 until n) sum += pcm[i].toDouble() * pcm[i]
            val db = 20 * log10(sqrt(sum / n) / 32_768 + 1e-6)
            return ((db + 55) / 40 * 12 - 2).toFloat().coerceIn(-2f, 10f)
        }
    }
}

/** The names of the apps on this phone, for the speech model to expect: "Blinkit" is in no dictionary. */
internal object SpokenNames {
    private const val MOST = 60
    private const val FRESH_MS = 10 * 60_000L

    @Volatile private var names: List<String> = emptyList()

    @Volatile private var readAt = 0L

    fun of(context: Context): List<String> {
        val now = android.os.SystemClock.elapsedRealtime()
        if (names.isEmpty() || now - readAt > FRESH_MS) {
            readAt = now
            names = runCatching { read(context) }.getOrDefault(names)
        }
        return names
    }

    private fun read(context: Context): List<String> {
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            // The ones the person chose come first; "Clock" and "Camera" the model knows anyway.
            .sortedBy { it.activityInfo.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM }
            .map { it.loadLabel(pm).toString().trim() }
            .filter { it.length in 3..30 }
            .distinct()
            .take(MOST)
    }
}
