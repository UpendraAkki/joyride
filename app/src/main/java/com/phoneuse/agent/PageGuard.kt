package com.phoneuse.agent

import com.phoneuse.BuildConfig
import com.phoneuse.model.InputItem
import com.phoneuse.screen.CompressedScreen

/**
 * A tap or a link that lands somewhere the task never asked for (an ad, a sponsored shop, an unrelated site or app)
 * or on a scam or spam page: nothing there is touched, and the phone goes back at once. The free decision model
 * judges the new page, and only when the page changed (another site in the browser, or another app), so ordinary
 * steps cost nothing. Unsure, the page stands.
 */
internal object PageGuard {
    const val NAME = "page"
    const val ON_TASK = "on_task"
    const val OFF_TASK = "off_task"
    const val SCAM = "scam"
    /** Going back from a page the task needed would undo work: only a clear verdict counts. */
    const val CONFIDENCE = 0.75

    /** The steps that can land on a page by themselves: a tap on a link or an ad, a link opened. */
    val TOOLS = setOf("tap", "open_uri", "batch")

    /** Touching a page found off the task or unsafe is refused while the phone is still on it. */
    val TOUCH_TOOLS = setOf("tap", "long_press", "type_text", "swipe", "touch_path", "batch")

    /**
     * Steps that touch or move the phone: before one runs, a page the last tap opened a moment late (a browser handing
     * a link to a shop's app after the tap's own read) is judged first. After one, what comes up is its own doing.
     */
    val MOVES = TOUCH_TOOLS + setOf("scroll", "press_key", "open_app", "open_uri")

    /**
     * The tap's page and the words of the element it tapped ("com.android.chrome|blog.com" to "Continue reading"), so
     * a tap found to open a page off the task is not made again: on the phone the bot tapped the same link five times
     * although told not to. Null for a tap by position or on an element with no words.
     */
    fun tapKey(call: InputItem.FunctionCall, screen: CompressedScreen?): Pair<String, String>? {
        if (call.name != "tap" && call.name != "long_press") return null
        val s = screen ?: return null
        val where = page(s) ?: return null
        val index = Regex("\"index\"\\s*:\\s*(\\d+)").find(call.argumentsJson)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val label = (s.fullLabels[index] ?: s.labels[index])?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return where to label
    }

    /** Refused at once: this element opened a page off the task or unsafe before. */
    fun tappedBefore(where: String): String =
        "ERROR: this element opened $where before, which is off the task or unsafe, so it is not tapped again. " +
            "Pick something else the task needs, or tell the user what the page offers."

    /**
     * Screens a step opens on purpose, never judged: system dialogs (a permission, an installer), Settings (opened to
     * grant something), Google's sign-in and account pickers, and our own app.
     */
    private val SYSTEM = setOf(
        "android", "com.android.systemui", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.packageinstaller", "com.google.android.packageinstaller", BuildConfig.APPLICATION_ID,
        "com.android.settings", "com.google.android.gms",
    )

    /** How a step that did not run starts its result (as AgentLoop reads it). */
    private val NOT_DONE = listOf("ERROR", "CANCELLED", "NOT RUN", "STOPPED")

    /** The home screen: a tap that closed the app lands there, and back cannot leave it. */
    private fun launcher(pkg: String) = "launcher" in pkg || pkg == "com.miui.home"

    /** A phone call's screen (an incoming call can come up at any moment): never the bot's to leave. */
    private fun inCall(pkg: String) = "incallui" in pkg || pkg.endsWith(".dialer") || pkg == "com.android.server.telecom"

    /** The step ran: not refused, stale, interrupted or failed; for a batch, its first action ran. */
    fun ran(call: InputItem.FunctionCall, output: String): Boolean {
        if (NOT_DONE.any { output.startsWith(it) }) return false
        if (call.name != "batch") return true
        val first = output.lineSequence().firstOrNull().orEmpty()
        return first.startsWith("1. ") && first.substringAfter(": ").startsWith("OK")
    }

    /** The model said the user asked for exactly this step. */
    fun userAuthorized(call: InputItem.FunctionCall): Boolean =
        Regex("\"user_authorized\"\\s*:\\s*true").containsMatchIn(call.argumentsJson)
    private val URL_IDS = listOf("url_bar", "location_bar", "omnibox", "url_field", "address_bar", "mozac_browser_toolbar_url_view")

    enum class Verdict(val note: String) {
        OFF("is not part of the task (an ad, a sponsored page, or a site or app the request has nothing to do with)"),
        SCAM("looks like a scam or spam page"),
    }

    /** Where the screen is: its app, and the site when a browser's address bar shows one. */
    fun page(screen: CompressedScreen?): String? {
        val s = screen ?: return null
        val pkg = s.packageName ?: return null
        val host = address(s)?.let(::host)
        return if (host != null) "$pkg|$host" else pkg
    }

    /** The browser address bar's text, if the screen has one. */
    fun address(screen: CompressedScreen): String? =
        screen.elements.values.firstOrNull { n -> n.viewId?.let { id -> URL_IDS.any { it in id } } == true }
            ?.let { it.text ?: it.contentDescription }?.trim()?.takeIf { it.isNotEmpty() }

    /** "jiomart.com" from "https://www.jiomart.com/collection?x=1"; null for a search typed in the bar. */
    fun host(url: String): String? {
        val t = url.trim().lowercase().removePrefix("https://").removePrefix("http://")
            .substringBefore('/').substringBefore('?').substringBefore('#').removePrefix("www.").removePrefix("m.")
        return t.takeIf { it.contains('.') && t.none { c -> c.isWhitespace() } }
    }

    /**
     * True when [after] is another site or app than [before]: a different app (not a system screen), or in the same
     * browser a different site (both addresses known).
     */
    fun landed(before: CompressedScreen?, after: CompressedScreen?): Boolean {
        val b = before ?: return false
        val a = after ?: return false
        val pkg = a.packageName ?: return false
        if (pkg in SYSTEM || launcher(pkg) || inCall(pkg) || a.captureBlocked) return false
        if (pkg != b.packageName) return b.packageName != null
        val was = address(b)?.let(::host) ?: return false
        val now = address(a)?.let(::host) ?: return false
        return was != now
    }

    val questions: Map<String, PilotQuestion> = mapOf(
        NAME to PilotQuestion(
            "The assistant just tapped something or opened a link, and this page opened. Is it a page the user's " +
                "request calls for?",
            linkedMapOf(
                ON_TASK to "Yes: part of the task or a normal step toward it (a result, a page or an app it needs)",
                OFF_TASK to "No: an ad, a sponsored shop or offer, or a site or app the request has nothing to do with",
                SCAM to "A scam or spam page: fake prizes, phishing or sign-in traps, fake virus warnings, pushy pop-ups",
            ),
        ),
    )

    fun input(task: String, trail: List<String>, screen: CompressedScreen): String = buildString {
        append("An assistant is operating an Android phone for its user.\n\n")
        append("The user's request:\n").append(task.take(1500)).append("\n\n")
        if (trail.isNotEmpty()) {
            append("Its last actions, oldest first:\n")
            trail.takeLast(6).forEach { append("- ").append(it.take(160)).append('\n') }
            append('\n')
        }
        append("The page that opened (app ").append(screen.packageName ?: "unknown")
        address(screen)?.let { append(", address ").append(it.take(200)) }
        append("):\n").append(screen.text.take(6_000))
    }

    /** The verdict when the decision model is sure the page is off the task or unsafe; null to let it stand. */
    fun verdict(reply: PilotReply?): Verdict? {
        val a = reply?.answers?.get(NAME) ?: return null
        if (a.confidence < CONFIDENCE) return null
        return when (a.choice) {
            OFF_TASK -> Verdict.OFF
            SCAM -> Verdict.SCAM
            else -> null
        }
    }

    /**
     * What the model is told in place of the step's result. [late]: the page came up after the last step's own read,
     * and this step (which would have touched it) did not run.
     */
    fun note(verdict: Verdict, screen: CompressedScreen, late: Boolean = false): String {
        val where = address(screen)?.let(::host) ?: screen.packageName ?: "the page"
        val opened = if (late) "Your last step opened $where a moment later" else "That step opened $where"
        val untouched = if (late) "This step did not run, nothing there was touched" else "Nothing there was touched"
        return "$opened, which ${verdict.note}. $untouched and the phone went back. Do not open it again: pick what " +
            "the task needs instead."
    }

    /** Refused at once: the phone is still on a page found off the task or unsafe. */
    const val REFUSED = "ERROR: this page is off the task or unsafe, so nothing on it is touched. Go back, or open the right app or link."
}
