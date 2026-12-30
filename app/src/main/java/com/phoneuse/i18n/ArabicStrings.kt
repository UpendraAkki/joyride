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
            putAll(arabicPlans)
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
        Template(Regex("That sounded like (.+)\\. Tap the mic again")) { "يبدو أنها ${part(it.groupValues[1])}. انقر على الميكروفون مجدداً" },
        Template(Regex("Save and get (\\d+) MB")) { "حفظ وتنزيل ${it.groupValues[1]} م.ب" },
        Template(Regex("I can hear (.+) better")) { "يمكنني سماع ${it.groupValues[1]} بشكل أفضل" },
        Template(Regex("I hear (.+) better now")) { "أسمع ${it.groupValues[1]} الآن بشكل أفضل" },
        Template(Regex("(.+), (\\d{1,4}) MB\\. Your voice stays on this phone\\.")) { "${it.groupValues[1]}، ${it.groupValues[2]} م.ب. صوتك يبقى على هذا الهاتف." },
        Template(Regex("Better (.+) on its way, (.*)")) { "نسخة أفضل من ${it.groupValues[1]} في الطريق، ${it.groupValues[2]}" },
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
        // what is asked before a message, a call or a delete
        Template(Regex("Send this to (.+) again\\?")) { "هل أرسل هذا إلى ${it.groupValues[1]} مرة أخرى؟" },
        Template(Regex("Send this to (.+)\\?")) { "هل أرسل هذا إلى ${it.groupValues[1]}؟" },
        Template(Regex("Send this text to (.+)\\?")) { "هل أرسل هذه الرسالة النصية إلى ${it.groupValues[1]}؟" },
        Template(Regex("To (.+) · (\\d{1,9}) characters")) { "إلى ${it.groupValues[1]} · عدد الأحرف ${it.groupValues[2]}" },
        // A name on top of a message: at most a few words, so no sentence that starts with "To" is taken for one.
        Template(Regex("To (\\S+(?: \\S+){0,5})")) { "إلى ${it.groupValues[1]}" },
        Template(Regex(" \\((\\d{1,9}) more characters\\)")) { " (بقي ${it.groupValues[1]} حرفاً)" },
        Template(Regex("Subject: (.+)")) { "الموضوع: ${it.groupValues[1]}" },
        Template(Regex("Fields: (.+)")) { "الحقول: ${it.groupValues[1]}" },
        Template(Regex("Call (.+)\\?")) { "هل أتصل بـ ${it.groupValues[1]}؟" },
        Template(Regex("Set an alarm for (.+)\\?")) { "هل أضبط منبّهاً على ${it.groupValues[1]}؟" },
        Template(Regex("Start a (.+) timer\\?")) { "هل أبدأ مؤقّتاً مدته ${part(it.groupValues[1])}؟" },
        Template(Regex("Move (\\d{1,9}) files? to the trash\\?")) {
            "هل أنقل ${plural(it.groupValues[1].toInt(), "ملفاً واحداً", "ملفين", "ملفات", "ملفاً")} إلى سلة المهملات؟"
        },
        Template(Regex("(\\d{1,9}) more")) { "و${it.groupValues[1]} أخرى" },
        // notifications
        Template(Regex("(\\d{1,9}) results")) { plural(it.groupValues[1].toInt(), "نتيجة واحدة", "نتيجتان", "نتائج", "نتيجة") },
        Template(Regex("(\\d{1,9}) tasks finished")) {
            "انتهت " + plural(it.groupValues[1].toInt(), "مهمة واحدة", "مهمتان", "مهام", "مهمة")
        },
        Template(Regex("Step (\\d{1,9})")) { "الخطوة ${it.groupValues[1]}" },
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
        Template(Regex("Starts over on (.+)\\. Until then your own free key keeps me going\\.")) {
            "يبدأ من جديد في ${it.groupValues[1]}. حتى ذلك الحين أواصل بمفتاحك المجاني."
        },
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
        Template(Regex("(\\d) free tasks left: ask me anything\\.")) { "بقيت ${it.groupValues[1]} مهام مجانية: اطلب مني أي شيء." },
        // the plans
        Template(Regex("Your free tasks are done, and I've saved you about (.+) so far\\. Choose how we go on\\.")) {
            "انتهت مهامك المجانية، ووفّرت عليك نحو ${part(it.groupValues[1])} حتى الآن. اختر كيف نواصل."
        },
        Template(Regex("(\\d{1,9}) hours")) {
            plural(it.groupValues[1].toInt(), "ساعة واحدة", "ساعتان", "ساعات", "ساعة")
        },
        Template(Regex("(\\d{1,9}) h (\\d{1,2}) min")) { "${it.groupValues[1]} س ${it.groupValues[2]} د" },
        Template(Regex("You've saved (\\d{1,9}) shortcuts, as many as are free\\. They keep working either way\\.")) {
            "حفظت ${plural(it.groupValues[1].toInt(), "اختصاراً واحداً", "اختصارين", "اختصارات", "اختصاراً")}، وهو العدد المجاني. ستبقى تعمل في كل الأحوال."
        },
        Template(Regex("(\\d{1,9}) tasks every month")) { "${it.groupValues[1]} مهمة كل شهر" },
        Template(Regex("(\\d{1,9}) tasks")) { "${it.groupValues[1]} مهمة" },
        Template(Regex("(\\d{1,9}) tasks, to use whenever you like")) { "${it.groupValues[1]} مهمة، تستخدمها متى شئت" },
        Template(Regex("(\\d{1,9}) tasks are yours!")) { "${it.groupValues[1]} مهمة صارت لك!" },
        Template(Regex("(\\d{1,9}) of your tasks left")) { "بقي ${it.groupValues[1]} من مهامك" },
        // A pack's name comes in already translated, like a plan's.
        Template(Regex("Get (\\d{1,9} مهمة)")) { "احصل على ${it.groupValues[1]}" },
        Template(Regex("(.+) a year until you cancel, whenever you like\\.")) { "${it.groupValues[1]} في السنة حتى تلغي، متى شئت." },
        Template(Regex("(.+) a month until you cancel, whenever you like\\.")) { "${it.groupValues[1]} في الشهر حتى تلغي، متى شئت." },
        Template(Regex("(.+) once\\. No subscription, nothing more to pay\\.")) { "${it.groupValues[1]} مرة واحدة. بلا اشتراك ولا مدفوعات أخرى." },
        Template(Regex("(.*\\d.*) a month")) { "${it.groupValues[1]} في الشهر" },
        Template(Regex("Later (.*\\d.*)")) { "لاحقاً ${it.groupValues[1]}" },
        Template(Regex("Save (\\d{1,2})%")) { "وفّر ${it.groupValues[1]}%" },
        Template(Regex("The plan you have stays until (.+) and won't renew\\. The new one is paid today\\.")) {
            "تبقى خطتك الحالية حتى ${it.groupValues[1]} ولن تتجدد. وتُدفع الجديدة اليوم."
        },
        Template(Regex("Ends on (.+)")) { "تنتهي في ${it.groupValues[1]}" },
        Template(Regex("Renews on (.+)")) { "تتجدد في ${it.groupValues[1]}" },
        // The plan's name comes in already translated.
        Template(Regex("Get (برو|بلس)")) { "احصل على ${it.groupValues[1]}" },
        Template(Regex("(برو|بلس) is on!")) { "تم تفعيل ${it.groupValues[1]}!" },
        Template(Regex("You pay in your browser\\. The moment it's through, (.+) switches on here by itself\\.")) {
            "تدفع في متصفحك. وما إن تتم العملية حتى تُفعَّل خطة ${it.groupValues[1]} هنا تلقائياً."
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
