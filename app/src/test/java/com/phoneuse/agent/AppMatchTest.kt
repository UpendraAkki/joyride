package com.phoneuse.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppMatchTest {
    private val apps = listOf(
        AppInfo("com.google.android.googlequicksearchbox", "Google"),
        AppInfo("com.google.android.apps.maps", "Maps"),
        AppInfo("com.android.chrome", "Chrome"),
        AppInfo("com.google.android.youtube", "YouTube"),
        AppInfo("com.google.android.apps.youtube.music", "YT Music"),
        AppInfo("com.android.settings", "Settings"),
        AppInfo("com.samsung.android.app.notes", "Samsung Notes"),
    )

    private fun pkg(name: String) = AppMatch.find(name, apps)?.packageName

    @Test fun anExactOrContainedLabelWinsFirst() {
        assertEquals("com.google.android.apps.maps", pkg("maps"))
        assertEquals("com.google.android.googlequicksearchbox", pkg("Google"))
        assertEquals("com.samsung.android.app.notes", pkg("Notes"))
        assertEquals("com.android.settings", pkg("Settings"))
    }

    @Test fun aLongerNameFindsTheShortLabelThroughItsPackage() {
        assertEquals("com.google.android.apps.maps", pkg("Google Maps"))
        assertEquals("com.google.android.apps.youtube.music", pkg("YouTube Music"))
    }

    @Test fun aBrandWordInFrontIsDropped() {
        assertEquals("com.android.chrome", pkg("Google Chrome"))
    }

    @Test fun nothingFitsIsNull() {
        assertNull(pkg("Uber"))
        assertNull(pkg("Google Pay"))
        assertNull(pkg("  "))
    }
}
