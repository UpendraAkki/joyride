package com.phoneuse.app

import android.content.Context
import com.phoneuse.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * DoThis bot's own AI and plans (the server in /server, on Cloudflare). Free: live tasks on the person's own key,
 * plus [TRIAL_TASKS] demo tasks on our AI. Plus (monthly, yearly, or Own it once): own key, and pays for shortcuts
 * and routines, never for usage. Pro: our AI, nothing to set up. The app talks to our AI as an OpenAI-compatible
 * server ([OPENAI_BASE]) with the install's token as the key, so the agent needs nothing new. Each run sends one
 * [taskId] (X-Task-Id): the server counts tasks, not calls. A 402 opens the paywall.
 */
object HostedPlan {
    const val BASE = BuildConfig.HOSTED_BASE
    const val OPENAI_BASE = BASE + "openai/"
    const val MODEL = "gemini-flash-lite-latest"
    const val TRIAL_TASKS = 3

    const val PRODUCT_PLUS_MONTHLY = "dothis_plus_monthly" // $7.99 / month
    const val PRODUCT_PLUS_YEARLY = "dothis_plus_yearly" // $59.99 / year
    const val PRODUCT_OWN_IT = "dothis_own_it" // $99 once (founder price, then $129)
    const val PRODUCT_PRO = "dothis_pro_monthly" // $19.99 / month
    const val PRODUCT_PRO_YEARLY = "dothis_pro_yearly" // $149.99 / year
    /** The old own-key subscription; anyone who bought it keeps Plus. */
    const val PRODUCT_BYOK = "dothis_byok_monthly"

    /** Products that run on the person's own key: once bought, the next step is their key. */
    val OWN_KEY_PRODUCTS = setOf(PRODUCT_PLUS_MONTHLY, PRODUCT_PLUS_YEARLY, PRODUCT_OWN_IT, PRODUCT_BYOK)

    /** Shortcuts a free install may save; past it, saving opens the plans (shortcuts already saved keep working). */
    const val FREE_SHORTCUTS = 3

    /** The server's count for this install or plan. [resetsAt] (epoch ms) is when it starts over; null when it never does. */
    data class Usage(val plan: String, val used: Int, val limit: Int, val resetsAt: Long? = null)

    private val _usage = MutableStateFlow<Usage?>(null)
    val usage: StateFlow<Usage?> = _usage

    /** True when the paywall should show: the trial or the month's tasks are used up, or a paid feature was asked for. */
    val paywall = MutableStateFlow(false)

    /** Why the paywall is open, for its first line; null for the plain "keep going". */
    val paywallReason = MutableStateFlow<String?>(null)

    /**
     * Whether plans are on sale (the server's SALES switch, from GET /v1/config). Until they are (early access: no
     * Play products yet) the app shows no plans and no limits. Null until read; kept, so it holds offline.
     */
    private val _sales = MutableStateFlow<Boolean?>(null)
    val sales: StateFlow<Boolean?> = _sales

    /** [sales], read from what was kept when the server hasn't been asked yet (early access when never told). */
    fun salesOpen(context: Context): Boolean = _sales.value ?: prefs(context).getBoolean("sales", false)

    /** Plus's extras (more shortcuts, routines that work the phone) are free: early access, or a paid plan. */
    fun unlocked(context: Context): Boolean = !salesOpen(context) || paid(context)

    /** Tests: what the server said about sales (null: not asked yet). */
    internal fun overrideSales(open: Boolean?) {
        _sales.value = open
    }

    private fun setSales(open: Boolean) {
        _sales.value = open
        appContext?.let { it.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("sales", open).apply() }
    }

    /** Opens the paywall saying why (a fourth shortcut, a first routine). Nothing while plans aren't on sale. */
    fun offer(reason: String) {
        if (_sales.value != true) return
        paywallReason.value = reason
        paywall.value = true
    }

    /**
     * Set while the bot is fetching the person's free Gemini key ([KeySetup]): its calls go as a setup run
     * (X-Task-Kind: setup), which never uses a demo task and works on Plus too.
     */
    @Volatile
    var setupRun: Boolean = false

    /** The id of the run in progress, sent as X-Task-Id with each of its model calls. */
    @Volatile
    var taskId: String = newId()
        private set

    /** A new task id: call at the start of each run. */
    fun newTask() { taskId = newId() }

    fun isHosted(baseUrl: String) = baseUrl.startsWith(BASE)

    /**
     * Called by the model client on a 402 from our server. While plans aren't on sale nothing opens: the message
     * points to the person's own free key instead (ModelRetry).
     */
    fun limitReached() {
        if (_sales.value == true) paywall.value = true
    }

    private fun newId() = UUID.randomUUID().toString().replace("-", "")

    private const val PREFS = "hosted_plan"

    private fun prefs(context: Context) = context.applicationContext.also { appContext = it }.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .also { p ->
            if (_sales.value == null) _sales.value = p.getBoolean("sales", false)
            // The last count, so the bar is there at once after a start and offline; [refresh] corrects it.
            if (_usage.value == null) p.getString("plan", null)?.takeIf { p.contains("limit") }?.let { plan ->
                _usage.compareAndSet(null, Usage(plan, p.getInt("used", 0), p.getInt("limit", 0), p.getLong("resets_at", 0L).takeIf { it > 0 }))
            }
        }

    fun token(context: Context): String? = prefs(context).getString("token", null)

    /** The random ID our server knows this install by, so a person can ask to have its records deleted; null before it has one. */
    fun installId(context: Context): String? = token(context)?.let(::installIdOf)

    internal fun installIdOf(token: String): String? = runCatching {
        val payload = String(java.util.Base64.getUrlDecoder().decode(token.split('.')[1]))
        Json.parseToJsonElement(payload).jsonObject["iid"]!!.jsonPrimitive.content
    }.getOrNull()

    /**
     * Plus or Pro, as the server last said (kept, so it holds offline and right after a restart). Only gates the
     * extras (saving more shortcuts, routines); live tasks never ask.
     */
    fun paid(context: Context): Boolean {
        val plan = _usage.value?.plan ?: prefs(context).getString("plan", null)
        return plan == "plus" || plan == "pro" || plan == "byok"
    }

    /** The app's client (its connections and threads), with short waits: nothing here may hold a screen up for long. */
    private val http by lazy {
        AppGraph.http.newBuilder().callTimeout(30, TimeUnit.SECONDS).build()
    }
    private val json = Json { ignoreUnknownKeys = true }
    private val JSON_TYPE = "application/json".toMediaType()

    /**
     * Starts the free trial: gets a token from the server (once per install) and makes our AI the provider.
     * Returns null when it worked, or what went wrong, for the person.
     */
    suspend fun startTrial(context: Context, settings: SettingsStore): String? = withContext(Dispatchers.IO) {
        val token = try {
            register(context)
        } catch (e: Refused) {
            return@withContext com.phoneuse.i18n.tr("Our server didn't answer (${e.status}). Try again in a minute.", "서버가 응답하지 않아요 (${e.status}). 잠시 뒤 다시 해 주세요.")
        } catch (e: Exception) {
            return@withContext com.phoneuse.i18n.tr("Can't reach our server. Check the internet and try again.", "서버에 연결할 수 없어요. 인터넷을 확인하고 다시 해 주세요.")
        }
        settings.saveCompatibleServer(OPENAI_BASE, token)
        settings.setAuthMode(AuthMode.COMPATIBLE)
        settings.setModel(MODEL)
        null
    }

    /**
     * This install's token, from the server the first time (then kept). Only the token: the provider and model stay
     * as they are, so someone on their own Gemini key can buy a plan without being moved to our AI. Blocking; throws
     * [Refused] or an IO/parse error.
     */
    private fun register(context: Context): String {
        token(context)?.let { return it }
        val token = http.newCall(Request.Builder().url(BASE + "register").post("{}".toRequestBody(JSON_TYPE)).build()).execute().use {
            if (!it.isSuccessful) throw Refused(it.code)
            val o = json.parseToJsonElement(it.body!!.string()).jsonObject
            read(o)
            o["token"]!!.jsonPrimitive.content
        }
        prefs(context).edit().putString("token", token).apply()
        return token
    }

    private class Refused(val status: Int) : Exception("register refused: $status")

    /** Refreshes [sales] and [usage] from the server; quietly does nothing offline. */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        prefs(context)
        // No token needed: an install on its own key never registers, and still learns when plans go on sale.
        runCatching {
            http.newCall(Request.Builder().url(BASE + "config").build()).execute().use {
                if (it.isSuccessful) json.parseToJsonElement(it.body!!.string()).jsonObject["sales"]?.jsonPrimitive?.booleanOrNull?.let(::setSales)
            }
        }
        readUsage(context)
    }

    /** Reads the count again: after every task on our AI, so the usage bar is right as soon as the task ends. */
    suspend fun refreshUsage(context: Context) = withContext(Dispatchers.IO) { readUsage(context) }

    private fun readUsage(context: Context) {
        val token = token(context) ?: return
        runCatching {
            http.newCall(Request.Builder().url(BASE + "usage").header("Authorization", "Bearer $token").build()).execute().use {
                if (it.isSuccessful) read(json.parseToJsonElement(it.body!!.string()).jsonObject)
            }
        }
    }

    /**
     * Sends a Play purchase to the server, which checks it with Google. True when the plan is now active. An install
     * that never started the trial (set up with its own Gemini key) registers first: without a token the purchase
     * would never be confirmed nor acknowledged, and Google refunds it after 3 days.
     */
    suspend fun confirmPurchase(context: Context, purchaseToken: String, productId: String): Boolean = withContext(Dispatchers.IO) {
        val token = runCatching { register(context) }.getOrNull() ?: return@withContext false
        val body = kotlinx.serialization.json.buildJsonObject {
            put("purchaseToken", kotlinx.serialization.json.JsonPrimitive(purchaseToken))
            put("productId", kotlinx.serialization.json.JsonPrimitive(productId))
        }.toString()
        runCatching {
            http.newCall(
                Request.Builder().url(BASE + "purchase").header("Authorization", "Bearer $token").post(body.toRequestBody(JSON_TYPE)).build(),
            ).execute().use {
                if (it.isSuccessful) read(json.parseToJsonElement(it.body!!.string()).jsonObject)
                it.isSuccessful
            }
        }.getOrDefault(false).also { if (it) paywall.value = false }
    }

    /**
     * Whether a routine may be saved now. Free keeps simple reminders; routines that work the phone are Plus. Editing
     * a routine already saved is always allowed (nothing a person has is ever locked).
     */
    fun mayAddRoutine(context: Context, isNew: Boolean, needsDevice: Boolean): Boolean =
        !isNew || !needsDevice || unlocked(context)

    /**
     * Whether the shortcut [name] may be saved: free saves up to [FREE_SHORTCUTS] named shortcuts (saving one again
     * under the same name is a change, not a new one). Shortcuts already saved keep working whatever the plan.
     */
    fun mayAddShortcut(context: Context, name: String): Boolean {
        if (unlocked(context)) return true
        val taught = prefs(context).getStringSet("shortcuts", emptySet()).orEmpty()
        return name.lowercase() in taught || taught.size < FREE_SHORTCUTS
    }

    /** True when [task] is a shortcut the person saved by name (kept even when a replay fails). */
    fun isShortcut(context: Context, task: String): Boolean =
        task.lowercase() in prefs(context).getStringSet("shortcuts", emptySet()).orEmpty()

    /** Counts a named shortcut the person saved ([mayAddShortcut]). */
    fun shortcutSaved(context: Context, name: String) {
        val p = prefs(context)
        p.edit().putStringSet("shortcuts", p.getStringSet("shortcuts", emptySet()).orEmpty() + name.lowercase()).apply()
    }

    @Volatile
    private var appContext: Context? = null

    private fun read(o: JsonObject) {
        o["sales"]?.jsonPrimitive?.booleanOrNull?.let(::setSales)
        val plan = o["plan"]?.jsonPrimitive?.content ?: return
        val resetsAt = o["resets_at"]?.jsonPrimitive?.contentOrNull?.let { at -> runCatching { Instant.parse(at).toEpochMilli() }.getOrNull() }
        val now = Usage(plan, o["used"]?.jsonPrimitive?.intOrNull ?: 0, o["limit"]?.jsonPrimitive?.intOrNull ?: 0, resetsAt)
        _usage.value = now
        appContext?.let {
            prefs(it).edit().putString("plan", plan).putInt("used", now.used).putInt("limit", now.limit).putLong("resets_at", resetsAt ?: 0L).apply()
        }
    }
}
