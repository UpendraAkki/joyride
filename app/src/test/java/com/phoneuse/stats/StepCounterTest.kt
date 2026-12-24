package com.phoneuse.stats

import org.junit.Assert.assertEquals
import org.junit.Test

class StepCounterTest {
    private class Told : Sink {
        val lines = mutableListOf<String>()
        override fun step(name: String, facts: Map<String, Any>) { lines += if (facts.isEmpty()) name else "$name $facts" }
        override fun trait(name: String, value: String) { lines += "$name=$value" }
        override fun forget(stop: Boolean) { lines += if (stop) "forget and stop" else "forget" }
    }

    private val told = Told()
    private val counter = StepCounter(limit = 3)

    @Test
    fun whatCameBeforeTheYesGoesOutInItsOrder() {
        counter.step("one", emptyMap())
        counter.trait("store", "site")
        counter.step("two", mapOf("via" to "setup"))
        assertEquals(emptyList<String>(), told.lines)
        counter.open(told)
        counter.step("three", emptyMap())
        assertEquals(listOf("store=site", "one", "two {via=setup}", "three"), told.lines)
    }

    @Test
    fun aNoDropsWhatWasHeldAndWhatFollows() {
        counter.step("one", emptyMap())
        counter.close()
        counter.step("two", emptyMap())
        assertEquals(emptyList<String>(), told.lines)
        // A later yes counts from then on.
        counter.open(told)
        counter.step("three", emptyMap())
        assertEquals(listOf("three"), told.lines)
    }

    @Test
    fun aNoAfterAYesForgetsThePhone() {
        counter.open(told)
        counter.step("one", emptyMap())
        counter.close()
        counter.step("two", emptyMap())
        assertEquals(listOf("one", "forget and stop"), told.lines)
    }

    @Test
    fun withoutAnAnswerItNeverGrows() {
        repeat(10) { counter.step("step$it", emptyMap()) }
        counter.open(told)
        assertEquals(listOf("step0", "step1", "step2"), told.lines)
    }

    @Test
    fun aTraitGoesOutWhenItChanges() {
        counter.open(told)
        counter.trait("my_ai", "none")
        counter.trait("my_ai", "none")
        counter.trait("my_ai", "gemini")
        assertEquals(listOf("my_ai=none", "my_ai=gemini"), told.lines)
    }

    @Test
    fun erasingEverythingStartsAsSomeoneNew() {
        counter.startOver()
        counter.open(told)
        counter.trait("store", "site")
        counter.startOver()
        counter.step("one", emptyMap())
        assertEquals(listOf("store=site", "forget", "store=site", "one"), told.lines)
    }
}
