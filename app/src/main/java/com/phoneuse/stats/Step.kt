package com.phoneuse.stats

import com.phoneuse.app.AuthMode
import com.phoneuse.app.Source
import com.phoneuse.model.ModelException
import com.phoneuse.risk.RiskCategory

/**
 * Every step the app counts, under the name it has in Google Analytics. A step goes out alone or with a few [Fact]s: a
 * word from the lists below, or a whole number. What someone says, writes or sees, the name of an app or a text from
 * the screen can't get into one, because nothing here takes a text.
 */
enum class Step {
    // The first run, page by page, and leaving it (VIA: how).
    SETUP_HELLO, SETUP_CONTROL, SETUP_TASK, SETUP_TASK_SKIPPED, SETUP_KEY, SETUP_ALL_SET, SETUP_LEFT,

    // Turning control on: asked, agreed and sent to Android's settings, sent there again, looked for help, on, not now.
    CONTROL_ASKED, CONTROL_AGREED, CONTROL_REOPENED, CONTROL_HELP, CONTROL_ON, CONTROL_LATER,

    // The person's own free key.
    KEY_OFFERED, KEY_GUIDE_STARTED, KEY_STUDIO_OPENED, KEY_PASTED, KEY_SAVED, KEY_FAILED, KEY_OWN, KEY_LATER,

    // Tasks, and what the app stopped to ask during one.
    TASK_STARTED, TASK_DONE, TASK_FAILED, TASK_STOPPED, FIRST_TASK_DONE,
    APPROVAL_SHOWN, APPROVAL_YES, APPROVAL_NO, QUESTION_ASKED, HANDED_OVER,

    // Ways in.
    LIVE_STARTED, MIC_ALLOWED, MIC_REFUSED, ASSISTANT_OPENED, POINT_STARTED, WIDGET_USED,
    NOTIFICATIONS_ALLOWED, NOTIFICATIONS_REFUSED,

    // What keeps people: a task shown to the bot, routines, sharing.
    SHORTCUT_SHOWN, KEEP_ROUTINE, SHORTCUT_SAVED, SHORTCUT_REPEATED, ROUTINE_SAVED, TASK_SHARED, TASK_LINK_OPENED,

    // The plans, from seeing them to having one.
    FREE_TASKS_USED_UP, PLANS_SHOWN, PLAN_PICKED, BEGIN_CHECKOUT, CHECKOUT_BACK, PLAN_STARTED, RESTORE_TAPPED, PLANS_CLOSED,

    /** The app stopped by accident the last time. */
    APP_STOPPED,
    ;

    internal val event: String = name.lowercase()
}

/** The app's screens, for how long people are where. */
enum class Place {
    SETUP, HOME, CHAT, SETTINGS, YOUR_AI, MORE_SETTINGS, PERMISSIONS, PRIVACY, LICENSES,
    USAGE, MEMORY, CONNECTORS, DIGEST, ROUTINES, NUDGES, STORAGE, PLANS,
}

/** How something came about. */
enum class Via {
    SETUP, SHEET, HOME, VOICE, ASSISTANT, CARD, ROUTINE, APP,
    // Leaving the first run.
    TALK, LOOK, LATER, OTHER_AI,
    // Where a key came from.
    GUIDE, COPIED, TYPED,
    // Where a plan is paid.
    PLAY, WEB;

    companion object {
        fun of(source: Source, spoken: Boolean): Via = when (source) {
            Source.APP -> if (spoken) VOICE else APP
            Source.ASSIST -> ASSISTANT
            Source.CARD -> CARD
            Source.ROUTINE -> ROUTINE
        }
    }
}

/** Whose AI does the work. */
enum class Ai {
    NONE, OURS, GEMINI, CHATGPT, OPENAI, CLAUDE, GROK, OTHER;

    companion object {
        fun of(mode: AuthMode, ours: Boolean): Ai = when (mode) {
            AuthMode.CHATGPT -> CHATGPT
            AuthMode.API_KEY -> OPENAI
            AuthMode.CLAUDE -> CLAUDE
            AuthMode.GROK -> GROK
            AuthMode.GEMINI -> GEMINI
            AuthMode.COMPATIBLE -> if (ours) OURS else OTHER
        }
    }
}

/** Which task it was: one the app suggests, fetching a key, or the person's own (then nothing more is known). */
enum class Task { OWN, KEY, SLOW_PHONE, CAFE, RAIN, CATCH_UP, WEEKEND, RIDE_HOME, BATTERY, ALERTS }

/** The plan someone has or picks. */
enum class Plan {
    NONE, FREE, PLUS_MONTHLY, PLUS_YEARLY, OWN_IT, PRO_MONTHLY, PRO_YEARLY, PLUS, PRO, PACK;

    companion object {
        /** The plan our server names; it doesn't say monthly or yearly. */
        fun of(server: String?): Plan = when (server) {
            "trial" -> FREE
            "plus", "byok" -> PLUS
            "pro" -> PRO
            else -> NONE
        }
    }
}

/** Why a task or a key didn't work out, what an approval was about, or what opened the plans. */
enum class Why {
    NO_AI, FREE_USED_UP, DAY_USED_UP, PLAN_USED_UP, TOO_LONG, OFFLINE, CONTROL_OFF, AI_REFUSED, OTHER,
    MONEY, SECURITY, DELETE, SEND, CHANGE,
    USED_UP, SHORTCUTS, ROUTINES, SETTINGS,
    NO_KEY, KEY_REFUSED, NOT_FINISHED, NOT_STARTED;

    companion object {
        fun of(about: RiskCategory): Why = when (about) {
            RiskCategory.MONEY -> MONEY
            RiskCategory.SECURITY -> SECURITY
            RiskCategory.DELETE -> DELETE
            RiskCategory.SEND -> SEND
            RiskCategory.CHANGE -> CHANGE
        }

        /** From a failed run's error [code], which an AI service may have written: only known ones keep a name. */
        fun of(code: String?, online: Boolean): Why = when (code) {
            ModelException.HOSTED_TRIAL_OVER -> FREE_USED_UP
            ModelException.HOSTED_LIMIT, ModelException.PLAN_USAGE_LIMIT -> PLAN_USED_UP
            ModelException.QUOTA -> DAY_USED_UP
            ModelException.HOSTED_TASK_TOO_LONG -> TOO_LONG
            ModelException.HOSTED_BYOK, ModelException.HOSTED_SETUP_LIMIT -> NO_AI
            null -> if (online) OTHER else OFFLINE
            else -> AI_REFUSED
        }
    }
}

/** What goes with a [Step]: a word from one of the lists above, or a whole number. */
class Fact private constructor(internal val key: String, internal val value: Any) {
    private constructor(key: String, word: Enum<*>) : this(key, word.name.lowercase())

    companion object {
        fun via(v: Via) = Fact("via", v)
        fun ai(v: Ai) = Fact("ai", v)
        fun task(v: Task) = Fact("task", v)
        fun plan(v: Plan) = Fact("plan", v)
        fun why(v: Why) = Fact("why", v)
        /** Whether the task worked in other apps, or only answered. */
        fun hands(used: Boolean) = Fact("hands", if (used) "yes" else "no")
        fun seconds(n: Int) = Fact("seconds", n.toLong())
        fun steps(n: Int) = Fact("steps", n.toLong())
    }
}

/** What is known about an install as a whole, to compare groups of people. */
internal enum class Trait { STORE, MY_AI, MY_PLAN, HAS_CONTROL }
