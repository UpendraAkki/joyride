package com.phoneuse.app

import android.content.Context
import com.phoneuse.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The website's copy of DoThis bot (the build with store=site, the file dothis.bot/download offers) installs and
 * opens with the control features off, and asks for Accessibility and notification access once on the first open
 * ([com.phoneuse.ui.setup.SetupScreen]). Every other build has those from the start.
 *
 * Nothing is downloaded or loaded at runtime: the app never fetches or runs code from the server. (An earlier
 * version pulled a code bundle down with a DexClassLoader; that path was inert — nothing ever read the loaded code —
 * and downloading-and-executing code next to an Accessibility service is exactly the pattern Play Protect blocks as
 * a harmful app, so it is gone.)
 */
object SiteUpdate {
    /** Whether this copy of the app is the one the website offers. */
    val isSiteBuild: Boolean = BuildConfig.STORE == "site"

    private const val PREFS = "site_update"
    private const val KEY_ASKED = "permissions_asked"

    private val _askPermissions = MutableStateFlow(false)

    /** Whether the app should now ask for Accessibility and notification access: once, on the first open. */
    val askPermissions: StateFlow<Boolean> = _askPermissions.asStateFlow()

    /**
     * Runs at start (from [AppGraph.init]). On the website's copy, decides whether to ask for control once. Does
     * nothing on the other builds, where control is expected from the start.
     */
    fun check(context: Context) {
        if (!isSiteBuild) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _askPermissions.value = !prefs.getBoolean(KEY_ASKED, false)
    }

    /** The app has asked for Accessibility and notification access ([com.phoneuse.ui.setup.SetupScreen]). */
    fun markAsked(context: Context) {
        if (!isSiteBuild) return
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ASKED, true).apply()
        _askPermissions.value = false
    }
}
