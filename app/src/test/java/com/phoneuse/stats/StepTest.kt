package com.phoneuse.stats

import com.phoneuse.app.AuthMode
import com.phoneuse.app.Source
import com.phoneuse.model.ModelException
import com.phoneuse.ui.chat.DEMOS
import com.phoneuse.ui.chat.SUGGESTIONS
import com.phoneuse.ui.chat.suggested
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class StepTest {
    /** Names Google keeps for itself: an event under one of them is dropped without a word. */
    private val taken = (
        "ad_activeview ad_click ad_exposure ad_impression ad_query ad_reward adunit_exposure app_background app_clear_data " +
            "app_exception app_remove app_store_refund app_store_subscription_cancel app_store_subscription_convert " +
            "app_store_subscription_renew app_update app_upgrade dynamic_link_app_open dynamic_link_app_update " +
            "dynamic_link_first_open error first_open first_visit in_app_purchase notification_dismiss notification_foreground " +
            "notification_open notification_receive notification_send os_update session_start session_start_with_rollout user_engagement"
        ).split(' ')
    private val takenStarts = listOf("firebase_", "google_", "ga_", "_")

    private fun fits(name: String, longest: Int) {
        assertTrue(name, Regex("[a-z][a-z0-9_]*").matches(name) && name.length <= longest)
        assertFalse(name, name in taken || takenStarts.any(name::startsWith))
    }

    @Test
    fun googleTakesEveryName() {
        Step.entries.forEach { fits(it.event, 40) }
        Trait.entries.forEach { fits(it.name.lowercase(), 24) }
        facts().forEach { fits(it.key, 40) }
        for (list in listOf(Place.entries, Via.entries, Ai.entries, Task.entries, Plan.entries, Why.entries)) {
            list.forEach { assertTrue(it.name, it.name.length <= 36) }
        }
    }

    @Test
    fun aFactIsAWordFromTheListsOrANumber() {
        for (fact in facts()) {
            val value = fact.value
            assertTrue(fact.key, value is Long || Regex("[a-z_]+").matches(value as String))
        }
        assertEquals(facts().size, facts().map { it.key }.toSet().size)
    }

    /** The promise on the privacy page, kept by the code: there is no way to hand the counting a text. */
    @Test
    fun nothingHereTakesAText() {
        for (type in listOf(Stats::class.java, Fact.Companion::class.java, Fact::class.java, Step::class.java)) {
            for (method in type.declaredMethods.filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic && it.name != "valueOf" }) {
                val texts = method.parameterTypes.filter { it == String::class.java || it == CharSequence::class.java || it == Any::class.java || it == Map::class.java }
                assertTrue("${type.simpleName}.${method.name} takes a text", texts.isEmpty())
            }
        }
    }

    @Test
    fun onlyOurOwnExamplesHaveAName() {
        val examples = (DEMOS + SUGGESTIONS).distinctBy { it.prompt }
        for (example in examples) {
            assertNotEquals(example.label, Task.OWN, example.counted)
            assertEquals(example.counted, suggested(" ${example.prompt}\n"))
        }
        assertEquals(examples.size, examples.map { it.counted }.toSet().size)
        assertEquals(Task.OWN, suggested("text Sam that I'm late"))
    }

    @Test
    fun anErrorFromAnAiServiceIsNeverPassedOn() {
        assertEquals(Why.AI_REFUSED, Why.of("no funds left for sam@example.com", online = true))
        assertEquals(Why.OFFLINE, Why.of(null as String?, online = false))
        assertEquals(Why.OTHER, Why.of(null as String?, online = true))
        assertEquals(Why.FREE_USED_UP, Why.of(ModelException.HOSTED_TRIAL_OVER, online = true))
        assertEquals(Why.DAY_USED_UP, Why.of(ModelException.QUOTA, online = true))
    }

    @Test
    fun whereATaskCameFrom() {
        assertEquals(Via.VOICE, Via.of(Source.APP, spoken = true))
        assertEquals(Via.APP, Via.of(Source.APP, spoken = false))
        assertEquals(Via.ROUTINE, Via.of(Source.ROUTINE, spoken = true))
        assertEquals(Ai.OURS, Ai.of(AuthMode.COMPATIBLE, ours = true))
        assertEquals(Ai.OTHER, Ai.of(AuthMode.COMPATIBLE, ours = false))
        assertEquals(Plan.PRO, Plan.of("pro"))
        assertEquals(Plan.NONE, Plan.of(null))
    }

    private fun facts() = listOf(
        Fact.via(Via.SHEET), Fact.ai(Ai.GEMINI), Fact.task(Task.SLOW_PHONE), Fact.plan(Plan.PLUS_YEARLY), Fact.why(Why.KEY_REFUSED),
        Fact.hands(true), Fact.seconds(23), Fact.steps(6),
    )
}
