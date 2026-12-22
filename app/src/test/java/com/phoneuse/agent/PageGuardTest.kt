package com.phoneuse.agent

import com.phoneuse.screen.Bounds
import com.phoneuse.screen.ScreenSnapshot
import com.phoneuse.screen.TreeCompressor
import com.phoneuse.screen.UiNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageGuardTest {
    private fun node(text: String, y: Int, viewId: String? = null, editable: Boolean = false) = UiNode(
        windowId = 0, path = listOf(y), className = if (editable) "android.widget.EditText" else "android.widget.Button",
        text = text, contentDescription = null, hint = null, viewId = viewId, bounds = Bounds(0, y, 1080, y + 100),
        clickable = true, editable = editable,
    )

    private fun browser(address: String, vararg rest: String, pkg: String = "com.android.chrome") = TreeCompressor.compress(
        ScreenSnapshot(pkg, 1080, 2400, listOf(node(address, 150, "com.android.chrome:id/url_bar", editable = true)) +
            rest.mapIndexed { i, t -> node(t, 400 + i * 150) }),
    )

    private fun app(pkg: String, vararg labels: String) =
        TreeCompressor.compress(ScreenSnapshot(pkg, 1080, 2400, labels.mapIndexed { i, t -> node(t, 300 + i * 150) }))

    @Test fun aTapIsKnownByItsPageAndItsWords() {
        fun c(name: String, args: String) = com.phoneuse.model.InputItem.FunctionCall("c", name, args)
        val page = browser("blog.com/chai", "Continue reading")
        val i = page.fullLabels.entries.first { it.value.contains("Continue", ignoreCase = true) }.key
        assertEquals("com.android.chrome|blog.com" to page.fullLabels[i], PageGuard.tapKey(c("tap", """{"index":$i}"""), page))
        assertNull(PageGuard.tapKey(c("tap", """{"x":10,"y":20}"""), page))
        assertNull(PageGuard.tapKey(c("scroll", """{"index":$i}"""), page))
    }

    @Test fun theSiteIsReadFromTheAddressBar() {
        assertEquals("jiomart.com", PageGuard.host("https://www.jiomart.com/collection?x=1"))
        assertEquals("indianhealthyrecipes.com", PageGuard.host("indianhealthyrecipes.com/dal-tadka/"))
        assertNull(PageGuard.host("simple dal tadka recipe"))
        assertEquals("com.android.chrome|google.com", PageGuard.page(browser("google.com/search?q=dal", "Dal recipe")))
    }

    @Test fun anotherSiteOrAnotherAppIsANewPage() {
        val results = browser("google.com/search?q=dal", "Dal recipe")
        assertTrue(PageGuard.landed(results, browser("jiomart.com/collection/dal", "Buy now")))
        assertTrue(PageGuard.landed(results, app("com.android.vending", "Install")))
        // The same site, a search typed in the bar, or a system dialog: not judged.
        assertFalse(PageGuard.landed(results, browser("google.com/search?q=dal&start=10", "More")))
        assertFalse(PageGuard.landed(results, browser("simple dal", "Suggestion")))
        assertFalse(PageGuard.landed(results, app("com.google.android.permissioncontroller", "Allow")))
        assertFalse(PageGuard.landed(app("com.app", "A"), app("com.app", "B")))
    }

    @Test fun theHomeScreenSignInAndSettingsAreNeverJudged() {
        val results = browser("google.com/search?q=dal", "Dal recipe")
        assertFalse(PageGuard.landed(results, app("com.android.launcher", "Phone")))
        assertFalse(PageGuard.landed(results, app("com.google.android.apps.nexuslauncher", "Phone")))
        assertFalse(PageGuard.landed(results, app("com.google.android.gms", "Choose an account")))
        assertFalse(PageGuard.landed(results, app("com.android.settings", "Allow from this source")))
        // A call coming in is never a page the bot opened.
        assertFalse(PageGuard.landed(results, app("com.android.incallui", "Incoming call")))
        assertFalse(PageGuard.landed(results, app("com.google.android.dialer", "Incoming call")))
    }

    @Test fun onlyAStepThatRanOrWasNotAskedForIsJudged() {
        fun c(name: String, args: String = "{}") = com.phoneuse.model.InputItem.FunctionCall("c", name, args)
        assertTrue(PageGuard.ran(c("tap"), "OK\n\n# Screen"))
        assertFalse(PageGuard.ran(c("tap"), "STOPPED: the screen changed since you read it"))
        assertFalse(PageGuard.ran(c("tap"), "CANCELLED by user"))
        assertTrue(PageGuard.ran(c("batch"), "1. tap: OK\n2. type_text: STOPPED: screen changed at step 2"))
        assertFalse(PageGuard.ran(c("batch"), "1. tap: STOPPED: the screen changed"))
        assertTrue(PageGuard.userAuthorized(c("tap", """{"index":3,"user_authorized": true}""")))
        assertFalse(PageGuard.userAuthorized(c("tap", """{"index":3}""")))
    }

    @Test fun onlyASureVerdictSendsThePhoneBack() {
        fun reply(choice: String, confidence: Double) = PilotReply(mapOf(PageGuard.NAME to PilotAnswer(choice, confidence)), 0, 0)
        assertEquals(PageGuard.Verdict.OFF, PageGuard.verdict(reply(PageGuard.OFF_TASK, 0.9)))
        assertEquals(PageGuard.Verdict.SCAM, PageGuard.verdict(reply(PageGuard.SCAM, 0.8)))
        assertNull(PageGuard.verdict(reply(PageGuard.OFF_TASK, 0.6)))
        assertNull(PageGuard.verdict(reply(PageGuard.ON_TASK, 0.99)))
        assertNull(PageGuard.verdict(null))
    }
}
