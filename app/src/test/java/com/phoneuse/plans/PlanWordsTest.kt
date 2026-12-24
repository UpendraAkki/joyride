package com.phoneuse.plans

import com.phoneuse.i18n.Lang
import com.phoneuse.stats.Why
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId

class PlanWordsTest {
    private val utc = ZoneId.of("UTC")
    private val christmas = 1_829_642_400_000L // 24 December 2027

    @Before
    fun english() {
        Lang.korean = false
    }

    @After
    fun korean() {
        Lang.korean = true
        Lang.arabic = false
    }

    private fun mine(product: Product, goesOn: Bought.GoesOn, at: Long? = null) = Bought(product, web = true, code = "sub_1234", goesOn = goesOn, at = at)

    /** Everything that is paid, and how to get out of it, stands beside the button: the stores ask for it, and it is only fair. */
    @Test
    fun theTermsNameTheWholePriceAndTheWayOut() {
        for (p in Product.entries) {
            val terms = PlanWords.terms(p, p.listPrice)
            assertTrue(terms, p.listPrice.shown() in terms)
            assertEquals(terms, p.every != Every.ONCE, "until you cancel" in terms)
            assertEquals(terms, p.every == Every.ONCE, "No subscription" in terms)
        }
        assertTrue("a year" in PlanWords.terms(Product.PRO_YEARLY, Product.PRO_YEARLY.listPrice))
        assertTrue("a month" in PlanWords.terms(Product.PLUS_MONTHLY, Product.PLUS_MONTHLY.listPrice))
    }

    @Test
    fun theFirstLinesFollowWhatOpenedThePlans() {
        assertEquals("Your free tasks are done. Choose how we go on.", PlanWords.opening(Why.USED_UP, null).second)
        assertEquals("Your free tasks are done, and I've saved you about 14 minutes so far. Choose how we go on.", PlanWords.opening(Why.USED_UP, "14 minutes").second)
        val titles = listOf(Why.USED_UP, Why.DAY_USED_UP, Why.SHORTCUTS, Why.ROUTINES, Why.NO_KEY, Why.SETTINGS).map { PlanWords.opening(it, null).first }
        assertEquals(titles.size, titles.toSet().size)
    }

    @Test
    fun howAPlanGoesOn() {
        assertEquals("Renews on December 24, 2027", PlanWords.goesOn(mine(Product.PRO_YEARLY, Bought.GoesOn.RENEWS, christmas), utc))
        assertEquals("Renews by itself", PlanWords.goesOn(mine(Product.PRO_YEARLY, Bought.GoesOn.RENEWS), utc))
        assertEquals("Ends on December 24, 2027", PlanWords.goesOn(mine(Product.PLUS_MONTHLY, Bought.GoesOn.ENDS, christmas), utc))
        assertEquals("Yours for good", PlanWords.goesOn(mine(Product.OWN_IT, Bought.GoesOn.FOR_GOOD), utc))
        assertEquals("The last payment didn't go through", PlanWords.goesOn(mine(Product.PLUS_MONTHLY, Bought.GoesOn.UNPAID, christmas), utc))
        assertEquals("Pro · Yearly", PlanWords.name(Product.PRO_YEARLY))
        assertEquals("Plus", PlanWords.name(Product.OWN_IT))
    }

    /** Nobody should have to pay in a language they didn't choose. */
    @Test
    fun everythingAroundAPriceIsInArabicToo() {
        fun all(): List<String> = buildList {
            for (why in Why.entries) for (saved in listOf(null, "14 minutes")) addAll(PlanWords.opening(why, saved).toList())
            for (pro in listOf(true, false)) for (own in listOf(true, false)) addAll(PlanWords.gives(pro, own))
            for (p in Product.entries) {
                add(PlanWords.every(p))
                add(PlanWords.per(p))
                add(PlanWords.terms(p, p.listPrice))
                add(PlanWords.name(p))
                for (g in Bought.GoesOn.entries) for (at in listOf(null, christmas)) add(PlanWords.goesOn(mine(p, g, at), utc))
            }
        }
        Lang.arabic = true
        for (text in all()) {
            assertTrue(text, text.any { it in '\u0600'..'\u06FF' })
            assertFalse(text, Regex("[a-z]{3,}").containsMatchIn(text.replace("Google", "")))
        }
    }
}
