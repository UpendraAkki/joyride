package com.phoneuse.agent

import com.phoneuse.i18n.tr
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.UiNode

/**
 * A message just before it goes out: who gets it and every word of it. In an app on the screen both are read off the
 * screen and never taken from the model, since what people check here is whether it has the right chat open. The card
 * shows once for a message, however many steps sending it takes (see ToolExecutor.approvedSend).
 */
internal data class SendCard(
    /** The name on top of the open chat, or what the "To" field holds; null when the screen does not say. */
    val to: String?,
    /** The message; for a mail or a form, one part per filled field with the field's name ("Subject: Hi"). */
    val text: String,
) {
    /**
     * The confirmation's summary, which ui/chat/ConfirmCopy reads back with [parse]. [effect], the model's own phrase
     * for the step, is asked as the question only when the screen names nobody.
     */
    fun summary(effect: String? = null): String = "$MARK${oneLine(to)}\n${oneLine(effect)}\n${shown()}"

    /** The whole text: nothing is cut short of [SHOWN_CHARS] characters, and past that it says how many are left out. */
    private fun shown(): String {
        val count = text.codePointCount(0, text.length)
        if (count <= SHOWN_CHARS) return text
        val more = count - SHOWN_CHARS
        return text.substring(0, text.offsetByCodePoints(0, SHOWN_CHARS)) + "…" + tr(" ($more more characters)", " (${more}자 더 있음)")
    }

    /** Whether [other] is this message: the same chat and the same words, line breaks and spacing aside. */
    fun sameAs(other: SendCard): Boolean = to == other.to && oneLine(text) == oneLine(other.text)

    /** A summary taken apart again: who, the model's phrase, and the words to show. */
    class Parts(val to: String?, val effect: String?, val text: String)

    private class Title(val text: String, val named: Boolean, val top: Int, val left: Int)

    companion object {
        /** A private-use character: a summary that only reads like this one is never drawn as a message's card. */
        private const val MARK = "\uE005"
        const val SHOWN_CHARS = 4_000
        private const val NAME_CHARS = 60
        private const val FIELD_NAME_CHARS = 30

        /** The status bar and an app's title bar, for screens too short for [FixedSend.HEADER_FRACTION] (landscape). */
        private const val HEADER_DP = 110.0

        /** A message box sits in the lower part of a chat, also above an open keyboard. */
        private const val COMPOSER_FROM = 0.45

        private val SPACES = Regex("\\s+")
        private val TO_NAME = Regex("""^\s*(?:to|recipients?|إلى)\s*:?\s*$|받는\s*사람|수신인|宛先|收件人|المستلم""")
        private val TO_ID = Regex("""(?:^|_)(?:to|recipients?)$""")

        /** What a title bar can say that is nobody's name. */
        private val NOT_NAMES = setOf(
            "compose", "new message", "new chat", "new conversation", "messages", "message", "chats", "chat", "inbox", "reply",
            "reply all", "forward", "comments", "comment", "new post", "post", "share", "send", "send to", "edit", "done",
            "cancel", "close", "back", "search", "today", "yesterday", "online", "active now",
            "메시지", "새 메시지", "채팅", "대화", "받은편지함", "답장", "전달", "댓글", "게시", "공유", "보내기", "전송", "취소",
            "닫기", "완료", "편지쓰기", "메일 쓰기", "오늘", "어제",
            "إنشاء", "رسالة جديدة", "الرسائل", "المحادثات", "الدردشات", "رد", "التعليقات", "إرسال", "إلغاء", "اليوم", "أمس",
        )

        fun parse(summary: String): Parts? {
            if (!summary.startsWith(MARK)) return null
            val lines = summary.removePrefix(MARK).split('\n', limit = 3)
            if (lines.size < 3) return null
            return Parts(lines[0].ifEmpty { null }, lines[1].ifEmpty { null }, lines[2])
        }

        /**
         * What [screen] is about to send from its window [windowId] (null: any): its filled fields and the chat they are
         * in. [typedInto]/[typed]: text about to go into that field, which the screen does not show yet. [says]: whether
         * the control that sends it says "send" (true), something else such as "post" (false: a page's title is then not
         * who gets it), or nothing known (null: judged by where the field is). [skip]: fields that are no part of a
         * message or must not be shown (a search box, a card number). Null when no field holds text.
         */
        fun on(
            screen: CompressedScreen, windowId: Int?, typedInto: Int? = null, typed: String? = null, says: Boolean? = null,
            skip: (UiNode) -> Boolean = { false },
        ): SendCard? {
            val filled = screen.elements.mapNotNull { (i, n) ->
                if (!n.editable || n.password || (windowId != null && n.windowId != windowId) || skip(n)) return@mapNotNull null
                val content = (if (i == typedInto) typed else n.text?.takeIf { it != n.hint })?.trim()
                if (content.isNullOrEmpty()) null else n to content
            }
            val first = filled.firstOrNull() ?: return null
            if (filled.size == 1) {
                val chat = says ?: (first.first.bounds.centerY > screen.displayHeight * COMPOSER_FROM)
                return SendCard(if (chat) chatName(screen, first.first.windowId) else null, first.second)
            }
            val to = filled.firstOrNull { (n, _) -> isRecipient(n) }
            val rest = filled.filter { it !== to }
            val text = rest.singleOrNull()?.second
                ?: rest.joinToString("\n") { (n, content) -> fieldName(n)?.let { "$it: $content" } ?: content }
            return SendCard(to?.second?.let(::oneLine), text)
        }

        /** The name on top of the chat in [windowId], or null when nothing there looks like one. */
        fun chatName(screen: CompressedScreen, windowId: Int): String? {
            val nodes = screen.elements.values.filter { it.windowId == windowId }
            // In split screen the lower app's title is halfway down the display.
            val top = nodes.minOfOrNull { it.bounds.top }?.takeIf { it > screen.displayHeight / 4 } ?: 0
            val limit = top + maxOf(screen.displayHeight * FixedSend.HEADER_FRACTION, HEADER_DP * screen.density)
            return nodes.filter { !it.editable && it.bounds.bottom <= limit }
                .flatMap { titles(it, screen.displayWidth) }
                .filter { isName(it.text) }
                .minWithOrNull(compareBy<Title>({ if (it.named) 0 else 1 }, { it.top }, { it.left }))
                ?.text
        }

        /** What [n] says: its own text, else the texts drawn inside it, else a description, if it is too wide for an icon. */
        private fun titles(n: UiNode, displayWidth: Int): List<Title> {
            n.text?.takeIf { it.isNotBlank() }?.let { return listOf(title(n, it)) }
            val inside = ArrayList<Title>()
            fun walk(c: UiNode) {
                if (c.isActionable) return
                c.text?.takeIf { it.isNotBlank() }?.let { inside += title(c, it) }
                for (child in c.children) walk(child)
            }
            for (child in n.children) walk(child)
            if (inside.isNotEmpty()) return inside
            val wide = n.bounds.right - n.bounds.left >= displayWidth / 4
            return listOfNotNull(n.contentDescription?.takeIf { wide && it.isNotBlank() }?.let { title(n, it) })
        }

        private fun title(n: UiNode, text: String): Title {
            val id = idName(n)
            return Title(oneLine(text), ("title" in id || "name" in id) && "sub" !in id, n.bounds.top, n.bounds.left)
        }

        /** A name or a phone number: not a count of unread chats, a clock or a title bar's own words. */
        private fun isName(s: String): Boolean =
            s.length <= NAME_CHARS && (s.any(Char::isLetter) || s.count(Char::isDigit) >= 5) && s.lowercase() !in NOT_NAMES

        private fun isRecipient(n: UiNode): Boolean =
            listOfNotNull(n.hint, n.contentDescription).any { TO_NAME.containsMatchIn(it.lowercase()) } || TO_ID.containsMatchIn(idName(n))

        private fun fieldName(n: UiNode): String? =
            (n.hint ?: n.contentDescription)?.let(::oneLine)?.trimEnd(':', ' ')?.takeIf { it.length in 1..FIELD_NAME_CHARS && it != n.text }

        private fun idName(n: UiNode): String = n.viewId?.substringAfterLast('/')?.lowercase().orEmpty()

        private fun oneLine(s: String?): String = s.orEmpty().replace(SPACES, " ").trim()
    }
}
