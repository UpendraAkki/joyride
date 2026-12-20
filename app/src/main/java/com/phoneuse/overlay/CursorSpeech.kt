package com.phoneuse.overlay

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.phoneuse.R
import com.phoneuse.ui.theme.EyeMood
import kotlinx.coroutines.delay

/** Something the agent said to the person mid-run. [id] grows, so the same words said twice still show twice. */
data class Said(val id: Long, val text: String)

/** The pill's words as they are being typed out, and the face that goes with them. */
data class Speech(val typed: String, val full: String, val mood: EyeMood?)

/** Typing speed of the pill and how long a finished line stays, per character, for reading. */
private const val TYPE_MS_PER_CHAR = 22L
private const val READ_MS_PER_CHAR = 55L
private const val MIN_READ_MS = 2600L
private const val MAX_SNIPPET = 96

/**
 * A short, readable piece of what the agent said: its first sentence, cut at a word near [MAX_SNIPPET] characters.
 * The whole text stays in the history (long-press the pill).
 */
fun snippet(text: String): String {
    val t = text.trim().replace(Regex("\\s+"), " ").removePrefix("**").trim()
    if (t.isEmpty()) return t
    val end = Regex("(?<=[.!?…])\\s").find(t)?.range?.first ?: t.length
    val first = t.substring(0, end).trim()
    if (first.length <= MAX_SNIPPET) return first
    val cut = first.lastIndexOf(' ', MAX_SNIPPET).takeIf { it > MAX_SNIPPET / 2 } ?: MAX_SNIPPET
    return first.substring(0, cut).trimEnd(',', ';', ':') + "…"
}

/** The eyes that fit the words: a question asks, good news smiles, trouble droops, a find surprises. */
fun moodOf(text: String): EyeMood? {
    val t = text.lowercase()
    return when {
        t.trimEnd().endsWith("?") -> EyeMood.ASK
        listOf("can't", "cannot", "couldn't", "sorry", "failed", "not able", "unable", "blocked").any { it in t } -> EyeMood.SAD
        listOf("done", "got it", "all set", "found it", "great", "nice", "yay", "perfect", "success").any { it in t } -> EyeMood.HAPPY
        listOf("found", "wow", "oh", "whoa", "look").any { Regex("\\b$it\\b").containsMatchIn(t) } -> EyeMood.WOW
        else -> null
    }
}

/**
 * Types [said] out letter by letter with a soft tick (only when the phone's ringer is on: never in silent or vibrate),
 * holds it long enough to read, then lets the pill go. Null when there is nothing to say.
 */
@Composable
fun rememberSpeech(said: Said?, keep: Boolean = false): Speech? {
    val context = LocalContext.current
    var speech by remember { mutableStateOf<Speech?>(null) }
    LaunchedEffect(said?.id) {
        // A question stays whole and on screen until it is answered; other lines are short and fade after reading.
        val text = said?.text?.let { if (keep) it.trim() else snippet(it) }.orEmpty()
        if (text.isEmpty()) {
            speech = null
            return@LaunchedEffect
        }
        val mood = if (keep) EyeMood.ASK else moodOf(text)
        val ticks = TypeTicks.get(context)
        for (i in 1..text.length) {
            speech = Speech(text.substring(0, i), text, mood)
            if (i % 2 == 1 && !text[i - 1].isWhitespace()) ticks.tick()
            delay(TYPE_MS_PER_CHAR)
        }
        if (keep) return@LaunchedEffect
        delay(maxOf(MIN_READ_MS, text.length * READ_MS_PER_CHAR))
        speech = null
    }
    return speech
}

/** The typing tick: one tiny sample on a small sound pool, played quietly with a little pitch wobble. */
private class TypeTicks(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val pool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private val sound = pool.load(context, R.raw.type_tick, 1)
    private var flip = false

    fun tick() {
        if (audio?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        flip = !flip
        pool.play(sound, 0.22f, 0.22f, 0, 0, if (flip) 1.0f else 1.08f)
    }

    companion object {
        @Volatile private var instance: TypeTicks? = null
        fun get(context: Context): TypeTicks =
            instance ?: synchronized(this) { instance ?: TypeTicks(context.applicationContext).also { instance = it } }
    }
}
