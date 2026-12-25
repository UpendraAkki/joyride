package com.phoneuse.plans

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class ProductTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    @Test
    fun eachPlanStartsWithTheWayThatCostsLeastAMonth() {
        assertEquals(listOf(Product.PRO_YEARLY, Product.PRO_MONTHLY), Product.offers(pro = true))
        assertEquals(listOf(Product.PLUS_YEARLY, Product.PLUS_MONTHLY, Product.OWN_IT), Product.offers(pro = false))
    }

    @Test
    fun whoeverHasPlusForGoodIsNeverOfferedPlusAgain() {
        assertEquals(listOf(Product.OWN_IT), Product.offers(pro = false, has = Product.OWN_IT))
        // Looking over from Pro lands on what is theirs, not on a Plus to buy.
        assertEquals(Product.OWN_IT, Product.like(Product.PRO_YEARLY, pro = false, has = Product.OWN_IT))
        assertEquals(Product.OWN_IT, Product.like(Product.PRO_MONTHLY, pro = false, has = Product.OWN_IT))
        // Pro is still theirs to take, and a subscriber sees every way to pay.
        assertEquals(listOf(Product.PRO_YEARLY, Product.PRO_MONTHLY), Product.offers(pro = true, has = Product.OWN_IT))
        assertEquals(Product.PLUS_YEARLY, Product.like(Product.PRO_YEARLY, pro = false, has = Product.PLUS_MONTHLY))
    }

    /** A pack of tasks is the smallest thing to pay, so it comes first; and it is only there where it is sold. */
    @Test
    fun aPackOfTasksIsOfferedOnlyWhereItIsSold() {
        assertEquals(listOf(Product.PACK_60, Product.PRO_YEARLY, Product.PRO_MONTHLY), Product.offers(pro = true, packs = true))
        assertFalse(Product.offers(pro = false, packs = true).any { it.pack })
        assertEquals(listOf(Product.OWN_IT), Product.offers(pro = false, has = Product.OWN_IT, packs = true))
        // Looking over from the other plan never lands on it; looking away from it lands on that plan's first way to pay.
        assertEquals(Product.PRO_YEARLY, Product.like(Product.OWN_IT, pro = true))
        assertEquals(Product.PLUS_YEARLY, Product.like(Product.PACK_60, pro = false))
        assertEquals("$2.99", Product.PACK_60.listPrice.shown(Locale.US))
        assertEquals(mapOf(Product.PACK_60 to Price(199_000_000, "INR")), webPrices(json("""{"currency":"INR","dothis_pack_60":199}""")))
    }

    @Test
    fun lookingAtTheOtherPlanKeepsTheWayToPay() {
        assertEquals(Product.PLUS_MONTHLY, Product.like(Product.PRO_MONTHLY, pro = false))
        assertEquals(Product.PRO_YEARLY, Product.like(Product.PLUS_YEARLY, pro = true))
        // Pro can't be bought for good.
        assertEquals(Product.PRO_YEARLY, Product.like(Product.OWN_IT, pro = true))
    }

    @Test
    fun anIdFindsItsProductAlsoUnderTheOldName() {
        for (p in Product.entries) assertEquals(p, Product.of(p.id))
        assertEquals(Product.PLUS_MONTHLY, Product.of("dothis_byok_monthly"))
        assertNull(Product.of("something_else"))
        assertNull(Product.of(null))
    }

    @Test
    fun aPriceIsWrittenTheWayPeopleWriteIt() {
        assertEquals("$59.99", Product.PLUS_YEARLY.listPrice.shown(Locale.US))
        assertEquals("$99", Product.OWN_IT.listPrice.shown(Locale.US))
        assertEquals("₹2,499", Price(2_499_000_000, "INR").shown(Locale.forLanguageTag("en-IN")))
        assertEquals("5 no-money", Price(5_000_000, "no-money").shown(Locale.US))
    }

    @Test
    fun aPriceInArabicHasThePagesDigitsAndItsSignTheRightWayRound() {
        for (tag in listOf("ar", "ar-EG", "ar-AE", "ar-EG-u-nu-arab")) {
            val shown = Product.PLUS_YEARLY.listPrice.shown(Locale.forLanguageTag(tag))
            assertTrue("$tag: $shown", "59.99" in shown)
            assertTrue("$tag: $shown", Regex("\u2066[^\u2069]*\\$[^\u2069]*\u2069").containsMatchIn(shown))
        }
    }

    @Test
    fun aMonthsPartIsNeverLessThanWhatIsPaid() {
        assertEquals("$5", Product.PLUS_YEARLY.listPrice.aMonth().shown(Locale.US))
        assertEquals("$12.50", Product.PRO_YEARLY.listPrice.aMonth().shown(Locale.US))
        assertEquals("₹209", Price(2_499_000_000, "INR").aMonth().shown(Locale.forLanguageTag("en-IN")))
        for (micros in listOf(1L, 11_990_000L, 59_990_000L, 100_010_000L, 2_499_000_000L)) {
            assertTrue("$micros", Price(micros, "USD").aMonth().micros * 12 >= micros)
        }
    }

    @Test
    fun whatAYearSavesIsNeverRoundedUp() {
        assertEquals(37, Price.saving(Product.PLUS_YEARLY.listPrice, Product.PLUS_MONTHLY.listPrice))
        assertEquals(37, Price.saving(Product.PRO_YEARLY.listPrice, Product.PRO_MONTHLY.listPrice))
        // Next to nothing isn't worth a badge, and two currencies can't be compared.
        assertNull(Price.saving(Price(118_000_000, "USD"), Price(10_000_000, "USD")))
        assertNull(Price.saving(Price(59_990_000, "USD"), Price(7_990_000, "INR")))
    }

    @Test
    fun whatOurServerSaysAboutAPlan() {
        val pro = Bought.of(json("""{"product":"dothis_pro_yearly","shop":"web","code":"sub_abc123","goes_on":"renews","at":"2027-12-24T10:00:00.000Z"}"""))!!
        assertEquals(Bought(Product.PRO_YEARLY, web = true, code = "sub_abc123", goesOn = Bought.GoesOn.RENEWS, at = 1_829_642_400_000L), pro)
        assertTrue(pro.holds)
        val good = Bought.of(json("""{"product":"dothis_own_it","shop":"play","goes_on":"for_good"}"""))!!
        assertTrue(good.holds)
        assertFalse(good.web)
        assertNull(good.code)
        assertFalse(Bought.of(json("""{"product":"dothis_plus_monthly","shop":"play","goes_on":"ends","at":"2027-01-24T10:00:00.000Z"}"""))!!.holds)
        assertFalse(Bought.of(json("""{"product":"dothis_plus_monthly","shop":"web","goes_on":"unpaid"}"""))!!.holds)
        // What this version doesn't know yet is no plan it could say something wrong about.
        assertNull(Bought.of(json("""{"product":"dothis_team","shop":"web","goes_on":"renews"}""")))
        assertNull(Bought.of(json("""{"product":"dothis_own_it","shop":"web","goes_on":"paused"}""")))
        assertNull(Bought.of(null))
    }

    @Test
    fun aCodeIsFoundInAWholeReceipt() {
        assertEquals("pay_9XyZ12ab", Bought.codeIn("Thank you!\nPayment ID: pay_9XyZ12ab\nTotal: $99.00"))
        assertEquals("sub_0Abc99", Bought.codeIn(" sub_0Abc99 "))
        assertNull(Bought.codeIn("payment 1234"))
        assertNull(Bought.codeIn(""))
    }

    @Test
    fun theWebShopsOwnPrices() {
        assertEquals(
            mapOf(Product.PLUS_YEARLY to Price(2_499_000_000, "INR"), Product.PLUS_MONTHLY to Price(299_500_000, "INR")),
            webPrices(json("""{"currency":"INR","dothis_plus_yearly":2499,"dothis_plus_monthly":299.5,"dothis_own_it":"free","dothis_pro_yearly":0}""")),
        )
        assertEquals(emptyMap<Product, Price>(), webPrices(json("""{"dothis_plus_yearly":2499}""")))
        assertEquals(emptyMap<Product, Price>(), webPrices(null))
    }
}
