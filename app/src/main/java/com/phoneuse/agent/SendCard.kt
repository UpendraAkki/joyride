package com.phoneuse.agent

import com.phoneuse.i18n.tr
import com.phoneuse.risk.RiskCategory
import com.phoneuse.risk.RiskGuard
import com.phoneuse.screen.Bounds
import com.phoneuse.screen.CompressedScreen
import com.phoneuse.screen.UiNode

/**
 * A message just before it goes out: who gets it and every word of it. In an app on the screen both are read off the
 * screen and never taken from the model, since what people check here is whether it has the right chat open. The card
 * shows once for a message, however many steps sending it takes (see ToolExecutor.approvedSend).
 */
internal data class SendCard(
    /** The name on top of the open chat, the site, or what the "To" field holds; null when the screen does not say. */
    val to: String?,
    /** The message; for a mail or a form, one part per filled field with the field's name ("Subject: Hi"). */
    val text: String,
    /** The field the words are in, or the first of several; null for a message no screen shows (a connector's mail). */
    val field: UiNode? = null,
) {
    /**
     * The confirmation's summary, which ui/chat/ConfirmCopy reads back with [parse]. [effect], the model's own phrase
     * for the step, is asked as the question only when the screen names nobody. [again]: the same message to the same
     * place was already approved in this run and has left its field, so the question says it would go out twice.
     */
    fun summary(effect: String? = null, again: Boolean = false): String =
        "${if (again) MARK_AGAIN else MARK}${oneLine(to)}\n${oneLine(effect)}\n${shown()}"

    /** The whole text: nothing is cut short of [SHOWN_CHARS] characters, and past that it says how many are left out. */
    private fun shown(): String {
        val plain = text.replace(TURNS, "")
        val count = plain.codePointCount(0, plain.length)
        if (count <= SHOWN_CHARS) return plain
        val more = count - SHOWN_CHARS
        return plain.substring(0, plain.offsetByCodePoints(0, SHOWN_CHARS)) + "…" + tr(" ($more more characters)", " (${more}자 더 있음)")
    }

    /** Whether [other] is this message: the same place and the same words. */
    fun sameAs(other: SendCard): Boolean = to == other.to && sameWords(other)

    /** The same words, line breaks and spacing aside. */
    fun sameWords(other: SendCard): Boolean = oneLine(text) == oneLine(other.text)

    /** A summary taken apart again: who, the model's phrase, the words to show, and whether they went out before. */
    class Parts(val to: String?, val effect: String?, val text: String, val again: Boolean)

    /** A text in the header that may be the chat's name. [rank]: 0 its view is called title or name, 1 plain, 2 a button. */
    private class Title(val text: String, val rank: Int, val bounds: Bounds)

    companion object {
        /** Private-use characters: a summary that only reads like these is never drawn as a message's card. */
        private const val MARK = "\uE005"
        private const val MARK_AGAIN = "\uE006"
        const val SHOWN_CHARS = 4_000
        private const val NAME_CHARS = 60
        private const val FIELD_NAME_CHARS = 30

        /** The status bar and an app's title bar, for screens too short for [FixedSend.HEADER_FRACTION] (landscape). */
        private const val HEADER_DP = 110.0

        /** A message box sits in the lower part of a chat, also above an open keyboard. */
        private const val COMPOSER_FROM = 0.45

        private val SPACES = Regex("\\s+")

        /** Invisible marks that turn the reading direction: they can show a name or a number back to front. */
        private val TURNS = Regex("[\u202A-\u202E\u2066-\u2069]")
        private val TO_NAME = Regex("""^\s*(?:to|recipients?|إلى)\s*:?\s*$|받는\s*사람|수신인|宛先|收件人|المستلم""")
        private val TO_ID = Regex("""(?:^|_)(?:to|recipients?)$""")

        /** The rows on top of a mail being written: such a page has no name on top, and "From" is the person's own address. */
        private val MAIL_ROWS = setOf(
            "to", "from", "cc", "bcc", "cc/bcc", "subject", "받는 사람", "받는사람", "보낸 사람", "보낸사람", "보내는 사람", "참조", "숨은참조", "제목",
            "إلى", "من", "نسخة", "الموضوع",
        )

        /** The address bars of browsers, by view id. */
        private val ADDRESS_IDS = listOf("url_bar", "location_bar", "omnibar", "omnibox", "toolbar_url", "url_field", "addressbar")

        /** What a title bar can say that is nobody's name. */
        private val NOT_NAMES = setOf(
            "compose", "new message", "new chat", "new conversation", "messages", "message", "chats", "chat", "inbox", "reply",
            "reply all", "forward", "comments", "comment", "new post", "post", "share", "send", "send to", "edit", "done",
            "cancel", "close", "back", "search", "today", "yesterday", "online", "active now",
            "메시지", "새 메시지", "채팅", "대화", "받은편지함", "답장", "전달", "댓글", "게시", "공유", "보내기", "전송", "취소",
            "닫기", "완료", "편지쓰기", "메일 쓰기", "오늘", "어제",
            "إنشاء", "رسالة جديدة", "الرسائل", "المحادثات", "الدردشات", "رد", "التعليقات", "إرسال", "إلغاء", "اليوم", "أمس",
        )

        /** "1.2K", "12 comments", "댓글 3", "5명": counts beside a title. */
        private val COUNT = Regex(
            """[\d.,]+\s*(?:[kmb]|천|만|억)?\+?\s*(?:comments?|repl(?:y|ies)|members?|people|participants?|unread|online|new|개|명)""" +
                """|[\d.,]+\s*(?:[kmb]|천|만|억)\+?|(?:comments?|댓글)[\s\d(].*""",
        )

        /** Words in the name of a field that people write to others in. */
        private val MESSAGE_WORDS = listOf(
            "message", "msg", "chat", "reply", "comment", "compose", "sms", "mail", "caption",
            "메시지", "문자", "채팅", "대화", "답장", "댓글", "메일", "メッセージ", "返信", "コメント", "消息", "訊息", "信息", "回复", "回覆", "评论", "留言",
            "رسالة", "تعليق", "الرد", "mensaje", "mensagem", "nachricht", "messaggio", "संदेश", "pesan", "mesaj", "сообщ",
        )

        fun parse(summary: String): Parts? {
            if (!summary.startsWith(MARK) && !summary.startsWith(MARK_AGAIN)) return null
            val lines = summary.substring(1).split('\n', limit = 3)
            if (lines.size < 3) return null
            return Parts(lines[0].ifEmpty { null }, lines[1].ifEmpty { null }, lines[2], again = summary.startsWith(MARK_AGAIN))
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
            val (field, words) = filled.firstOrNull() ?: return null
            if (filled.size == 1) {
                val chat = says ?: (field.bounds.centerY > screen.displayHeight * COMPOSER_FROM)
                return SendCard(if (chat) chatName(screen, field) else null, words, field)
            }
            val who = filled.firstOrNull { (n, _) -> isRecipient(n) }
            val rest = filled.filter { it !== who }
            val text = rest.singleOrNull()?.second
                ?: rest.joinToString("\n") { (n, content) -> fieldName(n)?.let { "$it: $content" } ?: content }
            return SendCard(who?.second?.let(::address), text, field)
        }

        /**
         * The name on top of the chat [field] is in, or null when nothing there surely is one: a wrong name on the card
         * would be worse than none. On a web page the headings are the page's own words, so the site is named instead,
         * as the browser's address bar has it.
         */
        fun chatName(screen: CompressedScreen, field: UiNode): String? {
            val nodes = screen.elements.values.filter { it.windowId == field.windowId }
            val bar = nodes.firstOrNull { n -> ADDRESS_IDS.any { it in idName(n) } }
            if (bar != null || nodes.any { isWebPage(it, screen) }) return bar?.text?.let(::site)
            if (nodes.any { n -> n.bounds.top < screen.displayHeight * COMPOSER_FROM && isMailRow(n) }) return null
            // In split screen the lower app's title is halfway down the display.
            val top = nodes.minOfOrNull { it.bounds.top }?.takeIf { it > screen.displayHeight / 4 } ?: 0
            val limit = top + maxOf(screen.displayHeight * FixedSend.HEADER_FRACTION, HEADER_DP * screen.density)
            // Above the field only: on a tablet the list of chats has a title of its own beside this one.
            val names = nodes.filter {
                !it.editable && it.bounds.bottom <= limit && it.bounds.left < field.bounds.right && field.bounds.left < it.bounds.right
            }.flatMap { titles(it, screen.displayWidth) }.filter { isName(it.text) }
            val best = names.minOfOrNull { it.rank } ?: return null
            val ranked = names.filter { it.rank == best }
            val first = ranked.minByOrNull { it.bounds.top } ?: return null
            // The first line of the header, from its start: "Anna", not the "Online" under it or the "Call" beside it.
            return ranked.filter { sameRow(it.bounds, first.bounds) }.minByOrNull { it.bounds.left }?.text
        }

        /**
         * Whether [field] looks like the box of a message: by its name, by a send button in its window, or by an
         * unlabelled button in its row (a paper plane). Where nothing does, Enter adds a line to a list or fills in a form.
         */
        fun isMessageBox(screen: CompressedScreen, field: UiNode): Boolean {
            val name = listOfNotNull(field.hint, field.contentDescription, idName(field)).joinToString(" ").lowercase()
            if (MESSAGE_WORDS.any { it in name }) return true
            return screen.elements.any { (i, n) ->
                if (n.windowId != field.windowId || n.editable || !n.clickable) return@any false
                val label = screen.fullLabels[i]
                if (label.isNullOrBlank()) sameRow(n.bounds, field.bounds)
                else RiskGuard.match(label, screen.packageName)?.category == RiskCategory.SEND
            }
        }

        /** What [n] says: its own text, else the texts drawn inside it, else a description, if it is too wide for an icon. */
        private fun titles(n: UiNode, displayWidth: Int): List<Title> {
            n.text?.takeIf { it.isNotBlank() }?.let { return listOf(title(n, it, button = n.clickable)) }
            val inside = ArrayList<Title>()
            fun walk(c: UiNode) {
                if (c.isActionable) return
                c.text?.takeIf { it.isNotBlank() }?.let { inside += title(c, it) }
                for (child in c.children) walk(child)
            }
            for (child in n.children) walk(child)
            if (inside.isNotEmpty()) return inside
            val wide = n.bounds.right - n.bounds.left >= displayWidth / 4
            return listOfNotNull(n.contentDescription?.takeIf { wide && it.isNotBlank() }?.let { title(n, it, button = n.clickable) })
        }

        private fun title(n: UiNode, text: String, button: Boolean = false): Title {
            val id = idName(n)
            val named = ("title" in id || "name" in id) && "sub" !in id
            return Title(oneLine(text), if (named) 0 else if (button) 2 else 1, n.bounds)
        }

        /** Whether [a] and [b] stand side by side: they share more than half the height of the lower one. */
        private fun sameRow(a: Bounds, b: Bounds): Boolean {
            val shared = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
            return shared * 2 > minOf(a.bottom - a.top, b.bottom - b.top)
        }

        /** A name or a phone number: not a count of unread chats, a clock or a title bar's own words. */
        private fun isName(s: String): Boolean {
            val lower = s.lowercase()
            return s.length <= NAME_CHARS && (s.any(Char::isLetter) || s.count(Char::isDigit) >= 5) && lower !in NOT_NAMES && !COUNT.matches(lower)
        }

        private fun isMailRow(n: UiNode): Boolean =
            listOfNotNull(n.text, n.hint).any { oneLine(it).trimEnd(':', ' ').lowercase() in MAIL_ROWS }

        /** A web view that fills most of the screen's height: what is in it was written by a page. */
        private fun isWebPage(n: UiNode, screen: CompressedScreen): Boolean =
            n.className?.endsWith("WebView") == true && n.bounds.bottom - n.bounds.top >= screen.displayHeight / 2

        /** "example.com" of "https://www.example.com/contact"; null for what is no address (a search). */
        private fun site(s: String): String? =
            s.trim().substringAfter("://").substringBefore('/').removePrefix("www.")
                .takeIf { it.length <= NAME_CHARS && '.' in it && it.none(Char::isWhitespace) }

        /** "anna@example.com" of the "<anna@example.com>, " a mail app keeps in its To field. */
        private fun address(s: String): String = oneLine(s.replace(Regex("[<>]"), "")).trim(',', ';', ' ')

        private fun isRecipient(n: UiNode): Boolean =
            listOfNotNull(n.hint, n.contentDescription).any { TO_NAME.containsMatchIn(it.lowercase()) } || TO_ID.containsMatchIn(idName(n))

        private fun fieldName(n: UiNode): String? =
            (n.hint ?: n.contentDescription)?.let(::oneLine)?.trimEnd(':', ' ')?.takeIf { it.length in 1..FIELD_NAME_CHARS && it != n.text }

        private fun idName(n: UiNode): String = n.viewId?.substringAfterLast('/')?.lowercase().orEmpty()

        private fun oneLine(s: String?): String = s.orEmpty().replace(TURNS, "").replace(SPACES, " ").trim()
    }
}
