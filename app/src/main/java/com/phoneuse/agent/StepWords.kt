package com.phoneuse.agent

import com.phoneuse.i18n.tr
import com.phoneuse.model.InputItem
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * What a person reads while the bot works: the step in plain words, as someone beside them would say it ("Opening
 * Settings", "Tapping “Display”"). Never a package name, an element number or a tool's name. The model's own notes
 * (the journal, the tips) keep their short form, see AgentLoop.describe.
 */
internal object StepWords {
    private const val MAX_LABEL = 40

    /** The words for [call] on [screen]; [plain] is the short form, for the tools this has no better words for. */
    fun of(call: InputItem.FunctionCall, screen: CompressedScreen?, plain: String): String {
        val args = try {
            Json.parseToJsonElement(call.argumentsJson) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return plain
        return of(call.name, args, screen) ?: plain
    }

    private fun of(tool: String, args: JsonObject, screen: CompressedScreen?): String? = when (tool) {
        "open_app" -> app(args)?.let { tr("Opening $it", "앱 열기: $it") }
        "tap" -> label(args, screen)?.let { tr("Tapping “$it”", "탭: $it") } ?: tr("Tapping the screen", "탭")
        "long_press" -> label(args, screen)?.let { tr("Holding “$it”", "길게 누르기: $it") } ?: tr("Holding a spot", "길게 누르기")
        // The field, not the text: this line also goes to the notification, which a locked phone may show.
        "type_text" -> field(args, screen)?.let { tr("Typing in “$it”", "입력: $it") } ?: tr("Typing", "입력")
        "scroll" -> when (args.text("direction")) {
            "up" -> tr("Scrolling up", "위로 스크롤")
            "down" -> tr("Scrolling down", "아래로 스크롤")
            else -> tr("Scrolling", "스크롤")
        }
        "swipe", "two_finger_swipe" -> tr("Swiping", "스와이프")
        "touch_path" -> if (args.text("hold") == "true") tr("Dragging", "끌어서 옮기기") else tr("Moving a finger", "손가락 움직이기")
        "pinch" -> if (args.text("zoom") == "out") tr("Zooming out", "축소") else tr("Zooming in", "확대")
        "press_key" -> when (args.text("key")) {
            "back" -> tr("Going back", "뒤로 가기")
            "home" -> tr("Going to the home screen", "홈 화면으로 가기")
            "recents" -> tr("Opening recent apps", "최근 앱 열기")
            "notifications" -> tr("Opening notifications", "알림 열기")
            "quick_settings" -> tr("Opening quick settings", "빠른 설정 열기")
            else -> null
        }
        "wait" -> tr("Waiting for the screen", "화면 기다리는 중")
        "get_screen", "screenshot" -> tr("Looking at the screen", "화면 보는 중")
        "list_apps" -> tr("Looking for the app", "앱 찾는 중")
        "ask_user" -> tr("Asking you", "질문")
        "hand_to_user" -> tr("Over to you", "사용자에게 넘김")
        "batch" -> batch(args, screen)
        else -> null
    }

    /** The phone's own name for the app, else the name the model gave with it, else the package's telling word. */
    private fun app(args: JsonObject): String? {
        val pkg = args.text("package")
        val name = args.text("name")
        return pkg?.let(AppNames::known) ?: (name ?: pkg)?.let(AppNames::of)
    }

    /** "Tapping “Search”, then 2 more steps". */
    private fun batch(args: JsonObject, screen: CompressedScreen?): String? {
        val steps = (args["actions"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val first = steps.firstOrNull() ?: return null
        val tool = first.text("tool") ?: return null
        val words = of(tool, first["args"] as? JsonObject ?: JsonObject(emptyMap()), screen) ?: return null
        return when (val more = steps.size - 1) {
            0 -> words
            1 -> tr("$words, then 1 more step", "$words 외 1단계")
            else -> tr("$words, then $more more steps", "$words 외 ${more}단계")
        }
    }

    /** What the step points at, as the screen names it: the element, a batch step's label, or what is under the point. */
    private fun label(args: JsonObject, screen: CompressedScreen?): String? {
        val index = args.number("index")
        return short(
            when {
                index != null -> screen?.labels?.get(index)
                args.text("target") != null -> args.text("target")
                else -> under(args.number("x"), args.number("y"), screen)
            },
        )
    }

    /** What the box is called. Its label on the screen is what stands in it once something does, so that is not used. */
    private fun field(args: JsonObject, screen: CompressedScreen?): String? {
        val node = args.number("index")?.let { screen?.elements?.get(it) }
        return short(node?.hint?.takeIf { it.isNotBlank() } ?: node?.contentDescription)
    }

    private fun short(name: String?): String? {
        val line = name?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() } ?: return null
        return if (line.codePointCount(0, line.length) <= MAX_LABEL) line
        else line.substring(0, line.offsetByCodePoints(0, MAX_LABEL - 1)).trimEnd() + "…"
    }

    /** The smallest named thing under a point; something as big as the page is no name for the spot. */
    private fun under(x: Int?, y: Int?, screen: CompressedScreen?): String? {
        if (x == null || y == null || screen == null) return null
        val page = screen.displayWidth.toLong() * screen.displayHeight
        val hit = screen.elements.entries
            .filter { (i, n) ->
                val b = n.bounds
                x >= b.left && x < b.right && y >= b.top && y < b.bottom && !screen.labels[i].isNullOrBlank()
            }
            .minByOrNull { area(it.value.bounds) } ?: return null
        return screen.labels[hit.key]?.takeIf { area(hit.value.bounds) * 4 < page }
    }

    private fun area(b: Bounds): Long = (b.right - b.left).toLong() * (b.bottom - b.top)

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.number(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
}
