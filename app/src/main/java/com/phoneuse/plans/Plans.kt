package com.phoneuse.plans

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.phoneuse.app.AppGraph
import com.phoneuse.app.AuthMode
import com.phoneuse.app.HostedPlan
import com.phoneuse.app.KeySetup
import com.phoneuse.app.PlayBilling
import com.phoneuse.service.PhoneUseAccessibilityService
import com.phoneuse.stats.Fact
import com.phoneuse.stats.Place
import com.phoneuse.stats.Stats
import com.phoneuse.stats.Step
import com.phoneuse.stats.Why
import com.phoneuse.ui.MainActivity
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The plans, from opening them to having one. The page over the app (ui/paywall) shows [state] and calls what is here;
 * where the money goes is the [shop]'s part. None of it hangs on that page, so a payment that goes through while the
 * browser is in front, or after Android closed the app, still ends in a plan that works.
 */
object Plans {
    /** Pick one; the one they have; its code from another phone; waiting for the payment; it is on. */
    enum class Page { CHOOSE, MINE, CODE, PAY, DONE }

    data class State(
        val open: Boolean = false,
        val why: Why = Why.SETTINGS,
        val page: Page = Page.CHOOSE,
        /** What is picked, being paid for, or on now. */
        val pick: Product = Product.PRO_MONTHLY,
        /** Waiting for the shop. */
        val busy: Boolean = false,
        /** What to say about the last thing they tapped. */
        val note: String? = null,
        /** They already have an AI of their own to work with. */
        val ownAi: Boolean = false,
        /** The plan that is on now was theirs before. */
        val restored: Boolean = false,
        /** The subscription it takes the place of goes on until they cancel it. */
        val otherRenews: Boolean = false,
        /** That subscription was bought on the web, and this copy of the app is from Google Play. */
        val otherOnWeb: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    val shop: Shop = if (HostedPlan.IN_PLAY) PlayShop else WebShop

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> Log.w("Plans", "plans: ${e.javaClass.simpleName}") },
    )

    /** The app, from the first time it was in front. */
    @Volatile
    private var app: Context? = null

    /** Shows the plans, saying [why]. While none are on sale there is only the one someone has already. */
    fun open(why: Why) {
        val mine = HostedPlan.bought.value
        if (_state.value.open || (HostedPlan.sales.value != true && mine == null)) return
        _state.value = State(
            open = true, why = why,
            // A payment that didn't go through is seen to first: a second plan would not help.
            page = if (mine != null && (why == Why.SETTINGS || HostedPlan.sales.value != true || mine.goesOn == Bought.GoesOn.UNPAID)) Page.MINE else Page.CHOOSE,
            // Out of tasks, or without a key: the smallest thing that gets them going again comes first.
            pick = if (why in PACK_FIRST && app?.let { HostedPlan.sellsPack(it) } == true) Product.PACK_60 else Product.PRO_MONTHLY,
        )
        Stats.count(Step.PLANS_SHOWN, Fact.why(why))
        Stats.screen(Place.PLANS)
        // On an AI of their own, Plus is what they lack; without one, or with its day used up, Pro just works.
        scope.launch {
            if (!runCatching { ownAi() }.getOrDefault(false)) return@launch
            _state.update { it.copy(ownAi = true, pick = if (why == Why.DAY_USED_UP || mine != null || it.pick.pack) it.pick else Product.PLUS_MONTHLY) }
        }
    }

    /**
     * A task was refused because the free ones are used up. The plans open only in front of someone who is in the app
     * and has just asked for it: after a routine, or a task spoken over another app, they would lie in wait and come up
     * out of nowhere at the next start. The reply in the chat has the way on for those.
     */
    fun outOfTasks() {
        if (AppGraph.uiVisible.value) open(Why.USED_UP)
    }

    fun close() {
        val now = _state.value
        if (!now.open) return
        dropCheckout()
        _state.update { it.copy(open = false, busy = false, note = null) }
        if (now.page == Page.CHOOSE || now.page == Page.PAY) Stats.count(Step.PLANS_CLOSED, Fact.why(now.why))
        if (now.page == Page.PAY) quiet()
        shop.close()
    }

    /** A checkout that is only being opened comes to nothing: its page must not pop up over what they do next. */
    private fun dropCheckout() {
        if (!HostedPlan.IN_PLAY) buying?.cancel()
        buying = null
    }

    /** One page back, or out. */
    fun back() {
        when (_state.value.page) {
            Page.CODE -> choose()
            Page.PAY -> {
                quiet()
                choose()
            }
            else -> close()
        }
    }

    /** To the plans to pick from. */
    fun choose() = _state.update { it.copy(page = Page.CHOOSE, busy = false, note = null) }

    fun pick(product: Product) {
        if (_state.value.pick == product || _state.value.busy) return
        _state.update { it.copy(pick = product, note = null) }
        Stats.count(Step.PLAN_PICKED, Fact.plan(product.counted))
    }

    @Volatile
    private var buying: Job? = null

    /** A subscription from the other shop goes on beside what they are buying: nobody but them can end it. */
    @Volatile
    private var elsewhere = false

    /** Something to say on the page that is open. */
    fun say(note: String) = _state.update { it.copy(note = note) }

    /** Buys what is picked. */
    fun buy(activity: Activity) {
        val now = _state.value
        if (now.busy) return
        // Plus is theirs for good: it is never sold to them a second time, whatever was picked before that was known.
        val mine = HostedPlan.bought.value
        if (!now.pick.pro && mine?.goesOn == Bought.GoesOn.FOR_GOOD && !mine.product.pro) return pick(mine.product)
        _state.update { it.copy(busy = true, note = null) }
        Stats.count(Step.BEGIN_CHECKOUT, Fact.plan(now.pick.counted), Fact.via(shop.via))
        elsewhere = !now.pick.pack && mine?.goesOn == Bought.GoesOn.RENEWS && mine.web == HostedPlan.IN_PLAY
        buying = scope.launch { end(activity.applicationContext, shop.buy(activity, now.pick), restored = false) }
    }

    /** The payment page once more. */
    fun payAgain(activity: Activity) {
        scope.launch {
            val paying = WebShop.paying(activity)
            if (paying == null) choose() else WebShop.show(activity, paying.url)
        }
    }

    /** They bought a plan before: Google Play knows which, on the web its code says so. */
    fun bringBack(context: Context) {
        Stats.count(Step.RESTORE_TAPPED)
        if (HostedPlan.IN_PLAY) restore(context, null) else _state.update { it.copy(page = Page.CODE, note = null) }
    }

    fun restore(context: Context, code: String?) {
        if (_state.value.busy) return
        val app = context.applicationContext
        _state.update { it.copy(busy = true, note = null) }
        // A code is one from the web shop, whichever shop this copy of the app sells in.
        scope.launch { end(app, if (code != null) WebShop.restore(app, code) else shop.restore(app, null), restored = true) }
    }

    /** The page where their plan is changed or cancelled, wherever they bought it. */
    fun manage(activity: Activity) {
        val mine = HostedPlan.bought.value
        if (mine?.web != true) return openPlaySubscriptions(activity)
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, note = null) }
        scope.launch {
            val note = WebShop.manage(activity)
            _state.update { it.copy(busy = false, note = note) }
        }
    }

    /** The web shop's page with their receipts, for the code of a plan bought there. */
    fun findCode(activity: Activity) {
        val page = HostedPlan.codePage ?: return
        scope.launch { WebShop.show(activity, page) }
    }

    /** Google's own page for what this account pays for. */
    fun openPlaySubscriptions(context: Context) {
        val page = Uri.parse("https://play.google.com/store/account/subscriptions?package=${context.packageName}")
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** On with their own free key instead. In the first run its page is right behind this one. */
    fun freeKey() {
        close()
        if (!KeySetup.inline.value) KeySetup.ask()
    }

    /** The app is in front again, maybe from the payment page: how did that go? */
    fun resumed(context: Context) {
        val app = context.applicationContext
        this.app = app
        scope.launch { lookAgain(app) }
        if (HostedPlan.nextMonth(app)) scope.launch { proAgain(app) }
        scope.launch {
            val paying = if (HostedPlan.IN_PLAY) null else WebShop.paying(app)
            if (paying == null) {
                // Maybe back from changing or cancelling their plan.
                if (_state.value.open && _state.value.page == Page.MINE) HostedPlan.refreshUsage(app)
                return@launch
            }
            if (!paying.quiet && paying.age() < WAIT_MS) {
                _state.update { if (it.open) it else State(open = true, page = Page.PAY, pick = paying.product) }
            }
            follow(app, paying, back = true)
        }
    }

    @Volatile
    private var lookedAt = 0L

    /**
     * What may have changed while the app was away: its process lives for weeks, so a start is no time to rely on.
     * Whether plans are on sale and how theirs goes on, and in Google Play what this account owns: a payment that
     * cleared meanwhile starts its plan, and is acknowledged before Google gives the money back.
     */
    private suspend fun lookAgain(app: Context) {
        val now = SystemClock.elapsedRealtime()
        if (lookedAt == 0L || now - lookedAt > LOOK_EVERY_MS) {
            lookedAt = now
            HostedPlan.refresh(app)
        }
        PlayBilling.check(app)
        startPro(app)
    }

    /** Pro that began while nobody waited for it still gets its AI, once; what they choose after that is theirs. */
    private suspend fun startPro(app: Context) {
        val usage = HostedPlan.usage.value ?: return
        val kept = app.getSharedPreferences("plans", Context.MODE_PRIVATE)
        if (usage.plan != "pro") {
            if (kept.contains(PRO_AI)) kept.edit().remove(PRO_AI).apply()
        } else if (!kept.getBoolean(PRO_AI, false) && usage.used < usage.limit) {
            // A page that waits for the payment sets it itself, and says so.
            if (_state.value.let { it.open && (it.busy || it.page == Page.PAY) }) return
            setAi(app, Product.PRO_MONTHLY)
        }
    }

    /** A used-up month of Pro is over: from the person's own key, which went on meanwhile, back to our AI. */
    private suspend fun proAgain(app: Context) {
        HostedPlan.refreshUsage(app)
        val now = HostedPlan.usage.value ?: return
        if (now.plan == "pro") {
            if (now.used >= now.limit) return
            if (AppGraph.settings.authMode.first() == AuthMode.GEMINI) HostedPlan.startTrial(app, AppGraph.settings)
        }
        HostedPlan.nextMonthSeen(app)
    }

    private var following: Job? = null

    /** The checkout whose visitor was already counted as back without having paid. */
    private var cameBack: String? = null

    /** Waits for [paying] to be paid. [back]: they are back from the page, so the seller is asked about it at once. */
    @Synchronized
    private fun follow(app: Context, paying: WebShop.Paying, back: Boolean) {
        following?.cancel()
        following = scope.launch {
            var turn = if (back) 0 else 1
            do {
                if (WebShop.paid(app, paying, ask = turn % ASK_EVERY == 0)) {
                    WebShop.forget(app)
                    return@launch active(app, Outcome.Active(paying.product), restored = false)
                }
                if (back && cameBack != paying.id) {
                    cameBack = paying.id
                    Stats.count(Step.CHECKOUT_BACK, Fact.plan(paying.product.counted))
                }
                turn++
                delay(if (paying.age() < QUICK_MS) 2_500L else 8_000L)
            } while (!paying.quiet && paying.age() < WAIT_MS)
        }
    }

    /** They have better things to do than to wait. */
    @Synchronized
    private fun quiet() {
        following?.cancel()
        app?.let(WebShop::keepQuiet)
    }

    private suspend fun end(app: Context, outcome: Outcome, restored: Boolean) {
        when (outcome) {
            is Outcome.Active -> active(app, outcome, restored)
            is Outcome.None -> _state.update {
                // Google knows of none, but it may have been bought on the web: its code is the other way.
                it.copy(busy = false, note = outcome.note, page = if (outcome.noPlan && it.page == Page.CHOOSE) Page.CODE else it.page)
            }
            Outcome.Paying -> {
                _state.update { it.copy(busy = false, page = Page.PAY) }
                WebShop.paying(app)?.let { follow(app, it, back = false) }
            }
        }
    }

    /** A plan is on: the AI it works with is set, and the person sees that it worked, wherever they are. */
    private suspend fun active(app: Context, plan: Outcome.Active, restored: Boolean) {
        if (!restored) Stats.count(Step.PLAN_STARTED, Fact.plan(plan.product.counted), Fact.via(shop.via))
        val ready = setAi(app, plan.product)
        _state.update {
            it.copy(
                open = true, page = Page.DONE, pick = plan.product, busy = false, note = null,
                ownAi = ready, restored = restored, otherRenews = plan.otherRenews || (elsewhere && !restored),
                otherOnWeb = elsewhere && !restored && HostedPlan.IN_PLAY,
            )
        }
        // Paid in the browser: that page goes, and the app is there again.
        if (!AppGraph.uiVisible.value) runCatching { MainActivity.closeTab(PhoneUseAccessibilityService.instance ?: app) }
    }

    /** Pro works on our AI. Plus works on their own; false when they have none yet. */
    private suspend fun setAi(app: Context, product: Product): Boolean {
        val settings = AppGraph.settings
        if (product.pro) {
            KeySetup.dismiss()
            val wrong = HostedPlan.startTrial(app, settings)
            if (!product.pack && wrong == null) app.getSharedPreferences("plans", Context.MODE_PRIVATE).edit().putBoolean(PRO_AI, true).apply()
            return true
        }
        // Pro they paid for runs to its end, and Plus waits behind it.
        if (HostedPlan.usage.value?.plan == "pro") return true
        if (ownAi()) return true
        if (settings.providerKey(AuthMode.GEMINI).first().isBlank()) return false
        settings.setAuthMode(AuthMode.GEMINI)
        return true
    }

    /** Whether tasks run on an AI of the person's own, and not on ours. */
    private suspend fun ownAi(): Boolean {
        val settings = AppGraph.settings
        val ours = settings.authMode.first() == AuthMode.COMPATIBLE && HostedPlan.isHosted(settings.compatibleBaseUrl.first())
        return !ours && AppGraph.runner.resolveBackend() != null
    }

    /** What opens the plans with the pack of tasks picked. */
    private val PACK_FIRST = setOf(Why.USED_UP, Why.DAY_USED_UP, Why.NO_KEY)

    /** Set once Pro has switched the AI to ours. */
    private const val PRO_AI = "pro_ai"
    private const val LOOK_EVERY_MS = 60 * 60_000L

    /** Every so many looks at our server, the seller itself is asked. */
    private const val ASK_EVERY = 6
    private const val QUICK_MS = 2 * 60_000L

    /** How long a payment page is waited for. After that it is only asked about when the app opens. */
    private const val WAIT_MS = 15 * 60_000L
}
