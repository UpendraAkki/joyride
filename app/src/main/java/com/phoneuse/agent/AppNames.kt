package com.phoneuse.agent

/**
 * What people call an app. The model works with package names ("com.android.settings"); a person must never have to
 * read one. The service fills [lookup] with the phone's own names; without it (unit tests, an app that is gone) the
 * package's own telling word is used.
 */
object AppNames {
    @Volatile var lookup: (String) -> String? = { null }

    /** The app's name on this phone, for [text] given as a package name or as a name already. */
    fun of(text: String): String {
        val name = text.trim()
        return if (isPackage(name)) known(name) ?: spoken(name) else name
    }

    /** The phone's own name for [packageName]; null when it has none (not installed, no service). */
    fun known(packageName: String): String? {
        if (!isPackage(packageName)) return null
        val name = try {
            lookup(packageName)
        } catch (_: Exception) {
            null
        }
        return name?.trim()?.takeIf { it.isNotEmpty() && !isPackage(it) }
    }

    /** "com.whatsapp": words joined by dots, no spaces. */
    fun isPackage(text: String): Boolean = PACKAGE.matches(text)

    /** "com.google.android.apps.maps" → "Maps": the last word that says something. */
    private fun spoken(packageName: String): String {
        val parts = packageName.split('.')
        val word = parts.drop(1).lastOrNull { it.lowercase() !in EMPTY_WORDS } ?: parts.last()
        return word.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
    }

    private val PACKAGE = Regex("""[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+""")
    private val EMPTY_WORDS = setOf("android", "app", "apps", "mobile", "client", "main", "phone", "prod", "release", "lite")
}
