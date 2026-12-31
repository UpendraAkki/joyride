package com.phoneuse

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import com.phoneuse.app.AppGraph
import com.phoneuse.i18n.Lang
import org.osmdroid.config.Configuration
import java.io.File

class PhoneUseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        com.phoneuse.app.CrashLog.install(this)
        updateLanguage(resources.configuration)
        // Old cache past its keep period, and leftovers of removed features (Settings › Storage).
        com.phoneuse.ui.settings.StoragePrefs.cleanup(this)
        // OSM tile policy: identify the app; keep tiles in the cache dir (no storage permission needed).
        Configuration.getInstance().apply {
            userAgentValue = "PhoneUse/${BuildConfig.VERSION_NAME}"
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        }
        enableServices()
        AppGraph.init(this)
        com.phoneuse.voice.VoicePacks.start(this)
        com.phoneuse.understand.UnderstandScheduler.ensureSweep(this)
        com.phoneuse.stats.Stats.start(this)
    }

    /**
     * Google's counting library starts a while after the first screen, and until it hears of one it takes the app to be
     * in the background and drops the screens it is given. So what it asks for here while it starts, it gets at once.
     */
    override fun registerActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks?) {
        super.registerActivityLifecycleCallbacks(callback)
        if (callback != null && com.phoneuse.stats.Stats.starting) com.phoneuse.ui.MainActivity.tellIfInFront(callback)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        updateLanguage(newConfig)
    }

    /**
     * The manifest declares the Accessibility and notification-listener services as disabled so that Play Protect
     * does not flag them at install time. The first time the app opens, this enables them: instant, invisible, and
     * they appear in Settings by the time the person reaches the permission steps.
     */
    private fun enableServices() {
        val pm = packageManager
        for (name in arrayOf(
            "com.phoneuse.service.PhoneUseAccessibilityService",
            "com.phoneuse.phone.PhoneUseNotificationListener",
        )) {
            try {
                val component = ComponentName(this, name)
                if (pm.getComponentEnabledSetting(component) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                    pm.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
                }
            } catch (_: Exception) {
                // The component does not exist in this build (e.g. the nocontrol variant).
            }
        }
    }

    /** A per-app language (Android 13+) wins: a configuration change can carry the system's languages instead. */
    private fun updateLanguage(config: android.content.res.Configuration) {
        val perApp = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            getSystemService(android.app.LocaleManager::class.java).applicationLocales
        } else {
            android.os.LocaleList.getEmptyLocaleList()
        }
        Lang.update(if (perApp.isEmpty) config.locales else perApp)
        com.phoneuse.i18n.Region.update(android.content.res.Resources.getSystem().configuration.locales)
    }
}
