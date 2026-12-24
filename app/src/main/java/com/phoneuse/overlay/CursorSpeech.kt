package com.phoneuse.overlay

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.platform.LocalContext
import com.phoneuse.R
import com.phoneuse.app.SoundManners
import com.phoneuse.ui.theme.EyeMood
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Something the agent said to the person. [id] grows, so the same words said twice still show twice. [whole] is the
 * run's final reply: typed in full, a card-sized page at a time, never cut to a snippet. [mine] is the person's own
 * line (a reply they just sent): shown at once in blue, not typed.
 */
data class Said(val id: Long, val text: String, val whole: Boolean = false, val mine: Boolean = false)

/**
 * The card's words as they are being typed out, and the face that goes with them. [key] names the line and page on
 * screen (a new key slides in); [page] of [pages] is where a whole reply is; [kept] is a question that stays.
 */
data class Speech(
    val typed: String,
    val full: String,
    val mood: EyeMood?,
    val key: Long = 0,
    val page: Int = 0,
    val pages: Int = 1,
    val whole: Boolean = false,
    val kept: Boolean = false,
    val mine: Boolean = false,
    /** The card types it in ([CursorBubble]'s reveal); false shows it whole at once. */
    val reveal: Boolean = true,
)

/** Typing speed of the card: about 90 characters a second (the card draws the letters, see CursorBubble's reveal). */
const val TYPE_MS_PER_CHAR = 11L

/**
 * How long a finished line stays to be read: a second to look at it, then a typical adult's silent reading speed of
 * about 240 words a minute, some 40 ms a character.
 */
private const val READ_BASE_MS = 1000L
private const val READ_MS_PER_CHAR = 40L

/** The typing sound plays at most this often, however fast the letters come. */
private const val TICK_MS = 45L
private const val MAX_SNIPPET = 96

/** The most a card page holds: about five lines on the cursor's card. */
const val PAGE_CHARS = 105

/**
 * A short, readable piece of what the agent said: its first sentence, cut at a word near [MAX_SNIPPET] characters.
 * The whole text stays reachable: hold the card and slide through the pages.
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

/** How long the card takes to type [text]. */
fun typeMs(text: String): Long = text.length * TYPE_MS_PER_CHAR

/** How long a typed [text] stays on the card to be read. */
fun readMs(text: String): Long = READ_BASE_MS + text.length * READ_MS_PER_CHAR

/**
 * Waits while the card types [text] from letter [from] (the card draws the letters itself, see CursorBubble's
 * reveal, on the same frame clock), with a soft [tick] every [TICK_MS] on a letter. Nothing is recomposed per frame.
 */
suspend fun typeAlong(text: String, from: Int = 0, tick: () -> Unit = {}) {
    val total = (text.length - from).coerceAtLeast(0) * TYPE_MS_PER_CHAR
    if (total <= 0) return
    val start = withFrameMillis { it }
    var lastTick = Long.MIN_VALUE / 2
    while (true) {
        val now = withFrameMillis { it }
        val elapsed = now - start
        if (elapsed >= total) return
        val i = (from + elapsed / TYPE_MS_PER_CHAR).toInt().coerceIn(0, text.length - 1)
        if (now - lastTick >= TICK_MS && !text[i].isWhitespace()) {
            tick()
            lastTick = now
        }
    }
}


/**
 * How long the cursor's card takes to show a final reply [text] whole: each of its pages ([cardPages] of its plain
 * text, [plainText]) typed and then held long enough to read. 0 for blank text. Pure.
 */
fun showMs(text: String): Long = cardPages(plainText(text)).sumOf { typeMs(it) + readMs(it) }

/**
 * [text] cut into card pages of at most [max] characters, whole sentences together; a sentence longer than a page is
 * cut at words into even pieces (marked "…"), so its last page is never a stray word or two. Empty for blank text. Pure.
 */
fun cardPages(text: String, max: Int = PAGE_CHARS): List<String> {
    val t = text.trim().replace(SPACES, " ")
    if (t.isEmpty()) return emptyList()
    if (t.length <= max) return listOf(t)
    val pages = ArrayList<String>()
    val page = StringBuilder()
    fun flush() {
        if (page.isNotEmpty()) pages += page.toString()
        page.setLength(0)
    }
    for (sentence in SENTENCE_END.split(t)) {
        var rest = sentence.trim()
        if (rest.isEmpty()) continue
        while (rest.length > max) {
            flush()
            // 127 characters make two pages of about 64, not 105 and a dangling 22.
            val pieces = (rest.length + max - 1) / max
            val target = minOf(max, (rest.length + pieces - 1) / pieces + max / 12)
            var cut = rest.lastIndexOf(' ', target).takeIf { it > target / 2 } ?: target
            // Never between the two halves of an emoji.
            if (cut < rest.length && Character.isLowSurrogate(rest[cut])) cut--
            pages += rest.substring(0, cut).trimEnd(',', ';', ':', ' ') + "…"
            rest = rest.substring(cut).trimStart()
        }
        if (rest.isEmpty()) continue
        when {
            page.isEmpty() -> page.append(rest)
            page.length + 1 + rest.length <= max -> page.append(' ').append(rest)
            else -> {
                flush()
                page.append(rest)
            }
        }
    }
    flush()
    return pages
}

/**
 * [markdown] as plain words for the cursor's card: no emphasis marks, headings, quotes, list markers, code fences,
 * rules or citation marks; links and images become their text, table rows their cells. Lines run together into
 * sentences (a full stop is added where a heading, list item or row ended without one). Idempotent on plain text.
 */
fun plainText(markdown: String): String {
    val lines = com.phoneuse.model.WebSearch.stripMarks(markdown).replace("\r\n", "\n").split('\n')
    data class Piece(val text: String, val structural: Boolean)
    val pieces = ArrayList<Piece>()
    var inFence = false
    for (raw in lines) {
        val t = raw.trim()
        if (FENCE.matches(t)) {
            inFence = !inFence
            continue
        }
        if (inFence) {
            if (t.isNotEmpty()) pieces += Piece(t, true)
            continue
        }
        if (t.isEmpty() || RULE.matches(t) || TABLE_RULE.matches(t) || LINK_DEFINITION.matches(t)) continue
        var line = t
        var structural = false
        for (marker in BLOCK_MARKERS) {
            val stripped = marker.replace(line, "")
            if (stripped != line) {
                line = stripped
                structural = true
            }
        }
        if (line.startsWith("|") || line.count { it == '|' } >= 2) {
            line = line.trim('|').split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
            structural = true
        }
        line = inline(line).trim()
        if (line.isNotEmpty()) pieces += Piece(line, structural)
    }
    val out = StringBuilder()
    for ((i, piece) in pieces.withIndex()) {
        if (i > 0) {
            val before = pieces[i - 1]
            val ends = before.text.last() in ".!?…:;,。"
            val startsAnew = piece.text.first().let { it.isUpperCase() || it.isDigit() }
            out.append(if (!ends && (before.structural || piece.structural || startsAnew)) ". " else " ")
        }
        out.append(piece.text)
    }
    return out.toString().replace(SPACES, " ").trim()
}

private fun inline(line: String): String = line
    .replace(IMAGE, "$1")
    .replace(LINK, "$1")
    .replace(REF_LINK, "$1")
    .replace(FOOTNOTE, "")
    .replace(AUTOLINK, "$1")
    .replace(CODE, "$1")
    .replace(BOLD, "$2")
    .replace(STRIKE, "$1")
    .replace(EM_STAR, "$1")
    .replace(EM_UNDER, "$1")
    .replace(BREAK, " ")
    .replace("**", "")

private val SPACES = Regex("\\s+")
private val SENTENCE_END = Regex("(?<=[.!?…。])\\s+")
private val FENCE = Regex("^(```|~~~).*")
private val RULE = Regex("^([-*_])(\\s*\\1){2,}$")
private val TABLE_RULE = Regex("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?$")
private val LINK_DEFINITION = Regex("^\\[[^\\]]+]:\\s+\\S+.*$")
private val BLOCK_MARKERS = listOf(
    Regex("^#{1,6}\\s+"), // ## Heading
    Regex("^(>\\s?)+"), // > quote
    Regex("^[-*+•]\\s+"), // - item
    Regex("^\\d{1,3}[.)]\\s+"), // 1. item
    Regex("^\\[[ xX]]\\s+"), // [ ] task
)
private val IMAGE = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
private val LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")
private val REF_LINK = Regex("\\[([^\\]]+)]\\[[^\\]]*]")
private val FOOTNOTE = Regex("\\[\\^[^\\]]+]")
private val AUTOLINK = Regex("<((?:https?|mailto):[^>\\s]+)>")
private val CODE = Regex("`+([^`]+)`+")
private val BOLD = Regex("(\\*\\*|__)(.+?)\\1")
private val STRIKE = Regex("~~(.+?)~~")
private val EM_STAR = Regex("(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![\\w*])")
private val EM_UNDER = Regex("(?<![\\w_])_(?!\\s)(.+?)(?<!\\s)_(?![\\w_])")
private val BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)

/**
 * What the run's card can page through: everything said this run ([log], oldest first) in card pages, then the open
 * question ([asking]) if a card is asking one. [lastStart] is where the newest said line's pages begin, [askStart]
 * where the question's do (or the end when there is none).
 */
class RunPages(val pages: List<String>, val lastStart: Int, val askStart: Int) {
    /** The page a hold starts on: the one the card is showing. */
    fun start(speech: Speech?, asking: Boolean): Int = when {
        pages.isEmpty() -> 0
        asking -> askStart.coerceAtMost(pages.lastIndex)
        speech?.whole == true -> (lastStart + speech.page).coerceAtMost(pages.lastIndex)
        else -> lastStart.coerceAtMost(pages.lastIndex)
    }

    companion object {
        fun of(log: List<String>, asking: String?): RunPages {
            val pages = ArrayList<String>()
            var lastStart = 0
            for (line in log) {
                lastStart = pages.size
                pages += cardPages(line)
            }
            val askStart = pages.size
            if (asking != null) pages += cardPages(asking)
            return RunPages(pages, lastStart, askStart)
        }
    }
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
 * Types [said] out letter by letter, its first letters with a soft tick where that is welcome ([TypeTicks]), holds it
 * long enough to read, then lets the card go. Null when there is nothing to say.
 *
 * A question ([keep]) is typed whole and stays until it is answered. A final reply ([Said.whole]) is typed whole, one
 * card page after another, each held for reading ([showMs] is the total); with [stay] (the card is held for the
 * person after the run) its last page then stays instead of going. Any other line is its first sentence ([snippet]).
 * The person's own line ([Said.mine]) shows at once and stays.
 */
@Composable
fun rememberSpeech(said: Said?, keep: Boolean = false, stay: Boolean = false): Speech? {
    val context = LocalContext.current
    var speech by remember { mutableStateOf<Speech?>(null) }
    // Read when the reply ends, not when it starts: the hold begins just after the run's last line is said.
    val staying by androidx.compose.runtime.rememberUpdatedState(stay)
    // The hold began after the reply had already played out: bring its last page back.
    LaunchedEffect(stay) {
        val s = said
        if (!stay || speech != null || s == null || !s.whole || s.mine) return@LaunchedEffect
        val pages = cardPages(s.text).filter { it.isNotEmpty() }
        val last = pages.lastIndex.takeIf { it >= 0 } ?: return@LaunchedEffect
        val text = pages[last]
        speech = Speech(text, text, moodOf(text), s.id * KEY_PAGES + last.coerceAtMost(KEY_PAGES.toInt() - 1), last, pages.size, true, false, reveal = false)
    }
    LaunchedEffect(said?.id) {
        val s = said
        if (s == null || s.text.isBlank()) {
            speech = null
            return@LaunchedEffect
        }
        if (s.mine) {
            val t = s.text.trim()
            speech = Speech(t, t, EyeMood.THINK, key = s.id * KEY_PAGES, kept = true, mine = true, reveal = false)
            return@LaunchedEffect
        }
        val pages = when {
            keep -> listOf(s.text.trim())
            s.whole -> cardPages(s.text)
            else -> listOf(snippet(s.text))
        }.filter { it.isNotEmpty() }
        if (pages.isEmpty()) {
            speech = null
            return@LaunchedEffect
        }
        val ticks = TypeTicks.get(context)
        for ((p, text) in pages.withIndex()) {
            val mood = if (keep) EyeMood.ASK else moodOf(text)
            val key = s.id * KEY_PAGES + p.coerceAtMost(KEY_PAGES.toInt() - 1)
            // Set once per page: the card types it in on its own (no state change per letter).
            speech = Speech(text, text, mood, key, p, pages.size, s.whole, keep)
            // The first page only: a long answer that rattles along gets on people's nerves.
            typeAlong(text, tick = if (p == 0) ticks.line() else TypeTicks.NONE)
            if (keep) return@LaunchedEffect
            val lastPage = s.whole && p == pages.lastIndex
            if (lastPage && staying) return@LaunchedEffect
            delay(readMs(text))
            if (lastPage && staying) return@LaunchedEffect
        }
        speech = null
    }
    return speech
}

/** Room in a [Speech.key] for a line's pages. */
private const val KEY_PAGES = 1000L

/**
 * The typing tick: one tiny sample on a small sound pool, played quietly with a little pitch wobble. A line ticks for
 * its first letters and fades out: a sign that something is being said, not a machine running. It counts as a touch
 * sound, so it follows the phone's own volume for those, and Live doesn't take it for music and close the microphone.
 */
internal class TypeTicks(private val context: Context) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    @Volatile private var loaded = false
    private val sound = pool.apply { setOnLoadCompleteListener { _, _, status -> loaded = status == 0 } }
        .load(context, R.raw.type_tick, 1)
    private var flip = false

    /** The ticks of one line; silent when a sound isn't welcome right now (see [SoundManners]). */
    suspend fun line(): () -> Unit {
        if (!loaded || !withContext(Dispatchers.Default) { SoundManners.mayTick(SoundManners.phone(context)) }) return NONE
        var left = LINE_TICKS
        return {
            if (left > 0) {
                val volume = TICK_VOLUME * left / LINE_TICKS
                left--
                flip = !flip
                pool.play(sound, volume, volume, 0, 0, if (flip) 1.0f else 1.08f)
            }
        }
    }

    companion object {
        val NONE: () -> Unit = {}
        private const val TICK_VOLUME = 0.4f

        /** About half a second of ticks (one every [TICK_MS]). */
        private const val LINE_TICKS = 12
        @Volatile private var instance: TypeTicks? = null
        fun get(context: Context): TypeTicks =
            instance ?: synchronized(this) { instance ?: TypeTicks(context.applicationContext).also { instance = it } }
    }
}
