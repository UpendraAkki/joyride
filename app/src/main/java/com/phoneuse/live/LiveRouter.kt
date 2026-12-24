package com.phoneuse.live

/**
 * What a sentence heard in Live mode means. Pure, so it is testable. Only a whole phrase counts as a command:
 * "stop" stops the run, but "stop the music" is an instruction like any other. Someone who needs it to stop says so
 * in the first words that come, in their own language, so many ways of saying it count.
 */
object LiveRouter {
    sealed interface Heard {
        /** Stop the running task. */
        data object Stop : Heard

        /** Hold still for a moment ("wait", "no"): the task isn't over. */
        data object Wait : Heard

        /** Go on after a [Wait]. */
        data object GoOn : Heard

        /** Turn Live mode off. */
        data object Off : Heard

        /** A task, an instruction for the running task, or an answer to its question. */
        data class Say(val text: String) : Heard
    }

    /** Written the way [key] writes what was heard. */
    private fun phrases(all: String): Set<String> = all.split('|').map(::key).filter { it.isNotEmpty() }.toSet()

    /** In English, "stop" with any of the words people put around it: "no, stop it right now", "please stop that". */
    private val STOPS = phrases("stop|stopp|halt|cancel|abort|enough")
    private val AROUND_STOP = phrases(
        "please|now|no|nope|it|that|this|just|ok|okay|oh|hey|wait|right|there|here|everything|all|immediately|i|said|the|task|bot|" +
            "you|can|what|you're|youre|are|doing|already|at|once|and|that's|thats",
    )
    private val STOP = phrases(
        "pause|" +
            "멈춰|멈춰 줘|멈춰줘|멈추세요|멈춰 주세요|그만|그만해|그만 해|그만해 줘|그만둬|중지|중지해|중단|중단해|정지|스톱|스탑|취소|취소해|취소해 줘|하지 마|하지마|" +
            "توقف|توقفي|توقف الآن|قف|أوقف|أوقفه|أوقف هذا|كفى|خلاص|إلغاء|الغاء|ألغ|ألغه|" +
            "रुको|रुक जाओ|रुकिए|रुकें|बंद करो|बस करो|मत करो|रद्द करो|ruko|ruk jao|bas karo|band karo|mat karo|" +
            "ఆపు|ఆపండి|ఆగు|ఆగండి|వద్దు|aapu|aagu|vaddu|" +
            "para|parar|detente|basta|cancela|cancelar|no sigas|pare|arrête|arrêtez|arrete|annule|annuler|" +
            "halt|stopp|aufhören|hör auf|abbrechen|fermati|ferma|annulla|止めて|止まって|やめて|ストップ|中止|キャンセル|" +
            "停|停止|停下|停下来|取消|别动|стоп|остановись|хватит|отмена|berhenti|batal|dur|yeter|iptal",
    )
    private val WAIT = phrases(
        "wait|wait wait|wait a moment|wait a minute|wait a second|wait a sec|hold on|hang on|one moment|one second|one sec|just a moment|just a second|" +
            "no|no no|no no no|no wait|wait no|not that|no not that|not that one|no not that one|don't|dont|no don't|" +
            "잠깐|잠깐만|잠깐만요|잠시만|잠시만요|기다려|기다려 줘|기다려 봐|아니|아니야|아니 그거 말고|انتظر|انتظري|لحظة|لا|ठहरो|एक मिनट|नहीं|espera|un momento|attends|warte|moment|aspetta|non|nein|待って|違う|等等|等一下|不对|подожди|нет",
    )
    private val GO_ON = phrases(
        "carry on|go on|continue|keep going|go ahead|resume|ok go on|okay go on|ok continue|okay continue|you can go on|you can continue|please continue|" +
            "계속|계속해|계속 해|계속해 줘|계속해줘|계속하세요|تابع|استمر|أكمل|जारी रखो|आगे बढ़ो|continúa|sigue|weiter|mach weiter|continua|続けて|继续|продолжай",
    )
    // "shop listening" is how the recognizer has heard "stop listening" on a real phone.
    private val OFF = phrases("stop listening|shop listening|stop listing|stop the listening|live off|turn off live|turn live off|goodbye|that's all|thats all|그만 들어|듣지 마")

    private val YES = phrases("yes|yeah|yep|go|go ahead|start|do it|yes do it|ok|okay|sure|yes please|start it")
    private val NO = phrases("no|nope|never mind|nevermind|not that|no thanks|forget it")

    /** A yes to a message on the screen. Fewer words than [YES]: "ok" or "go" may be said to someone else in the room. */
    private val SEND_IT = phrases(
        "yes|yes please|yes send it|yes send|send it|send|send it now|send that|yes go ahead|go ahead|go ahead and send it|ok send it|okay send it|please send it|" +
            "네|네 보내|네 보내 줘|네 보내주세요|응|응 보내|응 보내 줘|보내|보내 줘|보내줘|보내세요|نعم|نعم أرسل|نعم أرسلها|أرسل|أرسلها|हाँ|हां|हाँ भेजो|भेजो|भेज दो|sí|envíalo|oui|envoie|ja|senden|はい|送って|是|发送",
    )
    private val NOT_SENT = phrases(
        "no|nope|no no|don't|dont|don't send it|dont send it|no don't send it|do not send it|not now|no thanks|never mind|nevermind|forget it|" +
            "아니|아니요|보내지 마|안 보낼래|나중에|لا|لا ترسل|لا ترسلها|नहीं|मत भेजो|non|nein|いいえ|不|不要",
    )

    private fun key(spoken: String): String =
        spoken.trim().lowercase().replace('’', '\'').filter { it.isLetterOrDigit() || it == ' ' || it == '\'' }.trim().replace(Regex("\\s+"), " ")

    private fun isStop(key: String): Boolean {
        if (key in STOP) return true
        val words = key.split(' ')
        return words.size <= MAX_STOP_WORDS && words.any { it in STOPS } && words.all { it in STOPS || it in AROUND_STOP }
    }

    /** The answer to "Start this?": true, false, or null when [spoken] is something else. */
    fun yesNo(spoken: String): Boolean? = key(spoken).let {
        when {
            it in YES -> true
            it in NO || isStop(it) -> false
            else -> null
        }
    }

    /**
     * The answer to a message shown on the screen with its recipient: true to send it, false not to, null when
     * [spoken] is something else. Never used for anything but sending: money and security wait for a tap.
     */
    fun sendIt(spoken: String): Boolean? = key(spoken).let {
        when {
            it in NOT_SENT || isStop(it) -> false
            it in SEND_IT -> true
            else -> null
        }
    }

    /** How someone begins who wants the message on the screen to be different: "no, to Anna", "add that I'm late". */
    private val CORRECTIONS = phrases(
        "no|not|change|make|send|add|say|tell|write|remove|replace|use|actually|wait|correct|fix|아니|아니요|바꿔|고쳐|빼|추가해|لا|غير|أضف|احذف",
    )

    /** Whether [spoken], heard while an approval waits, is about it, rather than talk in the room. */
    fun corrects(spoken: String): Boolean =
        key(spoken).split(' ').let { words -> words.size >= MIN_WORDS && (words.first() in CORRECTIONS || "instead" in words) }

    /**
     * Whether someone who began with [partial] wants the task to hold still while they finish: it starts with a stop,
     * a "wait" or a "no" ("no, the other one"). Waiting for the end of the sentence would be a step too late.
     */
    fun holdsBack(partial: String): Boolean {
        val key = key(partial)
        val first = key.substringBefore(' ')
        return first in STOPS || first in STOP || first in WAIT || key.startsWith("hold on") || key.startsWith("hang on")
    }

    /**
     * Whether [spoken] is worth acting on: the recognizer was reasonably sure ([confidence], when it says), and
     * it is more than a stray word. Background talk and half-heard words fail one of the two.
     */
    fun clear(spoken: String, confidence: Float?): Boolean {
        if (confidence != null && confidence > 0f && confidence < MIN_CONFIDENCE) return false
        return key(spoken).split(' ').count { it.isNotEmpty() } >= MIN_WORDS
    }

    const val MIN_CONFIDENCE = 0.55f
    const val MIN_WORDS = 2

    /** Longer than this it is a sentence, not a shout. */
    private const val MAX_STOP_WORDS = 7

    fun route(spoken: String): Heard? {
        val text = spoken.trim()
        if (text.isEmpty()) return null
        val key = key(text)
        return when {
            key in OFF -> Heard.Off
            isStop(key) -> Heard.Stop
            key in WAIT -> Heard.Wait
            key in GO_ON -> Heard.GoOn
            else -> Heard.Say(text)
        }
    }

    /** The part of an answer worth saying out loud: its first sentences, not a whole table. */
    fun spokenAnswer(answer: String, max: Int = 260): String {
        val first = answer.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("|") && !it.startsWith("#") }
            .joinToString(" ").trim()
        if (first.length <= max) return first
        val cut = first.take(max)
        val end = cut.lastIndexOfAny(charArrayOf('.', '!', '?'))
        return if (end > max / 3) cut.take(end + 1) else "$cut…"
    }
}
