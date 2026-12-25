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

    @Test
    fun whoChangesPlansIsToldWhatBecomesOfTheOldOne() {
        val pro = mine(Product.PRO_MONTHLY, Bought.GoesOn.RENEWS, christmas)
        assertEquals("The plan you have stays until December 24, 2027 and won't renew. The new one is paid today.", PlanWords.change(pro, Product.PLUS_YEARLY, utc))
        assertEquals("Your Plus stays yours for good.", PlanWords.change(mine(Product.OWN_IT, Bought.GoesOn.FOR_GOOD), Product.PRO_YEARLY, utc))
        // A pack comes on top, the same plan isn't bought again, and who has none has nothing to lose.
        assertEquals(null, PlanWords.change(pro, Product.PACK_60, utc))
        assertEquals(null, PlanWords.change(pro, Product.PRO_MONTHLY, utc))
        assertEquals(null, PlanWords.change(null, Product.PRO_MONTHLY, utc))
        Lang.arabic = true
        assertFalse("renew" in PlanWords.change(pro, Product.PLUS_YEARLY, utc)!!)
    }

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

    /** A pack is no plan: it is named by its tasks, and nothing a plan gives is promised with it. */
    @Test
    fun aPackOfTasksIsNamedByWhatItHolds() {
        val pack = Product.PACK_60
        assertEquals("60 tasks", PlanWords.every(pack))
        assertEquals("No subscription", PlanWords.aside(pack))
        assertEquals(null, PlanWords.aside(Product.OWN_IT))
        assertEquals("60 tasks are yours!", PlanWords.started(pack))
        assertEquals("Pro is on!", PlanWords.started(Product.PRO_YEARLY))
        val gives = PlanWords.gives(pro = true, ownAi = false, pack = pack)
        assertTrue("60 tasks, to use whenever you like" in gives)
        assertFalse(gives.any { "shortcuts" in it || "every month" in it })
        assertEquals(3, gives.size)
        // The other plan's lines stay what they are while the pack is picked.
        assertEquals(PlanWords.gives(pro = false, ownAi = false), PlanWords.gives(pro = false, ownAi = false, pack = pack))
        assertEquals("Your tasks are used up. Choose how we go on.", PlanWords.opening(Why.USED_UP, "14 minutes", packUsed = true).second)
        val rupees = Price(199_000_000, "INR")
        assertEquals("${rupees.shown()} once. No subscription, nothing more to pay.", PlanWords.terms(pack, rupees))
    }

    /** Nobody should have to pay in a language they didn't choose. */
    @Test
    fun everythingAroundAPriceIsInArabicToo() {
        fun all(): List<String> = buildList {
            for (why in Why.entries) for (saved in listOf(null, "14 minutes")) addAll(PlanWords.opening(why, saved).toList())
            for (pro in listOf(true, false)) for (own in listOf(true, false)) addAll(PlanWords.gives(pro, own))
            addAll(PlanWords.gives(pro = true, ownAi = false, pack = Product.PACK_60))
            add(PlanWords.opening(Why.USED_UP, null, packUsed = true).second)
            add(PlanWords.aside(Product.PACK_60)!!)
            for (p in Product.entries) {
                add(PlanWords.started(p))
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
