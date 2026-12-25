package com.phoneuse.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PayBreakTest {
    @Test fun aPayAppGetsTheOfferOnceAndNeverWhileTheBotWorks() {
        assertTrue(PayBreak.offers("com.phonepe.app", emptySet(), working = false))
        assertTrue(PayBreak.offers("net.one97.paytm", emptySet(), working = false))
        // Named after nothing to do with money, so it is on the list by name (seen on a real phone).
        assertTrue(PayBreak.offers("money.jupiter", emptySet(), working = false))
        assertFalse(PayBreak.offers("com.phonepe.app", setOf("com.phonepe.app"), working = false))
        assertFalse(PayBreak.offers("com.phonepe.app", emptySet(), working = true))
    }

    @Test fun otherAppsAndTheStoreAreLeftAlone() {
        assertFalse(PayBreak.offers("com.whatsapp", emptySet(), working = false))
        assertFalse(PayBreak.offers("com.android.vending", emptySet(), working = false))
    }
}
