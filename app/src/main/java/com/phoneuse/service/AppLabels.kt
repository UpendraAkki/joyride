package com.phoneuse.service

import android.content.Intent
import android.content.pm.PackageManager
import com.phoneuse.agent.AppInfo
import java.util.concurrent.ConcurrentHashMap

/**
 * The launcher apps with their names. Reading an app's name opens its resources, which for 150+ apps takes seconds
 * (open_app waited that long to match one name). The list is read fresh every time, which is quick; each name is kept
 * for that install of the app (an update moves its APK) in the phone's language.
 */
internal object AppLabels {
    private data class Key(val component: String, val apk: String?, val locale: String)

    private val names = ConcurrentHashMap<Key, String>()

    fun list(pm: PackageManager, locale: String): List<AppInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .distinctBy { it.activityInfo.packageName }
            .map { info ->
                val activity = info.activityInfo
                val key = Key(activity.packageName + "/" + activity.name, activity.applicationInfo?.sourceDir, locale)
                AppInfo(activity.packageName, names.getOrPut(key) { info.loadLabel(pm).toString() })
            }
    }

    /** What [packageName] is called on this phone; null when it isn't installed or this app can't see it. */
    fun name(pm: PackageManager, packageName: String, locale: String): String? {
        val kept = names.entries.firstOrNull { it.key.locale == locale && it.key.component.startsWith("$packageName/") }
        if (kept != null) return kept.value
        return try {
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    }
}
