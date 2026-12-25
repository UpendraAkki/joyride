package com.phoneuse.plans

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.phoneuse.app.HostedPlan
import com.phoneuse.i18n.tr
import com.phoneuse.stats.Via
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * The shop on the web, for copies of the app that aren't from Google Play. Our server opens a checkout at our seller
 * (server/src/dodo.ts), the person pays in their own browser, shown over the app as a tab, and our server says when it
 * is paid. No card, no address and no account ever passes through the app.
 */
internal object WebShop : Shop {
    override val via = Via.WEB
    override val prices: StateFlow<Map<Product, Price>?> get() = HostedPlan.webPrices

    override suspend fun load(context: Context) = HostedPlan.refresh(context)

    /**
     * A checkout that was opened and isn't known to be paid. It outlives the app, which Android may close while someone
     * looks for their card. [before]: the plan they had when it was opened (for a pack: the tasks of the packs they had).
     * [quiet]: they chose to do something else.
     */
    class Paying(val id: String, val url: String, val product: Product, val before: String?, val quiet: Boolean, private val since: Long) {
        fun age(): Long = System.currentTimeMillis() - since
    }

    override suspend fun buy(activity: Activity, product: Product): Outcome {
        val answer = HostedPlan.post(activity, "checkout", "productId" to product.id)
        val id = answer.word("id")
        val url = answer.word("url")
        if (!answer.ok || id == null || url == null || !safe(url)) return Outcome.None(refused(activity, answer))
        prefs(activity).edit()
            .putString(ID, id).putString(URL, url).putString(PRODUCT, product.id)
            .putString(BEFORE, if (product.pack) HostedPlan.usage.value?.packTasks?.toString() else HostedPlan.bought.value?.code)
            .putLong(SINCE, System.currentTimeMillis()).putBoolean(QUIET, false)
            .apply()
        return if (show(activity, url)) Outcome.Paying else Outcome.None(noBrowser())
    }

    /** The checkout still waited for; null when there is none, or it is too old to come to anything. */
    fun paying(context: Context): Paying? {
        val p = prefs(context)
        val id = p.getString(ID, null) ?: return null
        val product = Product.of(p.getString(PRODUCT, null))
        val paying = product?.let { Paying(id, p.getString(URL, null).orEmpty(), it, p.getString(BEFORE, null), p.getBoolean(QUIET, false), p.getLong(SINCE, 0L)) }
        if (paying != null && paying.age() in 0..KEPT_MS) return paying
        forget(context)
        return null
    }

    /**
     * Whether [paying] is paid by now. Our server hears it from the seller by itself; with [ask] it asks the seller
     * about this checkout, for a message that got lost.
     */
    suspend fun paid(context: Context, paying: Paying, ask: Boolean): Boolean {
        if (ask && HostedPlan.post(context, "checkout/check", "id" to paying.id).flag("done")) return true
        if (!ask) HostedPlan.refreshUsage(context)
        // A pack is no plan: it shows as more tasks than there were.
        if (paying.product.pack) return (HostedPlan.usage.value?.packTasks ?: 0) > (paying.before?.toIntOrNull() ?: 0)
        val mine = HostedPlan.bought.value ?: return false
        return mine.product == paying.product && mine.code != paying.before
    }

    /** They don't want to wait: it is still asked about when the app opens, but nothing pops up for it. */
    fun keepQuiet(context: Context) = prefs(context).edit().putBoolean(QUIET, true).apply()

    fun forget(context: Context) = prefs(context).edit().clear().apply()

    override suspend fun restore(context: Context, code: String?): Outcome {
        // What was typed goes out as it is when it doesn't look like a code: our server then says so.
        val answer = HostedPlan.post(context, "restore", "code" to (Bought.codeIn(code.orEmpty()) ?: code.orEmpty().trim().take(80)))
        // The code of a pack brings what is left of it; with a plan too, the plan is what they see.
        val product = HostedPlan.bought.value?.product ?: Product.PACK_60.takeIf { (HostedPlan.usage.value?.packTasks ?: 0) > 0 }
        if (answer.ok && product != null) return Outcome.Active(product)
        return Outcome.None(
            when (answer.status) {
                404 -> tr("I don't know this code. It looks like pay_… or sub_…", "모르는 코드예요. pay_… 또는 sub_…처럼 생겼어요.")
                402 -> if (answer.word("state") == ON_HOLD) {
                    tr(
                        "The last payment for this plan didn't go through. Change your card with the link in your receipt, then try again.",
                        "이 요금제의 마지막 결제가 되지 않았어요. 영수증의 링크에서 카드를 바꾼 뒤 다시 해 주세요.",
                    )
                } else tr("This plan has ended.", "이 요금제는 끝났어요.")
                429 -> tr("That's a lot of tries. Try again in an hour.", "너무 여러 번 시도했어요. 한 시간 뒤에 다시 해 주세요.")
                0 -> refused(context, answer)
                else -> tr("I can't check the code right now. Try again in a minute.", "지금은 코드를 확인할 수 없어요. 잠시 뒤 다시 해 주세요.")
            },
        )
    }

    /** Opens the page where receipts are, and where a plan is changed or cancelled. What went wrong, if something did. */
    suspend fun manage(activity: Activity): String? {
        val answer = HostedPlan.post(activity, "manage")
        val url = answer.word("url")
        if (!answer.ok || url == null || !safe(url)) {
            return if (answer.status == 0) refused(activity, answer)
            else tr("That page doesn't open right now. The link in your receipt goes there too.", "지금은 그 페이지가 열리지 않아요. 영수증의 링크로도 갈 수 있어요.")
        }
        return if (show(activity, url)) null else noBrowser()
    }

    /** Opens [url] over the app, in the person's own browser: that is where their cards are, and the address is there to check. */
    suspend fun show(activity: Activity, url: String): Boolean = withContext(Dispatchers.Main) {
        val page = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
            // By this a browser knows to open it as a tab of this app (Custom Tabs, without the library for it).
            .putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })
            .putExtra("android.support.customtabs.extra.TITLE_VISIBILITY", 1)
            .putExtra("androidx.browser.customtabs.extra.SHARE_STATE", 2)
        runCatching { activity.startActivity(page) }.isSuccess
    }

    /** Only a page that nobody on the way can change; the test server on this computer has no other kind. */
    private fun safe(url: String) = url.startsWith("https://") || !HostedPlan.BASE.startsWith("https://")

    private suspend fun refused(context: Context, answer: HostedPlan.Answer): String = when {
        answer.status == 0 -> tr("Can't reach our server. Check the internet and try again.", "서버에 연결할 수 없어요. 인터넷을 확인하고 다시 해 주세요.")
        answer.word("error") == "already_bought" -> {
            HostedPlan.refreshUsage(context)
            tr("You already have this plan.", "이미 이 요금제를 쓰고 있어요.")
        }
        answer.word("error") == "not_on_sale" -> tr("Plans aren't on sale right now.", "지금은 요금제를 판매하지 않아요.")
        else -> tr("The payment page doesn't open right now. Nothing was charged. Try again in a minute.", "지금 결제 페이지가 열리지 않아요. 결제된 것은 없어요. 잠시 뒤 다시 해 주세요.")
    }

    private fun noBrowser() = tr("I need a browser to open the payment page.", "결제 페이지를 열려면 브라우저가 필요해요.")

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("web_shop", Context.MODE_PRIVATE)

    private const val ON_HOLD = "SUBSCRIPTION_STATE_ON_HOLD"
    private const val ID = "id"
    private const val URL = "url"
    private const val PRODUCT = "product"
    private const val BEFORE = "before"
    private const val SINCE = "since"
    private const val QUIET = "quiet"
    private const val KEPT_MS = 24 * 60 * 60_000L
}
