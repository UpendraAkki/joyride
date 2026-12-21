package com.phoneuse.agent

/**
 * Finds the installed app the model named. Labels differ between phones ("Maps" on one, "Google Maps" on
 * another), so a name matches, in order:
 * - a label equal to it, then a label containing it;
 * - for names of two or more words, an app whose label shares a word with the name and whose label and
 *   package together cover every word ("Google Maps" → "Maps", com.google.android.apps.maps), the shortest
 *   label first;
 * - the name without its first word, equal to a label ("Google Chrome" → "Chrome").
 * Null when none fits, so the caller can say so.
 */
internal object AppMatch {
    fun find(name: String, apps: List<AppInfo>): AppInfo? {
        val n = name.trim()
        if (n.isEmpty()) return null
        apps.firstOrNull { it.label.equals(n, ignoreCase = true) }?.let { return it }
        apps.firstOrNull { it.label.contains(n, ignoreCase = true) }?.let { return it }
        val words = words(n)
        if (words.size < 2) return null
        apps.filter { covers(it, words) }.minByOrNull { it.label.length }?.let { return it }
        val rest = words.drop(1).joinToString(" ")
        return apps.firstOrNull { words(it.label).joinToString(" ") == rest }
    }

    private fun covers(app: AppInfo, words: List<String>): Boolean {
        val label = words(app.label)
        if (label.none { it in words }) return false
        val pkg = app.packageName.lowercase()
        return words.all { it in label || pkg.contains(it) }
    }

    private fun words(s: String): List<String> =
        s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
}
