package com.phoneuse.app

import android.app.Activity
import android.content.Context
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Google Play Billing for the two subscriptions, in one place for the paywall and the quiet check on app start
 * ([checkOnStart]). Each purchase goes to our server ([HostedPlan.confirmPurchase], which checks it with Google and
 * moves the plan), then is acknowledged: Google refunds a subscription not acknowledged within 3 days, and the server
 * extends a plan only when the app posts its purchase again after a renewal. Built on the application context so it
 * never holds an Activity; [close] it when done. [scope] runs the answers Play sends to the purchase listener.
 */
class PlayBilling(context: Context, private val scope: CoroutineScope) {
    /** How a purchase or a restore ended: [product] is active now; [message], when there is one, is for the person. */
    data class Outcome(val product: String?, val message: String?)

    private val app = context.applicationContext

    @Volatile
    private var products: Map<String, ProductDetails> = emptyMap()

    /** The purchase flow waiting for Play's answer. */
    @Volatile
    private var done: ((Outcome) -> Unit)? = null

    private val connecting = Mutex()

    private val client: BillingClient = BillingClient.newBuilder(app)
        .setListener { result, purchases -> updated(result, purchases) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    /** Connects and loads the plans' offers, which [buy] needs. */
    suspend fun loadProducts() {
        if (!ready()) return
        val params = QueryProductDetailsParams.newBuilder().setProductList(
            PRODUCTS.map {
                QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(BillingClient.ProductType.SUBS).build()
            },
        ).build()
        products = suspendCancellableCoroutine<Map<String, ProductDetails>> { cont ->
            client.queryProductDetailsAsync(params) { _, found -> cont.resume(found.productDetailsList.associateBy { it.productId }) }
        }
    }

    /** Opens Google Play's purchase sheet for [productId]; [onDone] is told how it ended. */
    fun buy(activity: Activity, productId: String, onDone: (Outcome) -> Unit) {
        val details = products[productId]
        val offer = details?.subscriptionOfferDetails?.firstOrNull()?.offerToken
        if (details == null || offer == null) {
            onDone(Outcome(null, tr("Plans aren't available in Google Play yet. Try again soon.", "아직 Google Play에서 요금제를 열 수 없어요. 잠시 뒤 다시 해 주세요.")))
            return
        }
        done = onDone
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(
            listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details).setOfferToken(offer).build()),
        ).build()
        when (client.launchBillingFlow(activity, params).responseCode) {
            BillingResponseCode.OK -> Unit
            // Bought before (on this Google account, maybe on another phone): bring that plan back instead.
            BillingResponseCode.ITEM_ALREADY_OWNED -> {
                done = null
                restore(onDone)
            }
            else -> {
                done = null
                onDone(Outcome(null, tr("Google Play couldn't open the purchase.", "Google Play에서 결제를 열지 못했어요.")))
            }
        }
    }

    /** Brings back a plan this Google account already pays for; [onDone] always has something to say. */
    fun restore(onDone: (Outcome) -> Unit) {
        scope.launch { onDone(restored()) }
    }

    /**
     * The quiet check: every subscription this Google account owns goes to our server again (a renewal extends the
     * plan there) and is acknowledged if it was not yet (a payment that went through after the paywall closed, or an
     * acknowledge that failed). Says nothing; without Play or offline it does nothing.
     */
    suspend fun syncOwned() {
        if (!ready()) return
        owned()?.let { settle(it) }
    }

    fun close() = client.endConnection()

    /** [restore]'s outcome, which always says something: restored, pending, not confirmed yet, none, or no Play. */
    private suspend fun restored(): Outcome {
        val owned = (if (ready()) owned() else null)
            ?: return Outcome(null, tr("Couldn't reach Google Play. Try again in a minute.", "Google Play에 연결하지 못했어요. 잠시 뒤 다시 해 주세요."))
        val outcome = settle(owned)
        return when {
            outcome.product != null -> outcome.copy(message = tr("Your plan is back.", "요금제를 복원했어요."))
            outcome.message != null -> outcome
            else -> Outcome(null, tr("No subscription found on this Google account", "이 Google 계정에 구독이 없어요"))
        }
    }

    /** Play's answer to the purchase flow, or a pending payment that went through while this client was open. */
    private fun updated(result: BillingResult, purchases: List<Purchase>?) {
        val finish = done
        done = null
        scope.launch {
            val outcome = when (result.responseCode) {
                BillingResponseCode.OK -> settle(purchases.orEmpty())
                BillingResponseCode.USER_CANCELED -> Outcome(null, null)
                // Already paying for it: confirm that purchase instead of doing nothing.
                BillingResponseCode.ITEM_ALREADY_OWNED -> restored()
                else -> Outcome(null, tr("Google Play couldn't finish the purchase. Try again.", "Google Play에서 결제를 마치지 못했어요. 다시 해 주세요."))
            }
            finish?.invoke(outcome)
        }
    }

    /**
     * Confirms each paid subscription in [purchases] with our server, then acknowledges it. The first now active, or
     * what to tell the person: the payment is still pending, or the server has not confirmed it yet.
     */
    private suspend fun settle(purchases: List<Purchase>): Outcome {
        val paid = purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
        if (paid.isEmpty()) {
            val pending = purchases.any { it.purchaseState == Purchase.PurchaseState.PENDING }
            return Outcome(null, if (pending) tr("Your payment is pending. The plan starts once Google Play confirms it.", "결제가 대기 중이에요. Google Play에서 확인되면 요금제가 시작돼요.") else null)
        }
        var active: String? = null
        for (p in paid) {
            val product = p.products.firstOrNull { it in PRODUCTS } ?: continue
            // Acknowledged only once our server has it: rather a refund from Google than money kept for no plan.
            // Not acknowledged now, the next app start tries again.
            if (!HostedPlan.confirmPurchase(app, p.purchaseToken, product)) continue
            if (!p.isAcknowledged) acknowledge(p.purchaseToken)
            if (active == null) active = product
        }
        return Outcome(active, if (active == null) tr("We couldn't confirm the purchase yet. Tap Restore in a minute.", "아직 구매를 확인하지 못했어요. 잠시 뒤 복원을 눌러 주세요.") else null)
    }

    /** Waits for the answer, so [close] right after does not cut it off. */
    private suspend fun acknowledge(purchaseToken: String) = suspendCancellableCoroutine<Unit> { cont ->
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchaseToken).build()) { result ->
            if (result.responseCode != BillingResponseCode.OK) Log.w(TAG, "acknowledge failed: ${result.responseCode}")
            cont.resume(Unit)
        }
    }

    /** Every subscription Play lists for this Google account, pending ones too; null when Play did not answer. */
    private suspend fun owned(): List<Purchase>? = suspendCancellableCoroutine { cont ->
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()) { result, purchases ->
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
        private val PRODUCTS = listOf(HostedPlan.PRODUCT_PRO, HostedPlan.PRODUCT_BYOK)

        /** Done in this process; a check cut off (the screen recreated) runs again. */
        @Volatile
        private var checked = false

        /** [syncOwned] once per process, from the app's first screen. Quiet whatever happens. */
        suspend fun checkOnStart(context: Context) {
            if (checked) return
            checked = coroutineScope { PlayBilling(context, this).syncQuietly() }
        }
    }

    /** [syncOwned], then [close]; false when it failed (it runs again next time). */
    private suspend fun syncQuietly(): Boolean = try {
        syncOwned()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "billing check failed: ${e.javaClass.simpleName}")
        false
    } finally {
        close()
    }
}
