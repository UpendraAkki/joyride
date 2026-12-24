package com.phoneuse.i18n

/**
 * Arabic text for [tr]. Every key is the exact English string the code passes to [tr]; a string with no entry
 * stays English, so the app never shows a blank. Text with a changing part (a number, a name) goes through
 * [templates]. Names and identifiers the app or the model rely on are left in English on purpose.
 */
object ArabicStrings {
    private val exact: Map<String, String> by lazy {
        HashMap<String, String>().apply {
            putAll(arabicErrors)
            putAll(arabicPermissions)
            putAll(arabicChat)
            putAll(arabicHome)
            putAll(arabicSettings)
            putAll(arabicStart)
            putAll(arabicWork)
        }
    }

    private class Template(val regex: Regex, val build: (MatchResult) -> String)

    /** A captured part of a template: its own translation when it has one, otherwise as written. */
    private fun part(text: String): String = translate(text)

    /** Arabic number agreement: 1 and 2 have their own forms, 3 to 10 take the plural, 11 and up the singular. */
    private fun plural(n: Int, one: String, two: String, few: String, many: String): String = when {
        n == 1 -> one
        n == 2 -> two
        n in 3..10 -> "$n $few"
        else -> "$n $many"
    }

    private val templates: List<Template> = listOf(
        Template(Regex("(.+) permission needed")) { "صلاحية «${part(it.groupValues[1])}» مطلوبة" },
        Template(Regex("(\\d{1,9}) seconds")) {
            plural(it.groupValues[1].toInt(), "ثانية واحدة", "ثانيتان", "ثوانٍ", "ثانية")
        },
        Template(Regex("(\\d{1,9}) minutes")) {
            plural(it.groupValues[1].toInt(), "دقيقة واحدة", "دقيقتان", "دقائق", "دقيقة")
        },
        Template(Regex("Done in (.+)")) { "تمّت خلال ${part(it.groupValues[1])}" },
        Template(Regex("Working · (.+)")) { "يعمل · ${it.groupValues[1]}" },
        Template(Regex("(\\d{1,9}) steps?")) {
            plural(it.groupValues[1].toInt(), "خطوة واحدة", "خطوتان", "خطوات", "خطوة")
        },
        Template(Regex("Stopped after (.+)")) { "توقّفت بعد ${part(it.groupValues[1])}" },
        Template(Regex("(.+), then (\\d{1,9}) more steps?")) {
            part(it.groupValues[1]) + "، ثم " + plural(it.groupValues[2].toInt(), "خطوة أخرى", "خطوتان أخريان", "خطوات أخرى", "خطوة أخرى")
        },
        Template(Regex("Opening ([^…]+)")) { "أفتح ${it.groupValues[1]}" },
        Template(Regex("Tapping “(.+)”")) { "أضغط على «${it.groupValues[1]}»" },
        Template(Regex("Holding “(.+)”")) { "أضغط مطوّلاً على «${it.groupValues[1]}»" },
        Template(Regex("Typing in “(.+)”")) { "أكتب في «${it.groupValues[1]}»" },
        Template(Regex("All \\d{1,9} free tasks used")) { "استخدمت كل المهام المجانية" },
        Template(Regex("(\\d{1,9}) of (\\d{1,9}) free tasks used")) { "استخدمت ${it.groupValues[1]} من ${it.groupValues[2]} مهام مجانية" },
        Template(Regex("All \\d{1,9} tasks used this month")) { "استخدمت كل مهام هذا الشهر" },
        Template(Regex("(\\d{1,9}) of (\\d{1,9}) tasks this month")) { "${it.groupValues[1]} من ${it.groupValues[2]} مهمة هذا الشهر" },
        Template(Regex("(\\d{1,9}) requests today")) {
            plural(it.groupValues[1].toInt(), "طلب واحد", "طلبان", "طلبات", "طلباً") + " اليوم"
        },
        Template(Regex("(\\d{1,9}) free left")) { "بقي ${it.groupValues[1]} مجاناً" },
        Template(Regex("(\\d{1,9}) left")) { "بقي ${it.groupValues[1]}" },
        Template(Regex("(\\d{1,9}) today")) { "${it.groupValues[1]} اليوم" },
        Template(Regex("Starts over on (.+)")) { "يبدأ من جديد في ${it.groupValues[1]}" },
        Template(Regex("It starts over today at (.+)\\.")) { "يبدأ من جديد اليوم الساعة ${it.groupValues[1]}." },
        Template(Regex("It starts over tomorrow at (.+)\\.")) { "يبدأ من جديد غداً الساعة ${it.groupValues[1]}." },
        Template(Regex("(\\d{1,9}) needed")) { "مطلوب ${it.groupValues[1]}" },
        Template(Regex("Allowed · (.+)")) { "مسموح · ${part(it.groupValues[1])}" },
        Template(Regex("(\\d{1,9}) things remembered")) { "الأشياء المحفوظة: ${it.groupValues[1]}" },
        Template(Regex("Your install ID: (.+) \\(tap to copy\\)")) { "معرّف التثبيت: ${it.groupValues[1]} (انقر للنسخ)" },
        Template(Regex("Our server didn't answer \\((\\d+)\\)\\. Try again in a minute\\.")) {
            "لم يستجب خادمنا (${it.groupValues[1]}). حاول مرة أخرى بعد دقيقة."
        },
    )

    /** What texts without an entry became, so a redraw doesn't try every template again. */
    private val built = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun translate(en: String): String {
        exact[en]?.let { return it }
        built[en]?.let { return it }
        val ar = templates.firstNotNullOfOrNull { t -> t.regex.matchEntire(en)?.let(t.build) } ?: en
        if (built.size > 500) built.clear()
        built[en] = ar
        return ar
    }
}
