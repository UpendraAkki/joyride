package com.phoneuse.stats

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import android.util.Log
import com.phoneuse.BuildConfig
import com.phoneuse.app.AppGraph
import com.phoneuse.app.HostedPlan
import com.phoneuse.i18n.Region
import com.phoneuse.service.PhoneUseAccessibilityService
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Collections
import java.util.TimeZone
import kotlin.coroutines.resume

/**
 * Counts which steps people get to, so that the ones where they give up can be made better. What can be counted is in
 * [Step]; how it stays private, in [GoogleSink] and the privacy page. Without the owner's Google Analytics key in the
 * build ([available]) nothing here does anything.
 */
object Stats {
    val available: Boolean = BuildConfig.COUNTS

    private val _allowed = MutableStateFlow<Boolean?>(null)

    /** The person's word on it; null while they are still to be asked ([asksFirst]), and just after the start. */
    val allowed: StateFlow<Boolean?> = _allowed.asStateFlow()

    /** Whose AI works now, for the steps that carry it. */
    @Volatile
    var ai: Ai = Ai.NONE
        private set

    private val counter = StepCounter()

    /** One at a time, so a yes and a no right after it end as a no. Whatever goes wrong here never stops the app. */
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default.limitedParallelism(1) + CoroutineExceptionHandler { _, e -> Log.w("Stats", "counting: ${e.javaClass.simpleName}") },
    )
    private val firsts = Collections.synchronizedSet(HashSet<Step>())

    @Volatile
    private var app: Context? = null

    /** Google's library is just starting. */
    @Volatile
    var starting = false
        private set

    fun count(step: Step, vararg facts: Fact) {
        if (available) counter.step(step.event, facts.associate { it.key to it.value })
    }

    /** Counts [step] the first time only, ever. */
    fun first(step: Step) {
        val context = app
        if (!available || context == null || prefs(context).getBoolean(step.event, false) || !firsts.add(step)) return
        count(step)
        if (_allowed.value == true) keepFirsts(context)
    }

    fun screen(place: Place) {
        if (!available) return
        val name = place.name.lowercase()
        counter.step("screen_view", mapOf("screen_name" to name, "screen_class" to name))
    }

    /** Whether this phone is where counting needs a yes first. */
    fun asksFirst(context: Context): Boolean {
        val phone = context.getSystemService(TelephonyManager::class.java)
        // A tablet without a SIM may refuse to say.
        val sim = runCatching { phone?.simCountryIso }.getOrNull().orEmpty()
        val network = runCatching { phone?.networkCountryIso }.getOrNull().orEmpty()
        return AskFirst.here(listOf(Region.country, sim, network), TimeZone.getDefault().id)
    }

    /** Whether the question is still to be put: only where a yes comes first, and only until there is an answer. */
    fun asks(context: Context): Boolean = available && asksFirst(context) && !prefs(context).contains(ALLOWED)

    /** Call once at the start of the app. Google's library starts a moment later, off the main thread: the app's own first picture comes first. */
    fun start(context: Context) {
        val here = context.applicationContext
        app = here
        if (!available) return
        trait(Trait.STORE, BuildConfig.STORE)
        scope.launch {
            delay(START_AFTER_MS)
            val prefs = prefs(here)
            decide(here, if (prefs.contains(ALLOWED)) prefs.getBoolean(ALLOWED, false) else if (asksFirst(here)) null else true)
        }
        scope.launch {
            val settings = AppGraph.settings
            combine(settings.noAiChosen, settings.authMode, settings.compatibleBaseUrl) { none, mode, url ->
                if (none) Ai.NONE else Ai.of(mode, HostedPlan.isHosted(url))
            }.collect {
                ai = it
                trait(Trait.MY_AI, it.name.lowercase())
            }
        }
        scope.launch { HostedPlan.usage.collect { trait(Trait.MY_PLAN, Plan.of(it?.plan).name.lowercase()) } }
        scope.launch {
            PhoneUseAccessibilityService.connected.collect { on ->
                trait(Trait.HAS_CONTROL, if (on) "yes" else "no")
                // However the person got to the switch.
                if (on) first(Step.CONTROL_ON)
            }
        }
    }

    /** The person's yes or no, from the end of the first run or from Settings. A no also throws away what links old counts to this phone. */
    fun allow(context: Context, yes: Boolean) {
        val here = context.applicationContext
        prefs(here).edit().putBoolean(ALLOWED, yes).apply()
        _allowed.value = yes
        scope.launch { decide(here, yes) }
    }

    /** All data was erased: counting goes on as if for someone new. */
    fun startOver() {
        if (available) scope.launch { counter.startOver() }
    }

    fun online(context: Context): Boolean = context.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null

    private suspend fun decide(context: Context, yes: Boolean?) {
        _allowed.value = yes
        val sink = try {
            starting = yes == true
            if (yes == false) counter.close()
            if (yes == true) GoogleSink.open(context) else null
        } catch (e: Exception) {
            // Counting must never be in the way of the app.
            Log.w("Stats", "counting is off: ${e.javaClass.simpleName}")
            null
        }
        // It hears now which screen is in front, see PhoneUseApp.
        if (sink != null) {
            delay(SETTLE_MS)
            // It hears it on the main thread, which is busy while the app starts: a screen counted before that is refused.
            suspendCancellableCoroutine { cont -> Handler(Looper.getMainLooper()).post { cont.resume(Unit) } }
        }
        starting = false
        if (sink == null) return
        // A no that came meanwhile holds, and ends what was just started.
        if (_allowed.value != true) return sink.forget(stop = true)
        counter.open(sink)
        keepFirsts(context)
    }

    private fun trait(trait: Trait, word: String) = counter.trait(trait.name.lowercase(), word)

    private fun keepFirsts(context: Context) {
        val done = synchronized(firsts) { firsts.toList() }
        if (done.isEmpty()) return
        prefs(context).edit().apply { done.forEach { putBoolean(it.event, true) } }.apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("stats", Context.MODE_PRIVATE)

    private const val ALLOWED = "allowed"
    private const val START_AFTER_MS = 1_500L
    private const val SETTLE_MS = 400L
}
