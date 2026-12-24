package com.phoneuse.connectors

import com.phoneuse.agent.SendCard
import com.phoneuse.i18n.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The argument that says who gets it, in the names connectors use; the first one filled in counts. */
private val RECIPIENTS = listOf("to", "recipient", "recipients", "channel", "channel_name", "channel_id", "email", "phone", "chat_id", "user", "user_id")
private val BODIES = setOf("text", "message", "body", "content")
private val CONTROLS = Regex("[\\p{Cntrl}&&[^\\n]]+")

/**
 * A connector's send as the card every message gets, instead of the call's raw JSON: who gets it, then what goes out.
 * Every argument is on the card, the short ones first, so that none (a second recipient) hides behind a long text.
 */
internal fun connectorMessage(server: String, tool: String, args: JsonObject): SendCard {
    val who = RECIPIENTS.firstOrNull { key -> args[key]?.let(::words)?.isNotBlank() == true }
    val rest = args.filterKeys { it != who }.mapValues { words(it.value) }.entries.sortedBy { it.value.length }
    val lines = rest.joinToString("\n") { "${name(it.key)}: ${it.value}" }
    val text = when {
        rest.size == 1 && rest[0].key.lowercase() in BODIES -> rest[0].value
        // Longer than the card shows: the names of all fields first, so the cut hides none of them.
        lines.length > SendCard.SHOWN_CHARS -> rest.joinToString(", ") { name(it.key) }.let { tr("Fields: $it", "항목: $it") } + "\n" + lines
        else -> lines
    }
    val to = who?.let { "${words(args.getValue(it))} ($server)" } ?: "$server · $tool"
    return SendCard(to, text)
}

private fun words(value: JsonElement): String = when (value) {
    is JsonNull -> ""
    is JsonPrimitive -> value.content
    is JsonArray -> if (value.all { it is JsonPrimitive }) value.joinToString(", ") { words(it) } else value.toString()
    is JsonObject -> value.toString()
}.replace(CONTROLS, " ").trim()

/** "reply_to" as a person would write it: "Reply to". */
private fun name(key: String): String =
    key.replace(CONTROLS, " ").replace('\n', ' ').replace('_', ' ').trim().take(60).replaceFirstChar { it.uppercase() }
