package com.phoneuse.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * A natural-sounding voice that runs on the phone itself: a Piper neural voice (Kristin, US English, trained on
 * public-domain LibriVox recordings) run by sherpa-onnx. It is free, works offline, and is light enough for a
 * low-end phone. The voice is a one-time download of about 21 MB that the user asks for in Settings; until it is
 * there, and for other languages, the system voice is used instead (see [com.phoneuse.app.ReadAloud]).
 */
object NaturalVoice {
    enum class State { MISSING, DOWNLOADING, READY, FAILED }

    private const val TAG = "NaturalVoice"
    private const val DIR = "vits-piper-en_US-kristin-medium-int8"
    private const val MODEL = "en_US-kristin-medium.onnx"
    private const val URL_VOICE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$DIR.tar.bz2"
    private const val SHA256 = "16289d7ee8e6b2311a0a0af6531a55f498f82499644a1bb6fddb991fe6fa950c"
    private const val MAX_BYTES = 40L * 1024 * 1024

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "natural-voice").apply { isDaemon = true } }
    private val _state = MutableStateFlow(State.MISSING)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Download progress, 0..100, while [State.DOWNLOADING]. */
    private val _progress = MutableStateFlow(0)
    val progress: StateFlow<Int> = _progress.asStateFlow()

    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    /** Bumped by every speak and stop: an older reading stops as soon as it notices. */
    private val reading = AtomicInteger(0)
    private var tts: OfflineTts? = null

    @Volatile
    private var track: AudioTrack? = null

    private fun home(context: Context) = File(context.applicationContext.filesDir, "voices")
    private fun voiceDir(context: Context) = File(home(context), DIR)
    private fun installed(context: Context) = File(voiceDir(context), MODEL).isFile && File(voiceDir(context), "tokens.txt").isFile

    /** Reads what is on disk into [state]. Cheap; call when a screen that shows it opens. */
    fun refresh(context: Context) {
        if (_state.value == State.DOWNLOADING) return
        _state.value = if (installed(context)) State.READY else State.MISSING
    }

    /** Downloads the voice (once) in the background. */
    fun download(context: Context) {
        val app = context.applicationContext
        if (_state.value == State.DOWNLOADING || installed(app)) {
            refresh(app)
            return
        }
        _state.value = State.DOWNLOADING
        _progress.value = 0
        worker.execute {
            val archive = File(app.cacheDir, "$DIR.tar.bz2")
            val ok = runCatching {
                fetch(archive)
                unpack(archive, home(app))
                installed(app)
            }.onFailure { Log.w(TAG, "voice download failed", it) }.getOrDefault(false)
            archive.delete()
            if (!ok) voiceDir(app).deleteRecursively()
            _state.value = if (ok) State.READY else State.FAILED
        }
    }

    /** Removes the voice; the system voice reads again. */
    fun remove(context: Context) {
        val app = context.applicationContext
        stop()
        worker.execute {
            tts?.release()
            tts = null
            voiceDir(app).deleteRecursively()
            _state.value = State.MISSING
        }
    }

    /** Speaks [text] if the voice is installed. False = not handled: the caller uses the system voice. */
    fun speak(context: Context, text: String): Boolean {
        val app = context.applicationContext
        if (!installed(app)) return false
        val id = reading.incrementAndGet()
        track?.let { runCatching { it.pause(); it.flush() } }
        _speaking.value = true
        worker.execute {
            try {
                if (reading.get() == id) play(app, text, id)
            } catch (e: Throwable) {
                Log.w(TAG, "speaking failed", e)
            } finally {
                if (reading.get() == id) _speaking.value = false
            }
        }
        return true
    }

    fun stop() {
        reading.incrementAndGet()
        track?.let { runCatching { it.pause(); it.flush() } }
        _speaking.value = false
    }

    private fun play(context: Context, text: String, id: Int) {
        val engine = tts ?: load(context).also { tts = it }
        val out = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(engine.sampleRate())
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(
                AudioTrack.getMinBufferSize(engine.sampleRate(), AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT).coerceAtLeast(16_384),
            )
            .build()
        track = out
        try {
            out.play()
            // Sentence by sentence, so the first words are heard while the rest is still being made.
            for (sentence in sentences(text)) {
                if (reading.get() != id) return
                engine.generateWithCallback(sentence, 0, 1.0f) { samples ->
                    if (reading.get() != id) return@generateWithCallback 0
                    out.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
                    1
                }
            }
            // Let the last buffer play out before the track goes.
            if (reading.get() == id) {
                out.stop()
                var waited = 0
                while (reading.get() == id && out.playState == AudioTrack.PLAYSTATE_PLAYING && waited < 4000) {
                    Thread.sleep(50)
                    waited += 50
                }
            }
        } finally {
            if (track === out) track = null
            runCatching { out.release() }
        }
    }

    private fun load(context: Context): OfflineTts {
        val dir = voiceDir(context)
        val vits = OfflineTtsVitsModelConfig()
        vits.model = File(dir, MODEL).absolutePath
        vits.tokens = File(dir, "tokens.txt").absolutePath
        vits.dataDir = File(dir, "espeak-ng-data").absolutePath
        val model = OfflineTtsModelConfig()
        model.vits = vits
        model.numThreads = 2
        val config = OfflineTtsConfig()
        config.model = model
        return OfflineTts(null, config)
    }

    internal fun sentences(text: String): List<String> =
        text.split(Regex("(?<=[.!?])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }

    private fun fetch(target: File) {
        val connection = URL(URL_VOICE).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        try {
            if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
            val total = connection.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var read = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        read += n
                        if (read > MAX_BYTES) error("download too large")
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        if (total > 0) _progress.value = (read * 100 / total).toInt().coerceIn(0, 99)
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (hash != SHA256) error("checksum mismatch")
        } finally {
            connection.disconnect()
        }
    }

    /** Unpacks the archive under [root], refusing any entry that would land outside it. */
    private fun unpack(archive: File, root: File) {
        root.mkdirs()
        val base = root.canonicalFile
        TarArchiveInputStream(BZip2CompressorInputStream(archive.inputStream().buffered())).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                val out = File(base, entry.name).canonicalFile
                if (!out.path.startsWith(base.path + File.separator)) error("bad entry ${entry.name}")
                if (entry.isDirectory) {
                    out.mkdirs()
                } else if (entry.isFile) {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { tar.copyTo(it) }
                }
            }
        }
    }
}
