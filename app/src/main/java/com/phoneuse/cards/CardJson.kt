package com.phoneuse.cards

import com.phoneuse.i18n.tr
import com.phoneuse.understand.DigestBucket
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

sealed interface CardParse {
    data class Ok(val card: CardSpec) : CardParse
    data class Error(val reason: String) : CardParse
}

/** JSON for cards: what the model sends to `show_card`, and `messages.cards_json`. */
object CardJson {
    /** Prefix of the tool result when a card is rejected. */
    const val ERROR_PREFIX = "Card error: "

    private const val MAX_REASON = 200

    /** Longest text field a card may carry. */
    const val MAX_TEXT = 2000

    /** Longest array of any kind (photo URIs); other lists are capped lower by validate(). */
    private const val MAX_ARRAY = 60

    val json = Json {
        classDiscriminator = "kind"
        ignoreUnknownKeys = true
        // Lets the model send a number where a string is expected (e.g. stat value 8231).
        isLenient = true
        explicitNulls = false
    }

    private val KINDS = listOf("places", "route", "event", "photos", "results", "draft", "digest", "stat", "parcel")

    fun parse(text: String): CardParse {
        val element = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            return CardParse.Error("not JSON")
        }
        return parse(element)
    }

    /** Strict: the model's show_card input. Checks sizes, decodes and runs [CardSpec.validate]. */
    fun parse(element: JsonElement): CardParse {
        val obj = element as? JsonObject ?: return CardParse.Error("card must be an object")
        sizeError(obj, "card")?.let { return CardParse.Error(it) }
        val kind = (obj["kind"] as? JsonPrimitive)?.contentOrNull
            ?: return CardParse.Error("kind is missing (${KINDS.joinToString("|")})")
        if (kind !in KINDS) return CardParse.Error("unknown kind: $kind (${KINDS.joinToString("|")})")
        val card = try {
            json.decodeFromJsonElement(CardSpec.serializer(), obj)
        } catch (e: MissingFieldException) {
            val missing = "missing required fields: ${e.missingFields.joinToString(", ")}"
            // A place with no coordinates from a tool would be pinned at a guessed spot; a results card needs none.
            val guess = kind == "places" && e.missingFields.any { it == "lat" || it == "lng" }
            return CardParse.Error(if (guess) "$missing. Use lat and lng from a tool result, or kind results when you have none" else missing)
        } catch (e: SerializationException) {
            return CardParse.Error(shorten(e.message ?: "invalid format"))
        } catch (e: IllegalArgumentException) {
            return CardParse.Error(shorten(e.message ?: "invalid format"))
        }
        return card.validate()?.let { CardParse.Error(it) } ?: CardParse.Ok(card)
    }

    /** Null for no cards, so the column stays NULL. */
    fun encodeList(cards: List<CardSpec>): String? =
        if (cards.isEmpty()) null else json.encodeToString(ListSerializer(CardSpec.serializer()), cards)

    /**
     * Stored cards, decoded leniently: they were validated when shown, and re-validating would hide old cards
     * whenever a rule gets stricter. Cards that no longer decode at all (unknown kind) are skipped. Anything
     * that acts on card data (links, map points, thumbnails) checks it again where it is used.
     */
    fun decodeList(raw: String?): List<CardSpec> {
        if (raw.isNullOrEmpty()) return emptyList()
        val array = try {
            json.parseToJsonElement(raw) as? JsonArray
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        return array.mapNotNull {
            try {
                json.decodeFromJsonElement(CardSpec.serializer(), it)
            } catch (e: Exception) {
                null
            }
        }
    }

    /** First text over [MAX_TEXT] chars or array over [MAX_ARRAY] entries, anywhere in the card. */
    private fun sizeError(e: JsonElement, path: String): String? = when (e) {
        is JsonPrimitive -> if (e.isString && e.content.length > MAX_TEXT) "$path is too long (max $MAX_TEXT characters)" else null
        is JsonArray -> if (e.size > MAX_ARRAY) {
            "$path has too many entries (max $MAX_ARRAY)"
        } else {
            e.withIndex().firstNotNullOfOrNull { (i, v) -> sizeError(v, "$path[$i]") }
        }
        is JsonObject -> e.entries.firstNotNullOfOrNull { (k, v) -> sizeError(v, if (path == "card") k else "$path.$k") }
    }

    /** One short text per card, added to the conversation history so later turns can refer to "this event". */
    fun summary(card: CardSpec): String = when (card) {
        is PlacesCard -> "Places '${card.title}': " + card.items.mapIndexed { i, p -> "${i + 1}. ${p.name} (${p.lat},${p.lng})" }.joinToString("; ")
        is RouteCard -> "Leave ${card.departAt} → arrive ${card.arriveAt} ${card.dest.name}" +
            (if (card.summary.isNotBlank()) " (${card.summary})" else "") + ": " +
            card.legs.joinToString(" / ") { "${it.at} ${it.label}" }
        is EventCard -> "Event '${card.title}' ${card.start}–${card.end}" +
            (card.location?.let { " @ $it" } ?: "") + (card.reminderMin?.let { ", reminder $it min before" } ?: "") +
            card.conflicts.mapIndexed { i, c -> "; overlapping event ${i + 1}. ${c.title} ${c.start}–${c.end}" }.joinToString("")
        is PhotosCard -> "Photos '${card.title}' (${card.uris.size}): " + card.uris.mapIndexed { i, u -> "${i + 1}. $u" }.joinToString(" ")
        // Digest, parcel and results cards carry third-party text (notifications, texts, web pages). Their history
        // line keeps only structure and our own fields; a follow-up re-reads through a tool, which taints that run.
        is ResultsCard -> "Search results (${card.items.size}): " +
            card.items.mapIndexed { i, r -> "${i + 1}." + (r.url?.let { domain(it) }?.let { " $it" } ?: "") }.joinToString("; ")
        is DraftCard -> "Draft (${card.channel}${card.to?.let { " → $it" } ?: ""}): ${card.body}"
        is DigestCard -> "Notification digest: " + card.groups.withIndex().joinToString(" / ") { (gi, g) ->
            val label = (DigestBucket.of(g.label) ?: DigestBucket.entries.firstOrNull { it.label() == g.label })?.label() ?: "group ${gi + 1}"
            "'$label' (${g.items.size})" + g.items.mapIndexed { i, it ->
                " ${i + 1}." + (it.at?.takeIf { a -> CLOCK.matches(a) }?.let { a -> " $a" } ?: "")
            }.joinToString(";", prefix = ":")
        }
        is StatCard -> "${card.label}: ${card.value}" + (card.delta?.let { " ($it)" } ?: "")
        // The carrier is the model's copy of third-party text: it stays out of the history (only the stage and digits).
        is ParcelCard -> "Parcel: ${card.stage()?.wire ?: "?"}" +
            (card.tracking?.takeIf { TRACKING.matches(it) }?.let { " $it" } ?: "") +
            (if (card.events.isEmpty()) "" else ", ${card.events.size} steps " + card.events.mapNotNull { it.at.takeIf { a -> CLOCK.matches(a) } }.joinToString(" "))
        is PermissionCard -> tr("Permission card: ${card.label} [Allow permission]", "권한 요청 카드: ${card.label} [권한 허용]")
        is RoutineCard -> card.parsed()?.let { r ->
            tr("Routine preview '${r.title}': ", "루틴 미리보기 '${r.title}': ") + "${com.phoneuse.routine.RoutineText.whenText(r.trigger)} → " +
                com.phoneuse.routine.RoutineText.steps(r.action).joinToString(", ") { it.text } + " [${tr("Save routine", "루틴 저장")}]"
        } ?: tr("Routine preview", "루틴 미리보기")
    }


    private val CLOCK = Regex("""(\d{2}/\d{2} )?\d{1,2}:\d{2}""")
    private val TRACKING = Regex("""[\d-]{6,20}""")
    private val HOST = Regex("""^[a-z][a-z0-9+.-]*://([^/?#:@\s]+)""", RegexOption.IGNORE_CASE)

    /** The host of an http(s) URL ("m.example.com"), without "www."; null for anything else. */
    fun domain(url: String): String? = HOST.find(url.trim())?.groupValues?.get(1)?.lowercase()
        ?.removePrefix("www.")?.takeIf { it.matches(Regex("[a-z0-9.-]{1,80}")) }

    private fun shorten(s: String): String {
        val line = s.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: s
        return if (line.length <= MAX_REASON) line else line.take(MAX_REASON) + "…"
    }
}
