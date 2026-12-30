package com.phoneuse.voice

import android.os.Build
import android.util.Log

/**
 * The on-device speech engine (native/speech, libspeech.so). Handles are native pointers: 0 means it failed. All calls
 * for a model and its dictations come from one thread, [SpeechThread].
 */
object SpeechEngine {
    /** Whether this phone can run it: a 64-bit one with the library in the app. */
    val available: Boolean by lazy {
        Build.SUPPORTED_64_BIT_ABIS.isNotEmpty() && try {
            System.loadLibrary("speech")
            true
        } catch (e: UnsatisfiedLinkError) {
            Log.w("SpeechEngine", "no speech engine for this phone", e)
            false
        }
    }

    external fun load(model: String, vad: String): Long
    external fun unload(engine: Long)

    /** Starts a dictation in [language] that expects [phrases] (names the model could not know). */
    external fun open(engine: Long, language: String, phrases: Array<String>): Long

    /** Hears [n] samples (16 kHz mono) and returns a [Hearing], or -1 when it failed. */
    external fun push(dictation: Long, pcm: ShortArray, n: Int): Int

    /** The words so far; with [finish] not 0 the final ones, after which the dictation takes no more audio. */
    external fun text(dictation: Long, finish: Int): String?
    external fun close(dictation: Long)

    /** The model that tells languages apart; 0 when it failed. */
    external fun loadLanguages(model: String, vad: String): Long
    external fun unloadLanguages(languages: Long)

    /** What [LanguagePick.Heard] reads: the languages of the first [n] samples, among [among] (comma-separated; empty: any). */
    external fun languages(languages: Long, pcm: ShortArray, n: Int, among: String): String?
}

/** What [SpeechEngine.push] reports. */
@JvmInline
value class Hearing(private val bits: Int) {
    val failed: Boolean get() = bits < 0

    /** Someone has spoken in this dictation. */
    val spoke: Boolean get() = bits and 1 != 0

    /** The last sentence sounded finished, and nothing was said since. */
    val sentenceOver: Boolean get() = bits and 2 != 0

    /** Quiet since the last speech. */
    val quietMs: Int get() = bits shr 2
}

/**
 * When a dictation is over, from what the engine hears. The mic waits [waitMs] for the first words. After them it
 * waits [pauseMs], or, when that is 0 (a screen that sends without a tap), for the speaker to have finished: a short
 * pause after a sentence that sounded complete, a longer one ([over]'s openMs) after "scroll Instagram…".
 */
internal class EndOfTalk(private val waitMs: Long, private val pauseMs: Long) {
    fun over(hearing: Hearing, hasWords: Boolean, heardMs: Long, openMs: Int = OPEN_MS): Boolean = when {
        heardMs >= DictationFlow.MAX_SESSION_MS -> true
        !hearing.spoke -> heardMs >= waitMs
        // A cough or a door: it does not end the wait for the first words.
        !hasWords -> heardMs >= waitMs && hearing.quietMs >= OPEN_MS
        pauseMs > 0 -> hearing.quietMs >= pauseMs
        else -> hearing.quietMs >= if (hearing.sentenceOver) FINISHED_MS else openMs
    }

    companion object {
        const val FINISHED_MS = 700
        const val OPEN_MS = 1_600

        /** For a voice that never says whether a sentence is finished (the Indian ones): most are, after this. */
        const val UNKNOWN_MS = 1_100
    }
}
