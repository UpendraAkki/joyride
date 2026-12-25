package com.phoneuse.plans

import android.app.Activity
import android.content.Context
import com.phoneuse.app.PlayBilling
import com.phoneuse.stats.Via
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Where this copy of the app sells its plans: Google Play in the one from Google Play, the web in every other one. */
interface Shop {
    val via: Via

    /** What the shop asks for each plan; null until it has said so. On the web, [Product.listPrice] holds for what is missing. */
    val prices: StateFlow<Map<Product, Price>?>

    suspend fun load(context: Context)

    suspend fun buy(activity: Activity, product: Product): Outcome

    /** Brings back a plan that was bought before: the one with [code], or whatever this Google account has. */
    suspend fun restore(context: Context, code: String?): Outcome

    /** The plans were closed. */
    fun close() = Unit
}

/** How buying a plan or bringing one back ended. */
sealed interface Outcome {
    /** The plan is on. [otherRenews]: a subscription it takes the place of still goes on until they cancel it. */
    data class Active(val product: Product, val otherRenews: Boolean = false) : Outcome

    /** The payment page is open in the browser. */
    data object Paying : Outcome

    /** No plan came of it, and what to say about that; null when they changed their mind. [noPlan]: there is none to bring back. */
    data class None(val note: String?, val noPlan: Boolean = false) : Outcome
}

/** Google Play, connected only while the plans are open. */
internal object PlayShop : Shop {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _prices = MutableStateFlow<Map<Product, Price>?>(null)

    @Volatile
    private var billing: PlayBilling? = null

    override val via = Via.PLAY
    override val prices: StateFlow<Map<Product, Price>?> = _prices

    @Synchronized
    private fun billing(context: Context): PlayBilling = billing ?: PlayBilling(context, scope).also { billing = it }

    override suspend fun load(context: Context) {
        val found = billing(context).loadProducts()
        if (found.isNotEmpty()) _prices.value = found
    }

    override suspend fun buy(activity: Activity, product: Product): Outcome = billing(activity).buy(activity, product)

    override suspend fun restore(context: Context, code: String?): Outcome = billing(context).restore()

    @Synchronized
    override fun close() {
        billing?.close()
        billing = null
    }
}
