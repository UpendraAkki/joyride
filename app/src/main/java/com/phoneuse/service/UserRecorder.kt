package com.phoneuse.service

import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * "Show me once": records what the person does on the phone as a route the agent can replay (the same `batch` steps
 * as [com.phoneuse.agent.RouteRecorder]). Taps and long presses are kept by the label of what was touched, typing by
 * the field's hint and the final text, scrolls by direction, and the app it started in. Passwords, card and ID
 * numbers, PINs and one-time codes are never kept: the route stops there and the replay hands that part back to the
 * person.
 */
object UserRecorder {
    data class Step(val tool: String, val args: JsonObject, val line: String)

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording
    private val _steps = MutableStateFlow<List<Step>>(emptyList())
    val steps: StateFlow<List<Step>> = _steps

    private var lastPackage: String? = null
    private var lastScrollAt = 0L
    private var secretSeen = false
    /** Fields seen holding a secret this recording: they stay secret, even if the text is cut back afterwards. */
    private val secretFields = HashSet<String>()
    /** The home screen and its feed: what the person does there (swipes, opening folders) is not part of the task. */
    private var home: Set<String> = emptySet()
    /** The phone's keyboards: their window coming up is not an app being opened, and their keys are not taps. */
    private var keyboards: Set<String> = emptySet()
    private var labels: (String) -> String = { it }

    fun start(context: android.content.Context) {
        val pm = context.packageManager
        home = pm.queryIntentActivities(
            android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0,
        ).map { it.activityInfo.packageName }.toSet() + HOME_FEEDS
        keyboards = keyboardPackages(context)
        labels = { pkg -> runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
        _steps.value = emptyList()
        lastPackage = null
        secretSeen = false
        secretFields.clear()
        _recording.value = true
    }

    /** The installed keyboards and the current one (the setting names it even where the list is filtered). */
    private fun keyboardPackages(context: android.content.Context): Set<String> {
        val listed = runCatching {
            context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.inputMethodList
                ?.map { it.packageName }
        }.getOrNull().orEmpty()
        val current = runCatching {
            android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')
        }.getOrNull()
        return (listed + listOfNotNull(current)).toSet()
    }

    /** The app's name as the person sees it ("Clock"), for the step list and the shortcut's name. */
    fun appLabel(pkg: String): String = labels(pkg)

    /** Stops and returns the steps; null when nothing useful was done. */
    fun stop(): List<Step>? {
        _recording.value = false
        val s = _steps.value
        return s.takeIf { it.count { st -> st.tool != "open_app" } >= 1 }
    }

    /** Whether a password field was touched or another secret (a card number, a code) typed: the replay hands that part to the person. */
    val sawSecret: Boolean get() = secretSeen

    fun onEvent(e: AccessibilityEvent, ownPackage: String) {
        if (!_recording.value) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == ownPackage || pkg in IGNORED) return
        // The keyboard opening would be recorded as opening an app, which the replay cannot do.
        if (isKeyboard(pkg, e.className?.toString(), keyboards)) return
        // On the home screen: nothing counts, and the next app opened starts fresh.
        if (pkg in home || pkg.contains("launcher")) {
            if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) lastPackage = null
            return
        }
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> if (pkg != lastPackage) {
                lastPackage = pkg
                add("open_app", obj("package" to pkg), "Open ${labels(pkg)}")
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                val node = e.source
                val label = labelOf(node, e) ?: return
                if (node?.isPassword == true) { secretSeen = true; return }
                if (lastPackage == null) {
                    lastPackage = pkg
                    add("open_app", obj("package" to pkg), "Open ${labels(pkg)}")
                }
                val tool = if (e.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) "long_press" else "tap"
                add(tool, obj("target" to label), (if (tool == "tap") "Tap “$label”" else "Long-press “$label”"))
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                val node = e.source
                if (e.isPassword || node?.isPassword == true) { secretSeen = true; return }
                val field = node?.hintText?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: node?.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?: return
                val text = e.text?.joinToString("")?.trim().orEmpty()
                // A card or ID number, a PIN or a one-time code is never kept, like a password: the replay hands that
                // part to the person. Typing arrives letter by letter, so the field's shorter text kept so far goes too.
                val name = listOfNotNull(node?.hintText, node?.contentDescription, node?.viewIdResourceName).joinToString(" ")
                // The field's name alone is enough (a card number field holding only part of the number so far).
                if (field in secretFields || com.phoneuse.agent.ToolExecutor.isSecretFieldName(name) || isSecretTyping(name, text)) {
                    secretFields += field
                    secretSeen = true
                    _steps.value = _steps.value.filterNot { it.tool == "type_text" && (it.args["target"] as? JsonPrimitive)?.content == field }
                    return
                }
                // Typing arrives letter by letter: keep one step per field with its latest text.
                val prev = _steps.value.lastOrNull()
                val step = Step("type_text", obj("target" to field, "text" to text), "Type “$text” in $field")
                _steps.value = if (prev?.tool == "type_text" && (prev.args["target"] as? JsonPrimitive)?.content == field) {
                    _steps.value.dropLast(1) + step
                } else {
                    _steps.value + step
                }
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val dy = e.scrollDeltaY
                val dx = e.scrollDeltaX
                if (dy == 0 && dx == 0) return
                val now = System.currentTimeMillis()
                val dir = when {
                    kotlin.math.abs(dy) >= kotlin.math.abs(dx) -> if (dy > 0) "down" else "up"
                    else -> if (dx > 0) "right" else "left"
                }
                // One fling sends many scroll events: count it once.
                val prev = _steps.value.lastOrNull()
                if (prev?.tool == "scroll" && (prev.args["direction"] as? JsonPrimitive)?.content == dir && now - lastScrollAt < SCROLL_MERGE_MS) {
                    lastScrollAt = now
                    return
                }
                lastScrollAt = now
                add("scroll", obj("direction" to dir), "Scroll $dir")
            }
        }
    }

    /** The steps as a route: a JSON array of batch steps and a one-line outline. */
    fun route(all: List<Step>): Pair<JsonArray, String> {
        // An app opened and left at once is not part of the task.
        val steps = all.filterIndexed { i, st -> st.tool != "open_app" || all.getOrNull(i + 1)?.let { it.tool != "open_app" } ?: false }
        return JsonArray(steps.map { buildJsonObject { put("tool", JsonPrimitive(it.tool)); put("args", it.args) } }) to
            steps.joinToString(" → ") { it.line }.take(300)
    }

    private fun add(tool: String, args: JsonObject, line: String) {
        if (_steps.value.size >= MAX_STEPS) return
        _steps.value = _steps.value + Step(tool, args, line)
    }

    private fun obj(vararg pairs: Pair<String, String>) = JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) })

    /**
     * Whether an event comes from a keyboard: one of the phone's [keyboards], or the window every keyboard shows its
     * keys in.
     */
    internal fun isKeyboard(pkg: String, className: String?, keyboards: Set<String>): Boolean =
        pkg in keyboards || className == SOFT_INPUT_WINDOW

    /**
     * Whether [text] typed into the field named [name] (hint, description, view id) is a secret: a card or ID
     * number, or a PIN or one-time code given as such. The same check that keeps secrets out of memory.
     */
    internal fun isSecretTyping(name: String, text: String): Boolean =
        text.isNotEmpty() && com.phoneuse.memory.MemorySecrets.refusal("$name: $text") != null

    /** What the person touched, by its words: its text, its description, or the first child that has words. */
    private fun labelOf(node: AccessibilityNodeInfo?, e: AccessibilityEvent): String? {
        fun clean(s: CharSequence?) = s?.toString()?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() && it.length <= 60 }
        // A field is named by its hint, never by what was typed in it (a card number, a code).
        if (node?.isEditable == true) return clean(node.hintText) ?: clean(node.contentDescription)
        clean(node?.text)?.let { return it }
        clean(node?.contentDescription)?.let { return it }
        e.text?.joinToString(" ")?.let(::clean)?.let { return it }
        if (node != null) {
            for (i in 0 until minOf(node.childCount, 6)) {
                val child = node.getChild(i) ?: continue
                (clean(child.text) ?: clean(child.contentDescription))?.let { return it }
            }
        }
        return null
    }

    private const val MAX_STEPS = 40
    private const val SCROLL_MERGE_MS = 1_200L
    private val IGNORED = setOf("com.android.systemui")
    /** The window class of every keyboard's keys (InputMethodService's window). */
    private const val SOFT_INPUT_WINDOW = "android.inputmethodservice.SoftInputWindow"
    /** Feeds that sit on the home screen (swipe right), not apps the person opened. */
    private val HOME_FEEDS = setOf("com.google.android.googlequicksearchbox")
}
