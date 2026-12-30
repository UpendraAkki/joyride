package com.phoneuse.voice

import android.content.Context
import android.util.Log
import com.phoneuse.app.AppGraph
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request

/** One downloadable speech model: [bytes] to download, checked against [sha256], for [languages]. */
data class VoicePack(val name: String, val bytes: Long, val sha256: String, private val languages: String) {
    val codes: List<String> = languages.split(' ')
}

/** Where a language's model stands, as the mic draws it. */
sealed interface PackState {
    /** This phone or language has none: the phone's own recognizer hears it. */
    data object Unsupported : PackState

    /** Not here yet. [asked]: the person already said not now, so the mic does not bring it up again. */
    data class Missing(val asked: Boolean) : PackState

    /** 0..1. The phone's own recognizer hears them meanwhile. */
    data class Downloading(val progress: Float) : PackState
    data object Failed : PackState
    data object Ready : PackState
}

/**
 * The on-device speech models (TinyASR by Telegram, Apache-2.0), one per group of languages. The app ships without any:
 * the mic offers the one for the person's language, and only that one is downloaded, once they say yes. A download that
 * was cut off goes on from where it was.
 */
object VoicePacks {
    /** A pack that is here, and the language to hear with it. */
    data class Voice(val pack: VoicePack, val language: String)

    /** The files never change under this address, so their hashes hold. */
    private const val BASE = "https://huggingface.co/TelegramMessenger/TinyASR/resolve/0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239/models/"
    private const val VAD = "silero_vad.onnx"
    private const val VAD_BYTES = 1_936_861L
    private const val VAD_SHA = "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13"

    val ALL = listOf(
        VoicePack("en-ru-uk", 33_400_935, "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53", "en ru uk"),
        VoicePack("en-es-it-pt", 32_201_841, "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20", "es it pt"),
        VoicePack("fr-de", 32_274_593, "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226", "fr de"),
        VoicePack("hi-mr-ur", 31_845_582, "e3e961db0dfb0fc7508b70015280a1e7aae97d5a458840ca08b7d475e59a94ed", "hi mr ur"),
        VoicePack("ta-te-kn-ml", 38_749_394, "650a602c38c3472f0edc7aed79419fa059dc1b8887dc2e49e2333503add04853", "ta te kn ml"),
        VoicePack("gu-bn-pa-si-or-as", 38_290_793, "5199fb8981ed019731d7baa1b078043607814b9c10ee76f0ef741a4583d9c83d", "gu pa si or as"),
        VoicePack("bn", 35_834_382, "acf676cdf33b97072f83224a5af7af105f1a4d86d7e448b6a4afc5d387cba791", "bn"),
        VoicePack("ar", 31_288_180, "ab77dcb6a17fd2b4b0d0ecf1534f6b1147ab28dbabcd6e5a4c4340bdd5eeb4e3", "ar"),
        VoicePack("ko", 37_771_646, "90628502ceb88b0d06f7d47a0d01f2a2c5be7ff5df940050c8a58837396a24f0", "ko"),
        VoicePack("ja", 38_764_152, "a45ae9ceefd835f445129186d305162ee40a2c7603b2c8bd762e4a51cbb303d7", "ja"),
        VoicePack("zh", 37_248_428, "533cd1ccf30fc6f4e0308dfa81f80f0323bacc51a927c1850a24e7a8e176bb59", "zh"),
        VoicePack("yue", 39_728_127, "8e7cce5aed5c546930259bb7f0eb5073b72194c2a403775b5b30e00c32fec29e", "yue"),
        VoicePack("id-ms", 31_307_736, "5f4dc3a9a59b4ffbac3dfcef3cbd487c1859cb3967f38c1400e7a85230ae7eac", "id ms"),
        VoicePack("vi", 36_794_068, "57435cb0ccc03aabd571b15fe550dcb5474f7abc75d4e7f541aaa7d5cf6d25fe", "vi"),
        VoicePack("th-lo", 36_804_870, "0293cfe94a3a344c308365e348570427d6436f7bcc737da961d69eedc4c2b7d8", "th lo"),
        VoicePack("tr-az", 31_313_496, "8c24de3262e4615cb0734a32be7ebf9e48eaddf60d9a9bfd4f95d16bb0691a78", "tr az"),
        VoicePack("fa", 35_815_690, "88dce8f9af55e337f325834222808017fe5764a35e5a8ac52375b4779808e71f", "fa"),
        VoicePack("he", 37_799_563, "dcda824d137c690816796803af6dfccaab82beb3a1d9387e446803b12aa2d365", "he"),
        VoicePack("pl-cs-sk", 31_813_763, "66ecf9a7b787e9dc77e8b1eb56357e38f309101ea8c531825b34961f8da891fd", "pl cs sk"),
        VoicePack("nl-sv-no-da-is-af", 38_278_216, "f3953e13b986071c11fc333ae6d9ca973fc0a67e9364fb5203e4ac7082e8d234", "nl sv no da is af"),
        VoicePack("hu-fi-et", 37_774_766, "1a9748a89206e1dd0d34111d36e9c26e6ce81118da9258287601adcaaebca353", "hu fi et"),
        VoicePack("ro-sq", 36_809_390, "3ded1e7a2330cf38ebabbf1521d90f91ab6f3c32fbf01be009910fc190546d91", "ro sq"),
        VoicePack("bg-sr-hr-bs-sl-mk", 36_792_910, "5a0818f88129b4ca15a6e5684901329a056661d9b8b8025d69ac8bb242d9d189", "bg sr hr bs sl mk"),
        VoicePack("el", 35_845_004, "d3f8672c1908d2bcc34c92ee33b32ea89deea0c0e94559b923d5b4a7f3cc2361", "el"),
        VoicePack("lt-lv", 36_807_639, "908d833e27a77289c20ff114b9567e45836d33eb7b79af037df649906b7d6991", "lt lv"),
        VoicePack("be", 36_771_925, "550c75a2e67f7d9a8f9a294a30d174ea3d4e6823035ce7905581f034c406f744", "be"),
        VoicePack("ka-hy", 36_813_389, "28977ea8f4dae34968e1bc8f717dc8c34773fdbad97e5991c4fa369e22e5d73b", "ka hy"),
        VoicePack("kk-ky", 37_766_858, "9af0bc3bb49824d7c5e02a9f81118b19d5d8984af75479a8ab18e8e0ccc7bd12", "kk ky"),
        VoicePack("uz", 34_192_838, "28593eb4d94907077162a508c3953913e25ee1ae7e1c49888812e86e4a955546", "uz"),
        VoicePack("mn", 36_715_471, "4ad0c074a4996f2e7de27a96504b5967fb53dc218b1c701c7c7b34d87f50f295", "mn"),
        VoicePack("tg", 36_742_394, "362f72d70df36b7c7dfeb78b440165d2c3035468dcb39eed0997aa371ebe2f69", "tg"),
        VoicePack("tk", 36_778_359, "17c8a03f92f6a80f3d20536fea81b685b8fe801f7b2226c767cf0f27fb27c967", "tk"),
        VoicePack("my", 35_838_550, "d0deec7b8c745e5f66424c3b98e745d300b0c5f881372a040216dfcbdffda7ce", "my"),
        VoicePack("am", 36_730_123, "51a75b6df8bdc1b1d220015c5a9849499dfe63b8e1c59b7e9d4fa5777f6bb827", "am"),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private var job: Job? = null

    /** The pack being downloaded, or the last one that failed. */
    private data class Work(val pack: VoicePack, val progress: Float, val failed: Boolean = false)

    private val _work = MutableStateFlow<Work?>(null)
    private val _changes = MutableStateFlow(0)

    /** Changes whenever [state] may answer differently. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    /** The pack for a language tag, and the model's own code for it. */
    fun packFor(tag: String): Voice? {
        val locale = Locale.forLanguageTag(tag)
        // Android's older codes, and the written forms of Norwegian.
        val language = when (val l = locale.language) {
            "iw" -> "he"
            "in" -> "id"
            "nb", "nn" -> "no"
            else -> l
        }
        // Traditional characters are not what this model is asked to write.
        if (language == "zh" && (locale.country in setOf("TW", "HK", "MO") || locale.script == "Hant")) return null
        return ALL.firstOrNull { language in it.codes }?.let { Voice(it, language) }
    }

    /** Call once at app start: goes on with a download the person had asked for. */
    fun start(context: Context) {
        app = context.applicationContext
        val wanted = prefs().getString(WANTED, null) ?: return
        ALL.firstOrNull { it.name == wanted }?.let { if (!isHere(it)) download(it) }
    }

    /** The model for [tag] when it can be used now. */
    fun ready(tag: String): Voice? = packFor(tag)?.takeIf { started() && SpeechEngine.available && isHere(it.pack) }

    fun anyReady(): Boolean = started() && SpeechEngine.available && ALL.any(::isHere)

    fun state(tag: String): PackState {
        val pack = packFor(tag)?.pack
        if (pack == null || !started() || !SpeechEngine.available) return PackState.Unsupported
        if (isHere(pack)) return PackState.Ready
        val work = _work.value?.takeIf { it.pack == pack }
        return when {
            work == null -> PackState.Missing(asked = prefs().getBoolean(DECLINED, false))
            work.failed -> PackState.Failed
            else -> PackState.Downloading(work.progress)
        }
    }

    /** What the person is asked to download for [tag], in whole megabytes. */
    fun megabytes(tag: String): Int = (((packFor(tag)?.pack?.bytes ?: 0L) + VAD_BYTES) / 1_000_000.0).let { kotlin.math.ceil(it).toInt() }

    /** They said yes. */
    fun download(tag: String) {
        packFor(tag)?.let { download(it.pack) }
    }

    /** Not now: the mic leaves them alone; Settings still has it. */
    fun decline() {
        prefs().edit().putBoolean(DECLINED, true).remove(WANTED).apply()
        // Also after a download that failed: "not now" ends it.
        if (_work.value?.failed == true) _work.value = null
        changed()
    }

    /** Stops a download, or removes the model and gives its space back. */
    fun remove(tag: String) {
        val pack = packFor(tag)?.pack ?: return
        if (_work.value?.pack == pack) {
            job?.cancel()
            _work.value = null
        }
        prefs().edit().remove(WANTED).putBoolean(DECLINED, true).apply()
        SpeechThread.forget(pack)
        model(pack).delete()
        part("${pack.name}.tzf.gz").delete()
        changed()
    }

    fun model(pack: VoicePack) = File(folder(), "${pack.name}.tzf")
    fun vad() = File(folder(), VAD)

    // A file has its final name only once it is whole and checked.
    private fun isHere(pack: VoicePack) = model(pack).exists() && vad().exists()

    private fun download(pack: VoicePack) {
        if (_work.value?.let { it.pack == pack && !it.failed } == true) return
        job?.cancel()
        prefs().edit().putString(WANTED, pack.name).remove(DECLINED).apply()
        show(Work(pack, 0f))
        job = scope.launch {
            try {
                if (folder().usableSpace < SPACE) throw IOException("not enough space")
                val all = (pack.bytes + VAD_BYTES).toFloat()
                if (!vad().exists()) fetch("$VAD.gz", VAD_SHA, vad()) { show(Work(pack, it / all)) }
                fetch("${pack.name}.tzf.gz", pack.sha256, model(pack)) { show(Work(pack, (VAD_BYTES + it) / all)) }
                // One model at a time: the one for a language they no longer speak goes.
                ALL.filter { it != pack }.forEach {
                    SpeechThread.forget(it)
                    model(it).delete()
                    part("${it.name}.tzf.gz").delete()
                }
                prefs().edit().remove(WANTED).apply()
                _work.value = null
                changed()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "the voice download stopped", e)
                show(Work(pack, 0f, failed = true))
            }
        }
    }

    /** Downloads [file], going on from an earlier try, checks it and unpacks it to [to]. */
    private suspend fun fetch(file: String, sha256: String, to: File, onBytes: (Long) -> Unit) {
        val context = kotlin.coroutines.coroutineContext
        val part = part(file)
        val from = part.length()
        val request = Request.Builder().url(BASE + file).apply { if (from > 0) header("Range", "bytes=$from-") }.build()
        // No limit on the whole call: a slow connection may need many minutes.
        AppGraph.http.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build().newCall(request).execute().use { r ->
            // 416: nothing is missing any more.
            if (!r.isSuccessful && r.code != 416) throw IOException("HTTP ${r.code}")
            if (r.code != 416) {
                val append = r.code == 206
                var have = if (append) from else 0L
                java.io.FileOutputStream(part, append).use { out ->
                    val input = r.body.byteStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (!context.isActive) throw CancellationException()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        have += n
                        onBytes(have)
                    }
                }
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val fresh = File(folder(), "${to.name}.new")
        part.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != sha256) {
            part.delete()
            throw IOException("$file came damaged")
        }
        GZIPInputStream(part.inputStream().buffered()).use { input -> fresh.outputStream().use { input.copyTo(it) } }
        if (!fresh.renameTo(to)) throw IOException("could not keep $file")
        part.delete()
    }

    private fun show(work: Work) {
        val before = _work.value
        // The ring moves in steps of half a percent: more would only redraw it.
        if (before != null && before.pack == work.pack && before.failed == work.failed && work.progress > 0f && work.progress - before.progress in 0f..0.005f) return
        _work.value = work
        changed()
    }

    private fun changed() {
        synchronized(this) { _changes.value++ }
    }

    private fun started() = ::app.isInitialized
    private fun folder() = File(app.noBackupFilesDir, "voice").apply { mkdirs() }
    private fun part(file: String) = File(folder(), "$file.part")
    private fun prefs() = app.getSharedPreferences("voice_packs", Context.MODE_PRIVATE)

    private const val TAG = "VoicePacks"
    private const val WANTED = "wanted"
    private const val DECLINED = "declined"

    /** The download and the unpacked model side by side, with room to spare. */
    private const val SPACE = 120_000_000L
}
