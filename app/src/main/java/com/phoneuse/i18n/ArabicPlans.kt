package com.phoneuse.i18n

/** Arabic text for the plans: choosing one, paying for it, bringing it back (plans, ui/paywall, app/PlayBilling.kt). */
internal val arabicPlans: Map<String, String> = mapOf(
    // what opened them, and what each one gives (plans/PlanWords.kt)
    "Let's keep going!" to "لنواصل معاً!",
    "Your free tasks are done. Choose how we go on." to "انتهت مهامك المجانية. اختر كيف نواصل.",
    "Keep going today" to "واصل اليوم",
    "Google's free amount on your key is used up for today. With Pro I run on our own AI." to
        "انتهى رصيد Google المجاني على مفتاحك لليوم. مع برو أعمل على ذكائنا الاصطناعي.",
    "Save as many as you like" to "احفظ ما تشاء",
    "Let me do it on time" to "دعني أنجزها في موعدها",
    "Your first routine that works your phone is free. More come with a plan, and reminders stay free." to
        "أول روتين يشغّل هاتفك مجاني. المزيد يأتي مع خطة، والتذكيرات تبقى مجانية.",
    "Skip the key" to "بدون مفتاح",
    "With Pro I run on our own AI, and there is nothing to set up." to
        "مع برو أعمل على ذكائنا الاصطناعي، ولا حاجة إلى أي إعداد.",
    "Do more with me" to "أنجز معي أكثر",
    "Tasks on your own free key stay free, always. A plan adds what a key can't do." to
        "المهام بمفتاحك المجاني تبقى مجانية دائماً. والخطة تضيف ما لا يستطيعه المفتاح.",
    "I run on our own AI, right away" to "أعمل على ذكائنا الاصطناعي فوراً",
    "As many shortcuts and routines as you like" to "اختصارات وروتينات بقدر ما تشاء",
    "As many shortcuts as you like: one sentence, and the task is done" to
        "اختصارات بقدر ما تشاء: جملة واحدة وتُنجز المهمة",
    "Routines that work your phone on time" to "روتينات تشغّل هاتفك في موعدها",
    "On the AI you use now, with no limit from us" to "على الذكاء الاصطناعي الذي تستخدمه الآن، بلا حدّ من جهتنا",
    "On your own free Google key, with no limit from us" to "بمفتاح Google المجاني الخاص بك، بلا حدّ من جهتنا",
    "Yearly" to "سنوياً",
    "Monthly" to "شهرياً",
    "Once, for good" to "مرة واحدة وللأبد",
    "a year" to "في السنة",
    "a month" to "في الشهر",
    "once" to "مرة واحدة",
    "Yours for good" to "لك للأبد",
    "The last payment didn't go through" to "لم تتم الدفعة الأخيرة",
    "Ends soon" to "تنتهي قريباً",
    "Renews by itself" to "تتجدد تلقائياً",
    "Pro" to "برو",
    "Plus" to "بلس",
    "a minute" to "دقيقة",
    "an hour" to "ساعة",
    // the pages (ui/paywall)
    "Your Plus stays yours for good." to "تبقى خطة بلس لك للأبد.",
    "The last payment for this plan didn't go through. Change your card with the link in your receipt, then try again." to
        "لم تتم الدفعة الأخيرة لهذه الخطة. غيّر بطاقتك من الرابط في إيصالك، ثم حاول مرة أخرى.",
    "I can't check the code right now. Try again in a minute." to "لا يمكنني التحقق من الرمز الآن. حاول مرة أخرى بعد دقيقة.",
    "That page doesn't open right now. The link in your receipt goes there too." to
        "لا تُفتح تلك الصفحة الآن. الرابط في إيصالك يوصلك إليها أيضاً.",
    "You bought this plan on the web. The link in your receipt changes or cancels it." to
        "اشتريت هذه الخطة على الويب. الرابط في إيصالك يغيّرها أو يلغيها.",
    "I found no code in what you copied. It starts with pay_ or sub_." to "لم أجد رمزاً فيما نسخته. يبدأ بـ pay_ أو sub_.",
    "Your old subscription still renews. End it with the link in its receipt, so you don't pay twice." to
        "اشتراكك القديم ما زال يتجدد. أنهِه من الرابط في إيصاله حتى لا تدفع مرتين.",
    "This is your plan" to "هذه خطتك",
    "Try again" to "حاول مرة أخرى",
    "Google Play doesn't show the plans right now." to "لا يعرض Google Play الخطط الآن.",
    "Get my free key instead" to "احصل على مفتاحي المجاني بدلاً من ذلك",
    "Bring my plan back" to "استعد خطتي",
    "Nothing to set up" to "بلا أي إعداد",
    "With your own AI" to "بذكائك الاصطناعي",
    "With your free key" to "بمفتاحك المجاني",
    "Yours" to "خطتك",
    "Founder price" to "سعر المؤسسين",
    "Look at the payment" to "تحقق من الدفع",
    "See my receipt" to "اعرض إيصالي",
    "Change or cancel" to "تغيير أو إلغاء",
    "See all plans" to "اعرض كل الخطط",
    "Until then everything stays as it is." to "حتى ذلك الحين يبقى كل شيء كما هو.",
    "Your plan's code" to "رمز خطتك",
    "It brings the plan to your next phone." to "ينقل الخطة إلى هاتفك التالي.",
    "Paste my code" to "ألصق رمزي",
    "Bring it back" to "استعدها",
    "Find my code" to "ابحث عن رمزي",
    "Bring your plan back" to "استعد خطتك",
    "Its code is in the receipt you got by mail. It starts with pay_ or sub_." to
        "رمزها في الإيصال الذي وصلك بالبريد الإلكتروني. يبدأ بـ pay_ أو sub_.",
    "Open the payment page" to "افتح صفحة الدفع",
    "Pick another plan" to "اختر خطة أخرى",
    "Waiting for your payment" to "بانتظار الدفع",
    "Welcome back!" to "أهلاً بعودتك!",
    "One thing left: your own free key from Google. We get it together." to
        "بقي شيء واحد: مفتاحك المجاني من Google. نحصل عليه معاً.",
    "Nothing to set up. Just tell me what you need." to "لا حاجة إلى أي إعداد. فقط قل لي ما تحتاجه.",
    "Save as many shortcuts and routines as you like." to "احفظ ما تشاء من الاختصارات والروتينات.",
    "Your old subscription still renews. End it in Google Play, so you don't pay twice." to
        "ما زال اشتراكك القديم يتجدد. أنهِه في Google Play كي لا تدفع مرتين.",
    "Open Google Play" to "افتح Google Play",
    "Keep the receipt from your mail: its code brings the plan to your next phone." to
        "احتفظ بالإيصال الذي وصلك بالبريد: رمزه ينقل الخطة إلى هاتفك التالي.",
    "Skip the key with Pro" to "تخطَّ المفتاح مع برو",
    // a pack of tasks: paid once, no plan
    "Keep going without a key" to "واصل بدون مفتاح",
    "Your tasks are used up. Choose how we go on." to "انتهت مهامك. اختر كيف نواصل.",
    "No key to set up, and no end date" to "لا مفتاح تُعدّه، ولا تاريخ انتهاء",
    "No subscription" to "بلا اشتراك",
    "Keep the receipt from your mail: its code brings what is left to your next phone." to
        "احتفظ بالإيصال الذي وصلك بالبريد: رمزه ينقل ما تبقّى إلى هاتفك القادم.",
    "You pay in your browser. The moment it's through, your tasks are here by themselves." to
        "تدفع في متصفحك. وما إن تتم العملية حتى تظهر مهامك هنا تلقائياً.",
    "All your tasks are used" to "استخدمت كل مهامك",
    "Get more tasks, or add your own free key and I keep going." to "احصل على مهام أخرى، أو أضف مفتاحك المجاني وسأواصل العمل.",
    "They wait for you: there is no end date." to "تبقى بانتظارك: لا تاريخ انتهاء لها.",
    "Your tasks on our AI" to "مهامك على ذكائنا الاصطناعي",
    "Your tasks, on our AI" to "مهامك، على ذكائنا الاصطناعي",
    "Keep going with Pro" to "واصل مع برو",
    // Settings
    "Plan" to "الخطة",
    "Do more with a plan" to "أنجز أكثر مع خطة",
    "As many shortcuts and routines as you like, or our AI with nothing to set up" to
        "اختصارات وروتينات بقدر ما تشاء، أو ذكاؤنا الاصطناعي بلا أي إعداد",
    "Pro on our AI" to "برو على ذكائنا الاصطناعي",
    "You're on our AI. Tasks on your own free Gemini key are free, always." to
        "أنت على ذكائنا الاصطناعي. المهام بمفتاح Gemini المجاني الخاص بك مجانية دائماً.",
    // what went wrong (plans/WebShop.kt, app/PlayBilling.kt, agent/ModelRetry.kt)
    "I don't know this code. It looks like pay_… or sub_…" to "لا أعرف هذا الرمز. يكون هكذا: pay_… أو sub_…",
    "This plan has ended." to "انتهت هذه الخطة.",
    "That's a lot of tries. Try again in an hour." to "محاولات كثيرة. حاول مرة أخرى بعد ساعة.",
    "You already have this plan." to "لديك هذه الخطة بالفعل.",
    "Plans aren't on sale right now." to "الخطط غير متاحة للشراء الآن.",
    "The payment page doesn't open right now. Nothing was charged. Try again in a minute." to
        "لا تفتح صفحة الدفع الآن. لم يُخصم أي مبلغ. حاول مرة أخرى بعد دقيقة.",
    "I need a browser to open the payment page." to "أحتاج إلى متصفح لفتح صفحة الدفع.",
    "Google Play doesn't show the plans right now. Try again in a minute." to
        "لا يعرض Google Play الخطط الآن. حاول مرة أخرى بعد دقيقة.",
    "Google Play couldn't open the purchase." to "تعذّر على Google Play فتح عملية الشراء.",
    "Couldn't reach Google Play. Try again in a minute." to "تعذّر الوصول إلى Google Play. حاول مرة أخرى بعد دقيقة.",
    "There is no plan on this Google account." to "لا توجد خطة على حساب Google هذا.",
    "Google Play couldn't finish the purchase. Try again." to "تعذّر على Google Play إكمال الشراء. حاول مرة أخرى.",
    "Your payment is pending. The plan starts as soon as Google Play confirms it." to
        "دفعتك قيد الانتظار. تبدأ الخطة ما إن يؤكدها Google Play.",
    "Google Play has your purchase, but our server hasn't confirmed it yet. Tap \"Bring my plan back\" in a minute." to
        "لدى Google Play عملية شرائك، لكن خادمنا لم يؤكدها بعد. انقر «استعد خطتي» بعد دقيقة.",
    "You've used all of this month's tasks. Until they start over, your own free key from Google keeps me going, and I'll help you get it." to
        "انتهت مهام هذا الشهر. إلى أن تبدأ من جديد أواصل بمفتاحك المجاني من Google، وسأساعدك في الحصول عليه.",
    "Your key reached its usage limit. Try again after it resets, or keep going now on our AI with Pro (Settings > Plan)." to
        "وصل مفتاحك إلى حد الاستخدام. حاول مرة أخرى بعد أن يتجدد، أو واصل الآن على ذكائنا الاصطناعي مع برو (الإعدادات > الخطة).",
    "Plus runs on your own free Gemini key, and I'll help you get it." to
        "بلس يعمل بمفتاح Gemini المجاني الخاص بك، وسأساعدك في الحصول عليه.",
)
