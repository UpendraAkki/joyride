package com.phoneuse.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log

/**
 * The microphone the downloaded voice hears with. Usually it is open for one dictation. While [hold] is on it stays open
 * from one sentence to the next: opening and closing it each time is heard and seen, and loses what is said meanwhile.
 * What comes in between two dictations is kept, and is the first thing the next one hears.
 */
internal object SpeechMic {
    interface Ear {
        fun ready()
        fun part(pcm: ShortArray)

        /** It can't hear: nothing comes after this. */
        fun failed(why: String)
    }

    private const val TAG = "SpeechMic"
    private const val RATE = LocalDictation.RATE

    /** A tenth of a second. */
    private const val PART = RATE / 10

    /** It is open to whatever is said near the phone, not to one thing someone tapped to say. */
    @Volatile var held = false
        private set

    /** The microphone kept between dictations; one that is open for a single dictation is not here. */
    private var line: Line? = null

    /** Microphones open for one dictation only, by who listens. */
    private val single = HashMap<Ear, Line>()

    /** Keeps the microphone open between dictations, or no longer. */
    @Synchronized
    fun hold(on: Boolean) {
        held = on
        if (!on) line?.takeIf { it.ear == null }?.let(::end)
    }

    /** Closes it now and forgets what it heard; the next dictation opens it again. */
    @Synchronized
    fun drop() {
        line?.let(::end)
    }

    @Synchronized
    fun listen(ear: Ear) {
        val here = line?.takeIf { it.open && it.ear == null }
        if (here != null) {
            here.ear = ear
            ear.ready()
            here.kept.take().forEach(ear::part)
            return
        }
        val started = Line().also { it.ear = ear }
        if (held) {
            line?.let(::end)
            line = started
        } else {
            single[ear] = started
        }
        Thread(started, "speech-mic").start()
    }

    /** [ear] has heard enough. */
    @Synchronized
    fun leave(ear: Ear) {
        val mine = line?.takeIf { it.ear === ear }
        if (mine == null) {
            single.remove(ear)?.let(::end)
            return
        }
        mine.ear = null
        mine.kept.clear()
        if (!held) end(mine)
    }

    private fun end(l: Line) {
        l.open = false
        l.ear = null
        if (line === l) line = null
    }

    @Synchronized
    private fun heard(l: Line, pcm: ShortArray) {
        if (!l.open) return
        val ear = l.ear
        if (ear != null) ear.part(pcm) else l.kept.add(pcm)
    }

    @Synchronized
    private fun opened(l: Line) {
        if (!l.open) return
        l.ear?.ready()
    }

    @Synchronized
    private fun broke(l: Line, why: String) {
        if (!l.open) return
        val ear = l.ear
        if (ear != null) single.remove(ear)
        end(l)
        ear?.failed(why)
    }

    private class Line : Runnable {
        @Volatile var open = true
        var ear: Ear? = null
        val kept = KeptSound()

        @SuppressLint("MissingPermission") // The mic UI asked for it; without it the recorder does not initialise.
        override fun run() {
            var mic: AudioRecord? = null
            try {
                val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, RATE))
                if (mic.state != AudioRecord.STATE_INITIALIZED) return broke(this, "not opened")
                mic.startRecording()
                opened(this)
                var total = 0
                var silent = true
                while (open) {
                    val part = ShortArray(PART)
                    val n = mic.read(part, 0, PART)
                    if (n <= 0) return broke(this, "read $n")
                    // A real microphone is never perfectly silent: this is what Android gives an app it won't let listen.
                    if (silent) {
                        silent = part.all { it.toInt() == 0 }
                        total += n
                        if (silent && total >= RATE * 3 / 2) return broke(this, "only silence")
                    }
                    heard(this, if (n == PART) part else part.copyOf(n))
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "the microphone failed", e)
                broke(this, e.javaClass.simpleName)
            } finally {
                runCatching { mic?.stop() }
                mic?.release()
            }
        }
    }
}

/** What was said while no dictation listened, the oldest going first past [most] pieces. */
internal class KeptSound(private val most: Int = 80) {
    private val parts = ArrayDeque<ShortArray>()

    fun add(pcm: ShortArray) {
        parts.addLast(pcm)
        if (parts.size > most) parts.removeFirst()
    }

    fun take(): List<ShortArray> = parts.toList().also { parts.clear() }
    fun clear() = parts.clear()
}

/**
 * An open microphone also hears the room: a cough, or someone passing by. One sound taken for a language that has no
 * voice here is not a reason to hear everything in that language from then on (Android's recognizer has to do it, which
 * closes and opens the microphone); the same one twice in a row is.
 */
internal class StrayLanguage {
    private var last = ""
    private var at = 0L

    fun believe(language: String, now: Long): Boolean {
        val again = language == last && now - at <= SOON_MS
        last = if (again) "" else language
        at = now
        return again
    }

    /** Something was understood in a language of theirs. */
    fun forget() {
        last = ""
    }

    companion object {
        const val SOON_MS = 60_000L
    }
}

/**
 * Whether the downloaded voice may be tried. One failure is an accident (another app had the microphone, or memory was
 * short) and it is simply tried again; after [TRIES] in a row Android's recognizer takes over, for [AWAY_MS].
 */
internal class LocalTries {
    private var failed = 0
    private var awayUntil = 0L

    fun may(now: Long): Boolean = now >= awayUntil

    /** True when it is to be tried again at once. */
    fun failed(now: Long): Boolean {
        if (++failed < TRIES) return true
        failed = 0
        awayUntil = now + AWAY_MS
        return false
    }

    fun worked() {
        failed = 0
    }

    companion object {
        const val TRIES = 3
        const val AWAY_MS = 60_000L
    }
}
