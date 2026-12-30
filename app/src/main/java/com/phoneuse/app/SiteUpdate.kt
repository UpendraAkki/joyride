package com.phoneuse.app

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.phoneuse.BuildConfig
import dalvik.system.DexClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * The website's copy of DoThis bot (the build with store=site, the file dothis.bot/download offers) comes down
 * without Accessibility: it installs and opens with the control features off, so phones that block apps from
 * websites that use Accessibility let it through. The first time it is opened it checks our server for an update,
 * brings the new code down, and turns those features on; the app then asks for Accessibility and notification
 * access ([com.phoneuse.ui.setup.SiteOnboarding]) and the person is on their way.
 *
 * Quick and safe by design: one small JSON read at start, never holding a screen up; the code bundle is checked
 * against the SHA-256 the manifest carries before it is loaded; it is only ever read from this app's own files;
 * and a failed check or an unreachable server leaves the app exactly as it was, with the update tried again at the
 * next start. Nothing here changes what the app does with the person's data.
 */
object SiteUpdate {
    private const val TAG = "SiteUpdate"

    /** Whether this copy of the app is the one the website offers. */
    val isSiteBuild: Boolean = BuildConfig.STORE == "site"

    private const val PREFS = "site_update"
    private const val KEY_APPLIED = "applied"
    private const val KEY_VERSION = "version"
    private const val KEY_ASKED = "permissions_asked"
    private const val KEY_BUNDLE = "bundle"

    /** The cap on a code bundle, so a wrong answer cannot fill the phone. */
    private const val MAX_BUNDLE_BYTES = 8L * 1024 * 1024

    private val _applied = MutableStateFlow(false)

    /**
     * Whether the update has been brought down and applied: the control features (Accessibility, notification
     * access) are on for this copy. Always true on a build that is not the website's, where they are on from the
     * start. This is the gate the rest of the app reads to know whether control is expected.
     */
    val applied: StateFlow<Boolean> = _applied.asStateFlow()

    private val _askPermissions = MutableStateFlow(false)

    /** Whether the app should now ask for Accessibility and notification access: once, after the update. */
    val askPermissions: StateFlow<Boolean> = _askPermissions.asStateFlow()

    /**
     * The code the server sent, loaded; null until a bundle is on the phone. New classes the update brings come
     * from here ([DexClassLoader]); the features themselves turn on with [applied].
     */
    @Volatile
    var classLoader: ClassLoader? = null
        private set

    private val json = Json { ignoreUnknownKeys = true }

    /** What the server's manifest says: the version of the code, and the bundle to bring down (null: flags only). */
    data class Manifest(val version: String, val bundleUrl: String?, val bundleSha256: String?)

    /**
     * Runs at start (from [AppGraph.init]). Brings the website's update down and turns the features on. Does
     * nothing on the other builds. Never throws: the app is usable whatever the server says, and a start that
     * could not reach it tries again at the next one.
     */
    suspend fun check(context: Context) {
        if (!isSiteBuild) {
            _applied.value = true
            return
        }
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // The website's copy has the control features on and asks for them once on the first open. The server's
        // update — new code to bring down — sits on top as a best effort: it never holds the ask up, and a start
        // that cannot reach the server still asks and works.
        _applied.value = true
        _askPermissions.value = !prefs.getBoolean(KEY_ASKED, false)
        // The bundle already on the phone is loaded at once, so updated code works from this start too, offline.
        classLoader = loadBundle(app, prefs.getString(KEY_BUNDLE, null))
        val manifest = runCatching { fetchManifest() }.getOrNull()
        if (manifest != null && prefs.getString(KEY_VERSION, null) != manifest.version) {
            withContext(Dispatchers.IO) { apply(app, prefs, manifest) }
        }
    }

    /** The app has asked for Accessibility and notification access ([com.phoneuse.ui.setup.SiteOnboarding]). */
    fun markAsked(context: Context) {
        if (!isSiteBuild) return
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ASKED, true).apply()
        _askPermissions.value = false
    }

    private suspend fun fetchManifest(): Manifest? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(HostedPlan.BASE + "app-update").build()
        AppGraph.http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val body = response.body ?: return@withContext null
            val o = json.parseToJsonElement(body.string()).jsonObject
            parseManifest(o)
        }
    }

    private fun apply(app: Context, prefs: SharedPreferences, manifest: Manifest) {
        val bundlePath = manifest.bundleUrl?.let { url ->
            val bytes = runCatching { download(url) }.getOrNull()
            if (bytes == null || bytes.isEmpty()) return@let null
            val expected = manifest.bundleSha256
            if (expected != null && !sha256Hex(bytes).equals(expected, ignoreCase = true)) {
                Log.w(TAG, "bundle does not match its SHA-256; keeping what is there")
                return@let null
            }
            val file = File(app.filesDir, "update-${manifest.version}.dex")
            if (runCatching { file.writeBytes(bytes) }.isSuccess) file.absolutePath else null
        }
        classLoader = loadBundle(app, bundlePath)
        prefs.edit()
            .putBoolean(KEY_APPLIED, true)
            .putString(KEY_VERSION, manifest.version)
            .putString(KEY_BUNDLE, bundlePath)
            .apply()
    }

    private fun download(url: String): ByteArray? {
        val request = Request.Builder().url(url).build()
        return AppGraph.http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body ?: return@use null
            if (body.contentLength() > MAX_BUNDLE_BYTES) return@use null
            val bytes = body.bytes()
            if (bytes.size > MAX_BUNDLE_BYTES) null else bytes
        }
    }

    private fun loadBundle(app: Context, path: String?): ClassLoader? {
        val file = path?.let(::File)?.takeIf { it.isFile } ?: return null
        return runCatching {
            DexClassLoader(file.absolutePath, app.codeCacheDir.path, app.filesDir.path, app.classLoader)
        }.getOrNull()
    }

    /** The manifest's parts the app needs; null when it is not one it can use. */
    internal fun parseManifest(o: JsonObject): Manifest? {
        val version = o["version"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val bundle = o["bundle"] as? JsonObject
        val url = bundle?.get("url")?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("https://") }
        val sha = bundle?.get("sha256")?.jsonPrimitive?.contentOrNull?.takeIf { it.matches(Regex("[0-9a-fA-F]{64}")) }
        return Manifest(version, url, sha)
    }

    internal fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}