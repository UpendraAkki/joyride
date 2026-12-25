package com.phoneuse.app

import android.content.Context
import com.phoneuse.BuildConfig
import com.phoneuse.plans.Bought
import com.phoneuse.plans.Price
import com.phoneuse.plans.Product
import com.phoneuse.plans.time
import com.phoneuse.plans.word
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * DoThis bot's own AI and plans (the server in /server, on Cloudflare). Free: live tasks on the person's own key,
 * plus [TRIAL_TASKS] demo tasks on our AI. Plus (monthly, yearly, or once for good): own key, and pays for shortcuts
 * and routines, never for usage. Pro: our AI, nothing to set up. The app talks to our AI as an OpenAI-compatible
 * server ([OPENAI_BASE]) with the install's token as the key, so the agent needs nothing new. Each run sends one
 * [taskId] (X-Task-Id): the server counts tasks, not calls. Buying is in [com.phoneuse.plans.Plans].
 */
object HostedPlan {
    const val BASE = BuildConfig.HOSTED_BASE
    const val OPENAI_BASE = BASE + "openai/"
    const val MODEL = "gemini-flash-lite-latest"
    const val TRIAL_TASKS = 3

    /** What Pro includes in a month (the server's PRO_TASKS_PER_MONTH). */
    const val PRO_TASKS = 300

    /** Whether this copy of the app sells in Google Play. Every other one sells on the web. */
    val IN_PLAY: Boolean = BuildConfig.STORE == "play"

    /** Shortcuts a free install may save; past it, saving opens the plans (shortcuts already saved keep working). */
    const val FREE_SHORTCUTS = 3

    /**
     * The server's count for this install or plan. [resetsAt] (epoch ms) is when it starts over; null when it never does.
     * [packTasks]: the tasks of the packs they bought, used or not; they are part of [limit].
     */
    data class Usage(val plan: String, val used: Int, val limit: Int, val resetsAt: Long? = null, val packTasks: Int = 0)

    private val _usage = MutableStateFlow<Usage?>(null)
    val usage: StateFlow<Usage?> = _usage

    private val _bought = MutableStateFlow<Bought?>(null)

    /** The plan this install has bought, and how it goes on; null without one. */
    val bought: StateFlow<Bought?> = _bought

    private val _webPrices = MutableStateFlow<Map<Product, Price>?>(null)

    /** What the web shop asks in this country, where that isn't the price list; null until our server was asked. */
    val webPrices: StateFlow<Map<Product, Price>?> = _webPrices

    /** What the web shop sells now, by [Product.id]; null until our server said so (then what was kept holds). */
    @Volatile
    private var onSale: Set<String>? = null

    /**
     * Whether a pack of tasks can be bought here: only on the web, and only once our server says its shop has it.
     * Never beside Plus, whose tasks run on the person's own key.
     */
    fun sellsPack(context: Context, pack: Product = Product.PACK_60): Boolean {
        if (IN_PLAY || !salesOpen(context)) return false
        val sold = onSale ?: prefs(context).getStringSet("products", emptySet()).orEmpty()
        return pack.id in sold && _bought.value?.product?.pro != false
    }

    /** Tests: what the shop sells (null: not asked yet). */
    internal fun overrideOnSale(ids: Set<String>?) {
        onSale = ids
    }

    /** The web shop's page where buyers find their plan's code; null while there is none. */
    @Volatile
    var codePage: String? = null
        private set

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

    private fun newId() = UUID.randomUUID().toString().replace("-", "")

    private const val PREFS = "hosted_plan"
    private const val OUT_UNTIL = "out_until"

    private fun prefs(context: Context) = context.applicationContext.also { appContext = it }.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .also { p ->
            if (_sales.value == null) _sales.value = p.getBoolean("sales", false)
            // The last count, so the bar is there at once after a start and offline; [refresh] corrects it.
            if (_usage.value == null) p.getString("plan", null)?.takeIf { p.contains("limit") }?.let { plan ->
                _usage.compareAndSet(null, Usage(plan, p.getInt("used", 0), p.getInt("limit", 0), p.getLong("resets_at", 0L).takeIf { it > 0 }, p.getInt("pack_tasks", 0)))
                _bought.compareAndSet(null, p.getString("bought", null)?.let { b -> runCatching { Bought.of(json.parseToJsonElement(b).jsonObject) }.getOrNull() })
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
        settings.saveCompatibleServer(OPENAI_BASE, token, MODEL)
        settings.setAuthMode(AuthMode.COMPATIBLE)
        null
    }

    /**
     * This install's token, from the server the first time (then kept). Only the token: the provider and model stay
     * as they are, so someone on their own Gemini key can buy a plan without being moved to our AI. Blocking, one at a
     * time (two at once would leave the plan with a token nobody keeps); throws [Refused] or an IO/parse error.
     * [instead]: a token our server doesn't know any more. It is kept until there is a new one.
     */
    @Synchronized
    private fun register(context: Context, instead: String? = null): String {
        token(context)?.let { if (it != instead) return it }
        val token = http.newCall(requestTo("register").post("{}".toRequestBody(JSON_TYPE)).build()).execute().use {
            if (!it.isSuccessful) throw Refused(it.code)
            val o = jsonOf(it)
            read(o)
            o["token"]!!.jsonPrimitive.content
        }
        prefs(context).edit().putString("token", token).apply()
        return token
    }

    private class Refused(val status: Int) : Exception("register refused: $status")

    /** A request to our server, which has to know where this copy of the app sells. */
    private fun requestTo(path: String) = Request.Builder().url(BASE + path).header("X-Shop", if (IN_PLAY) "play" else "web")

    private fun jsonOf(response: Response): JsonObject = json.parseToJsonElement(response.body!!.string()).jsonObject

    /** What our server said to [post]. [status] is 0 when it wasn't reached. */
    internal class Answer(val status: Int, private val body: JsonObject? = null) {
        val ok: Boolean get() = status in 200..299
        fun word(key: String): String? = body?.word(key)
        fun flag(key: String): Boolean = word(key) == "true"
    }

    /**
     * Asks our server for something about this install's plan. The plan in its answer is kept. An install that never
     * used our AI gets its token first: without one, nothing it buys could be found again.
     */
    internal suspend fun post(context: Context, path: String, vararg fields: Pair<String, String>): Answer = withContext(Dispatchers.IO) {
        try {
            val body = JsonObject(fields.associate { (key, value) -> key to JsonPrimitive(value) }).toString().toRequestBody(JSON_TYPE)
            asThisInstall(context, register(context)) { requestTo(path).post(body) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Refused) {
            Answer(e.status)
        } catch (e: Exception) {
            Answer(0)
        }
    }

    /**
     * Sends [request] with [token]. An install our server has no records of any more (they were deleted) gets a new
     * token, once, and our AI goes on with it too; before this nothing worked again until the app was installed anew.
     */
    private suspend fun asThisInstall(context: Context, token: String, request: () -> Request.Builder): Answer {
        fun send(with: String): Answer = http.newCall(request().header("Authorization", "Bearer $with").build()).execute().use {
            val said = runCatching { jsonOf(it) }.getOrNull()
            if (it.isSuccessful && said != null) read(said)
            Answer(it.code, said)
        }
        val answer = send(token)
        // In our server's own words: a 401 from anything in between says nothing about the token.
        if (answer.status != 401 || answer.word("error") != "unauthorized") return answer
        val fresh = register(context, instead = token)
        val settings = AppGraph.settings
        if (settings.compatibleBaseUrl.first() == OPENAI_BASE) settings.saveCompatibleServer(OPENAI_BASE, fresh)
        return send(fresh)
    }

    /** Pro's month was used up, and by now the next one has begun. */
    fun nextMonth(context: Context): Boolean = prefs(context).getLong(OUT_UNTIL, 0L) in 1..System.currentTimeMillis()

    /** [nextMonth] was seen to. */
    fun nextMonthSeen(context: Context) = prefs(context).edit().remove(OUT_UNTIL).apply()

    /** Refreshes [sales] and [usage] from the server; quietly does nothing offline. */
    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        prefs(context)
        // No token needed: an install on its own key never registers, and still learns when plans go on sale.
        runCatching {
            http.newCall(requestTo("config").build()).execute().use {
                if (!it.isSuccessful) return@use
                val config = jsonOf(it)
                config.word("sales")?.let { sales -> setSales(sales == "true") }
                _webPrices.value = com.phoneuse.plans.webPrices(config["prices"] as? JsonObject)
                codePage = config.word("portal")
                val sold = (config["products"] as? JsonArray)?.mapNotNull { id -> (id as? JsonPrimitive)?.contentOrNull }?.toSet().orEmpty()
                onSale = sold
                prefs(context).edit().putStringSet("products", sold).apply()
            }
        }
        readUsage(context)
    }

    /** Reads the count again: after every task on our AI, so the usage bar is right as soon as the task ends. */
    suspend fun refreshUsage(context: Context) = withContext(Dispatchers.IO) { readUsage(context) }

    private suspend fun readUsage(context: Context) {
        val token = token(context) ?: return
        try {
            asThisInstall(context, token) { requestTo("usage") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Offline: the last count stays.
        }
    }

    /**
     * Sends a Play purchase to the server, which checks it with Google. True when the plan is now active. Without that
     * the purchase is never acknowledged either, and Google refunds it after 3 days.
     */
    suspend fun confirmPurchase(context: Context, purchaseToken: String, productId: String): Boolean =
        post(context, "purchase", "purchaseToken" to purchaseToken, "productId" to productId).ok

    /** Routines that work the phone a free install may save: enough to feel what they are, the rest is Plus. */
    const val FREE_ROUTINES = 1

    /**
     * Whether a routine may be saved now. Free keeps simple reminders and [FREE_ROUTINES] routine that works the
     * phone ([have]: how many of those are saved already); more are Plus. Editing a routine already saved is always
     * allowed (nothing a person has is ever locked).
     */
    fun mayAddRoutine(context: Context, isNew: Boolean, needsDevice: Boolean, have: Int): Boolean =
        !isNew || !needsDevice || mayAddRoutine(have, unlocked(context))

    internal fun mayAddRoutine(have: Int, unlocked: Boolean): Boolean = unlocked || have < FREE_ROUTINES

    /**
     * Whether the shortcut [name] may be saved: free saves up to [FREE_SHORTCUTS] named shortcuts (saving one again
     * under the same name is a change, not a new one). Shortcuts already saved keep working whatever the plan.
     */
    fun mayAddShortcut(context: Context, name: String): Boolean {
        if (unlocked(context)) return true
        val taught = shortcuts(context)
        return name.lowercase() in taught || taught.size < FREE_SHORTCUTS
    }

    /**
     * The names of the shortcuts the person saved. They have a file of their own: the plan's file goes into Android's
     * backup (res/xml/backup_rules.xml), and these are the person's words.
     */
    private fun shortcutPrefs(context: Context) = context.applicationContext.getSharedPreferences("shortcuts", Context.MODE_PRIVATE)

    private fun shortcuts(context: Context): Set<String> = shortcutPrefs(context).getStringSet("names", emptySet()).orEmpty()

    /** The person deleted the shortcut [name], or all of them (null): its place is free again. */
    fun shortcutDeleted(context: Context, name: String?) {
        val left = if (name == null) emptySet() else shortcuts(context) - name.lowercase()
        shortcutPrefs(context).edit().putStringSet("names", left).apply()
    }

    /** True when [task] is a shortcut the person saved by name (kept even when a replay fails). */
    fun isShortcut(context: Context, task: String): Boolean =
        task.lowercase() in shortcuts(context)

    /** Counts a named shortcut the person saved ([mayAddShortcut]). */
    fun shortcutSaved(context: Context, name: String) =
        shortcutPrefs(context).edit().putStringSet("names", shortcuts(context) + name.lowercase()).apply()

    @Volatile
    private var appContext: Context? = null

    private fun read(o: JsonObject) {
        o.word("sales")?.let { setSales(it == "true") }
        val plan = o.word("plan") ?: return
        val now = Usage(plan, o.word("used")?.toIntOrNull() ?: 0, o.word("limit")?.toIntOrNull() ?: 0, o.time("resets_at"), o.word("pack_tasks")?.toIntOrNull() ?: 0)
        val mine = o["bought"] as? JsonObject
        _bought.value = Bought.of(mine)
        _usage.value = now
        appContext?.let {
            prefs(it).edit().putString("plan", plan).putInt("used", now.used).putInt("limit", now.limit).putLong("resets_at", now.resetsAt ?: 0L)
                .putInt("pack_tasks", now.packTasks)
                .putString("bought", mine?.toString())
                .apply { if (plan == "pro" && now.used >= now.limit) putLong(OUT_UNTIL, now.resetsAt ?: 0L) }
                .apply()
        }
    }
}
