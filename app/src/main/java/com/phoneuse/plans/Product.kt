package com.phoneuse.plans

import com.phoneuse.i18n.tr
import com.phoneuse.stats.Plan
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/** How often something is paid. */
enum class Every { YEAR, MONTH, ONCE }

/**
 * What can be bought. [id] is its name in Google Play, in the web shop and on our server. [pro]: it works on our AI.
 * [tasks]: a pack of that many tasks on our AI, paid once; it is no plan, and it comes on top of whatever they have.
 */
enum class Product(val id: String, val pro: Boolean, val every: Every, usdCents: Int, val counted: Plan, val tasks: Int = 0) {
    PACK_60("dothis_pack_60", true, Every.ONCE, 2_99, Plan.PACK, tasks = 60),
    PRO_YEARLY("dothis_pro_yearly", true, Every.YEAR, 149_99, Plan.PRO_YEARLY),
    PRO_MONTHLY("dothis_pro_monthly", true, Every.MONTH, 19_99, Plan.PRO_MONTHLY),
    PLUS_YEARLY("dothis_plus_yearly", false, Every.YEAR, 59_99, Plan.PLUS_YEARLY),
    PLUS_MONTHLY("dothis_plus_monthly", false, Every.MONTH, 7_99, Plan.PLUS_MONTHLY),
    OWN_IT("dothis_own_it", false, Every.ONCE, 99_00, Plan.OWN_IT),
    ;

    /** Our price list, for as long as the shop hasn't named its own price for this person. */
    val listPrice = Price(usdCents * 10_000L, "USD")

    /** A number of tasks, not a plan. */
    val pack: Boolean get() = tasks > 0

    /** Pro works on our AI; Plus on the person's own key, with as many shortcuts and routines as they like. */
    val planName: String
        get() = when {
            pack -> tr("$tasks tasks", "작업 ${tasks}개")
            pro -> tr("Pro", "프로")
            else -> tr("Plus", "플러스")
        }

    companion object {
        /** Plus under its old name. */
        const val OLD_PLUS = "dothis_byok_monthly"

        fun of(id: String?): Product? = entries.firstOrNull { it.id == id } ?: PLUS_MONTHLY.takeIf { id == OLD_PLUS }

        /**
         * The ways to pay for one of the two plans, the one that costs least a month first. [has]: what they hold
         * already. Whoever has Plus for good is shown no other way to pay for Plus: there is nothing left to sell them.
         * [packs]: the packs of tasks are sold here too; they come first, as the smallest thing to pay.
         */
        fun offers(pro: Boolean, has: Product? = null, packs: Boolean = false): List<Product> =
            if (has == OWN_IT && !pro) listOf(OWN_IT) else entries.filter { it.pro == pro && (packs || !it.pack) }

        /**
         * The same way to pay for the other plan, or the first one it has (of [offers], so never Plus again for [has]).
         * Never a pack: that is picked, not come across.
         */
        fun like(product: Product, pro: Boolean, has: Product? = null): Product =
            offers(pro, has).let { all -> all.firstOrNull { it.every == product.every && !product.pack } ?: all.first() }
    }
}

/** An amount of money, in millionths of its [currency] as Google Play counts it. */
data class Price(val micros: Long, val currency: String) {
    private val money: Currency? get() = runCatching { Currency.getInstance(currency) }.getOrNull()

    /** The way people in [locale] write it, without cents that are zero: "$59.99", "₹2,499". */
    fun shown(locale: Locale = Locale.getDefault()): String {
        val amount = BigDecimal.valueOf(micros, 6)
        val known = money ?: return "${amount.stripTrailingZeros().toPlainString()} $currency"
        val digits = known.defaultFractionDigits.coerceAtLeast(0)
        val arabic = locale.language == "ar"
        // The digits every other number on the page has.
        val written = if (arabic) Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("nu", "latn").build() else locale
        return NumberFormat.getCurrencyInstance(written).apply {
            this.currency = known
            maximumFractionDigits = digits
            minimumFractionDigits = if (micros % WHOLE == 0L) 0 else digits
            // "US$" is written from the left, also in a line that runs from the right; left alone, its "$" jumps to the front.
            if (arabic && this is DecimalFormat) decimalFormatSymbols = decimalFormatSymbols.apply { currencySymbol = "\u2066$currencySymbol\u2069" }
        }.format(amount)
    }

    /** One month's part of a year's price. Never rounded down: it must not promise less than is paid. */
    fun aMonth(): Price {
        var smallest = WHOLE
        // Cents say nothing on an amount of a hundred and more.
        if (micros / 12 < 100 * WHOLE) repeat((money?.defaultFractionDigits ?: 2).coerceIn(0, 6)) { smallest /= 10 }
        val part = 12 * smallest
        return copy(micros = (micros + part - 1) / part * smallest)
    }

    companion object {
        private const val WHOLE = 1_000_000L

        /** How much less [year] costs than twelve times [month], in whole percent; null when it is next to nothing. */
        fun saving(year: Price, month: Price): Int? {
            val twelve = month.micros * 12
            if (year.currency != month.currency || twelve <= 0) return null
            return ((twelve - year.micros) * 100 / twelve).toInt().takeIf { it >= 5 }
        }
    }
}
