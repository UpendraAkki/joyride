package com.phoneuse.plans

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant

/** A plan someone has, as our server tells it. [code] brings it to another phone; Google Play needs none. */
data class Bought(val product: Product, val web: Boolean, val code: String?, val goesOn: GoesOn, val at: Long?) {
    /** How it goes on: renewed or over [at] a day, theirs for good, or waiting for a payment that didn't go through. */
    enum class GoesOn { RENEWS, ENDS, FOR_GOOD, UNPAID }

    /** There is nothing to buy again: it goes on by itself. */
    val holds: Boolean get() = goesOn == GoesOn.RENEWS || goesOn == GoesOn.FOR_GOOD

    companion object {
        private val CODE = Regex("(?:pay|sub)_[A-Za-z0-9]{4,64}")

        /** The plan's code in [text], which may be a whole receipt. */
        fun codeIn(text: String): String? = CODE.find(text)?.value

        fun of(o: JsonObject?): Bought? {
            val product = Product.of(o?.word("product")) ?: return null
            val goesOn = GoesOn.entries.firstOrNull { it.name.lowercase() == o?.word("goes_on") } ?: return null
            return Bought(product, web = o?.word("shop") == "web", code = o?.word("code"), goesOn = goesOn, at = o?.time("at"))
        }
    }
}

/** The text or number under [key]; null when there is none. */
internal fun JsonObject.word(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

/** The moment under [key] in epoch ms, which our server writes as ISO time. */
internal fun JsonObject.time(key: String): Long? = word(key)?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }

/** The web shop's own prices for the person's country (`{currency, <product>: number}`); empty where the price list holds. */
internal fun webPrices(o: JsonObject?): Map<Product, Price> {
    val currency = o?.word("currency") ?: return emptyMap()
    return Product.entries.mapNotNull { p ->
        val amount = o.word(p.id)?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 } ?: return@mapNotNull null
        p to Price(amount.movePointRight(6).toLong(), currency)
    }.toMap()
}
