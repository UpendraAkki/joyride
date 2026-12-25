package com.phoneuse.app

import com.phoneuse.ui.settings.privacyBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PrivacyTextTest {
    private val inApp = File("src/main/assets/privacy.html").readText()

    @Test
    fun theAppAndTheSiteSayTheSame() {
        assertEquals(File("../site/public/privacy.html").readText().replace("\r\n", "\n"), inApp.replace("\r\n", "\n"))
    }

    @Test
    fun theAppShowsTheTextWithoutThePage() {
        val body = privacyBody(inApp)
        assertTrue(body.trimStart().startsWith("<p class=\"muted\">"))
        assertTrue("support@dothis.bot" in body)
        for (part in listOf("<style", "<h1", "<!--", "</main>")) assertFalse(part, part in body)
    }

    @Test
    fun theInstallIdComesFromTheToken() {
        // {"iid":"abc-123","iat":1}
        assertEquals("abc-123", HostedPlan.installIdOf("dt1.eyJpaWQiOiJhYmMtMTIzIiwiaWF0IjoxfQ.sig"))
        assertEquals(null, HostedPlan.installIdOf("anything"))
        assertEquals(null, HostedPlan.installIdOf("dt1.%%%.sig"))
    }

    @Test
    fun aCrashNoteNamesTheCodeAndNeverTheMessage() {
        val note = CrashLog.describe(IllegalStateException("Mum's flat: 12 Mill Road", RuntimeException("secret")), "DoThis bot 1")
        assertTrue(note, note.startsWith("DoThis bot 1\njava.lang.IllegalStateException\n"))
        assertTrue(note, "Caused by: java.lang.RuntimeException" in note)
        assertTrue(note, "PrivacyTextTest" in note)
        assertFalse(note, "Mill Road" in note || "secret" in note)
    }
}
