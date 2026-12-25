package com.phoneuse.app

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.phoneuse.i18n.tr
import com.phoneuse.plans.Every
import com.phoneuse.plans.Outcome
import com.phoneuse.plans.Price
import com.phoneuse.plans.Product
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Google Play Billing for the plans, in one place for buying ([com.phoneuse.plans.PlayShop]) and the quiet check on app
 * start ([check]). Each purchase goes to our server ([HostedPlan.confirmPurchase], which checks it with Google and
 * moves the plan), then is acknowledged: Google refunds a subscription not acknowledged within 3 days, and the server
 * extends a plan only when the app posts its purchase again after a renewal. Built on the application context so it
 * never holds an Activity; [close] it when done. [scope] runs the answers Play sends to the purchase listener.
 */
class PlayBilling(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext

    @Volatile
    private var products: Map<String, ProductDetails> = emptyMap()

    /** Google Play's purchase sheet is open, and waits here for how it ends. */
    @Volatile
    private var sheet: CompletableDeferred<Outcome>? = null

    private val connecting = Mutex()

    private val client: BillingClient = BillingClient.newBuilder(app)
        .setListener { result, purchases -> updated(result, purchases) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    /** Connects and loads the plans' offers, which [buy] needs. Google Play's own prices, in the person's currency. */
    suspend fun loadProducts(): Map<Product, Price> {
        if (!ready()) return emptyMap()
        products = query(SUBS, BillingClient.ProductType.SUBS) + query(ONE_TIME, BillingClient.ProductType.INAPP)
        return Product.entries.mapNotNull { p -> products[p.id]?.let(::priceOf)?.let { p to it } }.toMap()
    }

    private suspend fun query(ids: List<String>, type: String): Map<String, ProductDetails> {
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            ids.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build() },
        ).build()
        return suspendCancellableCoroutine { cont ->
            client.queryProductDetailsAsync(params) { _, found -> cont.resume(found.productDetailsList.associateBy { it.productId }) }
        }
    }

    /** What is paid in the end: a one-time product's price, or a subscription's last pricing phase. */
    private fun priceOf(d: ProductDetails): Price? =
        d.oneTimePurchaseOfferDetails?.let { Price(it.priceAmountMicros, it.priceCurrencyCode) }
            ?: d.subscriptionOfferDetails?.firstOrNull()?.pricingPhases?.pricingPhaseList?.lastOrNull()
                ?.let { Price(it.priceAmountMicros, it.priceCurrencyCode) }

    /** Opens Google Play's purchase sheet for [product] and waits for how it ends. */
    suspend fun buy(activity: Activity, product: Product): Outcome {
        if (products.isEmpty()) loadProducts()
        val details = products[product.id]
        val once = product.every == Every.ONCE
        val offer = details?.subscriptionOfferDetails?.firstOrNull()?.offerToken
        if (details == null || (!once && offer == null)) {
            return Outcome.None(tr("Google Play doesn't show the plans right now. Try again in a minute.", "지금 Google Play에서 요금제를 열 수 없어요. 잠시 뒤 다시 해 주세요."))
        }
        // A subscription they pay for already is changed, never paid beside the new one. Google counts what is left of it.
        // Without that answer nothing is sold: it might be a second subscription.
        val mine = (ownedOf(BillingClient.ProductType.SUBS) ?: return Outcome.None(unreachable())).filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        val item = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details)
            .apply { if (!once) setOfferToken(offer!!) }.build()
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(item)).apply {
            val old = mine.firstOrNull { product.id !in it.products }
            if (!once && old != null) {
                setSubscriptionUpdateParams(
                    BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                        .setOldPurchaseToken(old.purchaseToken)
                        .setSubscriptionReplacementMode(BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITH_TIME_PRORATION)
                        .build(),
                )
            }
        }.build()
        val ends = CompletableDeferred<Outcome>()
        sheet = ends
        val outcome = when (withContext(Dispatchers.Main) { client.launchBillingFlow(activity, params) }.responseCode) {
            BillingResponseCode.OK -> ends.await()
            // Bought before (on this Google account, maybe on another phone): bring that plan back instead.
            BillingResponseCode.ITEM_ALREADY_OWNED -> restore()
            else -> Outcome.None(tr("Google Play couldn't open the purchase.", "Google Play에서 결제를 열지 못했어요."))
        }
        sheet = null
        // Nothing ends a subscription when a plan is bought for good: they have to do it, so they have to know.
        return if (once && outcome is Outcome.Active) outcome.copy(otherRenews = mine.any { it.isAutoRenewing }) else outcome
    }

    private fun unreachable() = tr("Couldn't reach Google Play. Try again in a minute.", "Google Play에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.")

    /** Brings back a plan this Google account already has. Always with something to say when there is none. */
    suspend fun restore(): Outcome {
        val owned = (if (ready()) owned() else null)
            ?: return Outcome.None(unreachable())
        val outcome = settle(owned)
        return if (outcome is Outcome.None && outcome.note == null) {
            Outcome.None(tr("There is no plan on this Google account.", "이 Google 계정에는 요금제가 없어요."), noPlan = true)
        } else {
            outcome
        }
    }

    /**
     * The quiet check: every subscription this Google account owns goes to our server again (a renewal extends the
     * plan there) and is acknowledged if it was not yet (a payment that went through after the plans were closed, or an
     * acknowledge that failed). Says nothing; without Play or offline it does nothing. True when nothing is left to do:
     * Play answered, no payment is pending, and our server confirmed each one.
     */
    suspend fun syncOwned(): Boolean {
        if (!ready()) return false
        val owned = owned() ?: return false
        settle(owned)
        return owned.none { it.purchaseState == Purchase.PurchaseState.PENDING } && unconfirmed == 0
    }

    fun close() {
        sheet?.complete(Outcome.None(null))
        client.endConnection()
    }

    /** Play's answer to the purchase sheet, or a pending payment that went through while this client was open. */
    private fun updated(result: BillingResult, purchases: List<Purchase>?) {
        val waiting = sheet
        scope.launch {
            val outcome = when (result.responseCode) {
                BillingResponseCode.OK -> settle(purchases.orEmpty())
                BillingResponseCode.USER_CANCELED -> Outcome.None(null)
                // Already paying for it: confirm that purchase instead of doing nothing.
                BillingResponseCode.ITEM_ALREADY_OWNED -> restore()
                else -> Outcome.None(tr("Google Play couldn't finish the purchase. Try again.", "Google Play에서 결제를 마치지 못했어요. 다시 해 주세요."))
            }
            waiting?.complete(outcome)
        }
    }

    /** How many paid plans our server didn't confirm the last time. */
    @Volatile
    private var unconfirmed = 0

    /**
     * Confirms each paid plan in [purchases] with our server, then acknowledges it. The first now active, or what to
     * tell the person: the payment is still pending, or the server has not confirmed it yet.
     */
    private suspend fun settle(purchases: List<Purchase>): Outcome {
        val paid = purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        if (paid.isEmpty()) {
            val pending = purchases.any { it.purchaseState == Purchase.PurchaseState.PENDING }
            return Outcome.None(if (pending) tr("Your payment is pending. The plan starts as soon as Google Play confirms it.", "결제가 대기 중이에요. Google Play에서 확인되면 요금제가 시작돼요.") else null)
        }
        var active: Product? = null
        unconfirmed = 0
        for (p in paid) {
            val id = p.products.firstOrNull { it in SUBS || it in ONE_TIME } ?: continue
            // Acknowledged only once our server has it: rather a refund from Google than money kept for no plan.
            // Not acknowledged now, the next [check] tries again.
            if (!HostedPlan.confirmPurchase(app, p.purchaseToken, id)) {
                unconfirmed++
                continue
            }
            if (!p.isAcknowledged) acknowledge(p.purchaseToken)
            if (active == null) active = Product.of(id)
        }
        return active?.let { Outcome.Active(it) } ?: Outcome.None(
            tr("Google Play has your purchase, but our server hasn't confirmed it yet. Tap \"Bring my plan back\" in a minute.", "Google Play에서 구매는 됐지만 서버에서 아직 확인하지 못했어요. 잠시 뒤 \"내 요금제 되찾기\"를 눌러 주세요."),
        )
    }

    /** Waits for the answer, so [close] right after does not cut it off. */
    private suspend fun acknowledge(purchaseToken: String) = suspendCancellableCoroutine<Unit> { cont ->
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchaseToken).build()) { result ->
            if (result.responseCode != BillingResponseCode.OK) Log.w(TAG, "acknowledge failed: ${result.responseCode}")
            cont.resume(Unit)
        }
    }

    /**
     * Every plan Play lists for this Google account (subscriptions and the one for good), pending ones too; null when
     * Play answered neither.
     */
    private suspend fun owned(): List<Purchase>? {
        val subs = ownedOf(BillingClient.ProductType.SUBS)
        val once = ownedOf(BillingClient.ProductType.INAPP)
        if (subs == null && once == null) return null
        // The one-time purchase first: it never lapses, so it is the plan to bring back.
        return once.orEmpty() + subs.orEmpty()
    }

    private suspend fun ownedOf(type: String): List<Purchase>? = suspendCancellableCoroutine { cont ->
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build()) { result, purchases ->
            cont.resume(purchases.takeIf { result.responseCode == BillingResponseCode.OK })
        }
    }

    /** Connected to Play, connecting first when needed; false when Play is unavailable. One attempt at a time. */
    private suspend fun ready(): Boolean = connecting.withLock {
        if (client.isReady) return@withLock true
        suspendCancellableCoroutine<Boolean> { cont ->
            val answered = AtomicBoolean(false)
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (answered.compareAndSet(false, true)) cont.resume(result.responseCode == BillingResponseCode.OK)
                }

                override fun onBillingServiceDisconnected() {
                    if (answered.compareAndSet(false, true)) cont.resume(false)
                }
            })
        }
    }

    companion object {
        private const val TAG = "PlayBilling"
        private val SUBS = Product.entries.filter { it.every != Every.ONCE }.map { it.id } + Product.OLD_PLUS
        private val ONE_TIME = Product.entries.filter { it.every == Every.ONCE && !it.pack }.map { it.id }

        /** When [check] may ask again (elapsed time). */
        @Volatile
        private var again = 0L

        /**
         * [syncOwned] when the app comes to the front, now and then: a payment can clear hours after the plans were
         * closed. Sooner again while something is still open. Quiet whatever happens; only in a copy from Google Play.
         */
        suspend fun check(context: Context) {
            val now = SystemClock.elapsedRealtime()
            if (!HostedPlan.IN_PLAY || now < again) return
            again = now + SOON_MS
            if (coroutineScope { PlayBilling(context, this).syncQuietly() }) again = now + LATER_MS
        }

        private const val SOON_MS = 10 * 60_000L
        private const val LATER_MS = 6 * 60 * 60_000L
    }

    /** [syncOwned], then [close]; false when it failed or something is still open (it runs again soon). */
    private suspend fun syncQuietly(): Boolean = try {
        syncOwned()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "billing check failed: ${e.javaClass.simpleName}")
        false
    } finally {
        close()
    }
}
