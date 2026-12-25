package com.phoneuse.stats

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AskFirstTest {
    @Test
    fun europeIsAskedFirst() {
        assertTrue(AskFirst.here(listOf("DE", "", ""), "Europe/Berlin"))
        assertTrue(AskFirst.here(listOf("GB", "gb", "gb"), "Europe/London"))
        assertTrue(AskFirst.here(listOf("CH", "", ""), "Europe/Zurich"))
        // One sign is enough: an American phone on a trip, or a SIM from Spain in a phone set to English (US).
        assertTrue(AskFirst.here(listOf("US", "us", "fr"), "America/New_York"))
        assertTrue(AskFirst.here(listOf("US", "es", ""), "America/New_York"))
        assertTrue(AskFirst.here(listOf("US", "", ""), "Atlantic/Canary"))
        // Far away, and still the EU.
        assertTrue(AskFirst.here(listOf("RE", "", ""), "Indian/Reunion"))
        assertTrue(AskFirst.here(listOf("US", "", ""), "Indian/Reunion"))
        assertTrue(AskFirst.here(listOf("US", "", ""), "Asia/Nicosia"))
    }

    @Test
    fun aPhoneThatNamesNoCountryIsAskedToo() {
        assertTrue(AskFirst.here(listOf("", "", ""), "UTC"))
    }

    @Test
    fun elsewhereTheFirstPageSaysIt() {
        assertFalse(AskFirst.here(listOf("IN", "in", "in"), "Asia/Kolkata"))
        assertFalse(AskFirst.here(listOf("US", "us", "us"), "America/Chicago"))
        assertFalse(AskFirst.here(listOf("KR", "", ""), "Asia/Seoul"))
    }
}
