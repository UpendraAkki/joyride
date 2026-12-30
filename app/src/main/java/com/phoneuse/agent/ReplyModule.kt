package com.phoneuse.agent

import com.phoneuse.cards.CardJson
import com.phoneuse.cards.CardParse
import com.phoneuse.cards.CardSpec
import com.phoneuse.cards.LatLng
import com.phoneuse.cards.PlacesCard
import com.phoneuse.cards.ResultItem
import com.phoneuse.cards.ResultsCard
import com.phoneuse.model.ToolSpec
import com.phoneuse.phone.PlacesDistance
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * show_card and finish: what the user reads at the end of a run. [lastLocation] is this run's get_location fix,
 * which measures a places card that has no center of its own. [sawCoordinates]: whether a tool result this run gave
 * a point (see ToolExecutor.sawCoordinates).
 */
internal class ReplyModule(
    private val lastLocation: () -> LatLng? = { null },
    private val sawCoordinates: (Double, Double) -> Boolean = { _, _ -> true },
) : ToolModule {
    override val specs: List<ToolSpec> get() = SPECS

    /** The model's own reply, not text from outside. */
    override val userText: Set<String> get() = USER_TEXT

    override suspend fun run(name: String, args: JsonObject, context: ToolContext): ToolResult = when (name) {
        "show_card" -> showCard(args)
        "finish" -> ToolResult(
            "OK", null, null, args.requireStr("summary"),
            stayInApp = args.bool("stay_in_app") == true,
            finishedOk = args.bool("success") != false,
            followUp = FollowUp.clean(args.str("follow_up")),
            pointElement = runCatching { args.int("point") }.getOrNull(),
            pointBox = (args["box"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.toDoubleOrNull() }
                ?.takeIf { it.size == 4 },
            picture = ResultPicture.of(args.str("picture")),
        )
        else -> ToolResult("ERROR: unknown tool $name", null, null, null)
    }

    /**
     * A places card is measured by the app: from its center, or else this run's get_location fix (which then
     * becomes the center, the blue dot); without either the model's distances stay.
     */
    private fun measured(card: CardSpec): CardSpec {
        if (card !is PlacesCard) return card
        val center = card.center ?: lastLocation() ?: return card
        return card.copy(center = center, items = PlacesDistance.fill(center, card.items))
    }

    /**
     * A places card puts pins on a map, so each must come from a tool result (get_location, geocode, a page). With
     * any pin nothing showed (a light model fills in plausible numbers), it is shown as a list instead, each place a
     * Maps search for its name and address: no made-up point, no extra model call. A center nothing showed is dropped.
     */
    private fun grounded(card: CardSpec): CardSpec {
        if (card !is PlacesCard) return card
        if (card.items.all { sawCoordinates(it.lat, it.lng) }) {
            return if (card.center?.let { sawCoordinates(it.lat, it.lng) } == false) card.copy(center = null) else card
        }
        return mapList(card.title, card.items.map { PlaceLine(it.name, it.address?.takeIf(String::isNotBlank), it.statusText) })
    }

    /** One place in [mapList]: what the user reads, and what Maps is searched by. */
    private class PlaceLine(val name: String, val address: String?, val meta: String?)

    /** Places as a list, each a Maps search for its name and address: no pins on a map. */
    private fun mapList(title: String, places: List<PlaceLine>): ResultsCard = ResultsCard(
        title,
        places.take(ResultsCard.MAX_RESULTS).map { p ->
            val query = listOfNotNull(p.name, p.address).joinToString(", ")
            ResultItem(p.name, p.address, p.meta, MAPS_SEARCH + java.net.URLEncoder.encode(query, "UTF-8"))
        },
    )

    /**
     * A places card sent without coordinates (the model had none to give) is shown as the same places in a list with
     * map links, instead of an error that costs a model call or leaves the reply without its card. Null for anything
     * else, which [CardJson] parses as usual.
     */
    private fun placesWithoutPins(element: JsonElement): CardSpec? {
        fun JsonObject.text(key: String): String? =
            (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }
        val card = element as? JsonObject ?: return null
        if (card.text("kind") != "places") return null
        val items = (card["items"] as? JsonArray)?.mapNotNull { it as? JsonObject }?.takeIf { it.isNotEmpty() } ?: return null
        if (items.all { it.text("lat") != null && it.text("lng") != null }) return null
        val title = card.text("title") ?: return null
        val places = items.map { o ->
            val meta = listOfNotNull(o.text("rating")?.let { "$it★" }, o.text("status_text")).joinToString(" · ")
            PlaceLine(o.text("name") ?: return null, o.text("address"), meta.ifEmpty { null })
        }
        return mapList(title, places).takeIf { it.validate() == null }
    }

    /** Accepts the card as an object, or as a JSON string of one (some models stringify nested objects). */
    private fun showCard(args: JsonObject): ToolResult {
        val raw = args["card"] ?: throw ArgException("card required")
        val element = (raw as? JsonPrimitive)?.takeIf { it.isString }?.let {
            try {
                Json.parseToJsonElement(it.content)
            } catch (e: Exception) {
                null
            }
        } ?: raw
        placesWithoutPins(element)?.let { list ->
            return ToolResult("OK: the card is showing as a list with map links (it had no coordinates). $REPLY_HINT", null, null, null, card = list)
        }
        return when (val parsed = CardJson.parse(element)) {
            is CardParse.Ok -> {
                val card = grounded(parsed.card)
                val shown = if (card === parsed.card || card is PlacesCard) "OK: the card is showing." else
                    "OK: the card is showing as a list with map links: no tool result gave those coordinates."
                ToolResult("$shown $REPLY_HINT", null, null, null, card = measured(card))
            }
            is CardParse.Error -> ToolResult(CardJson.ERROR_PREFIX + parsed.reason, null, null, null)
        }
    }

    private companion object {
        const val REPLY_HINT =
            "In your reply give the key point and one recommendation with its reason in 2-4 sentences; don't list the card's items again."

        /** Opens Maps (or the browser) searching for a place by name and address. */
        const val MAPS_SEARCH = "https://www.google.com/maps/search/?api=1&query="
        private val USER_TEXT = setOf("show_card", "finish")

        val SPECS: List<ToolSpec> = listOf(
            ToolSpec(
                "show_card",
                "Show a result card under your reply: places on a map, a route with when to leave, an event preview, " +
                    "photos, search results, a draft text, a digest of notifications, a parcel's delivery stage, or a stat. The app draws it with " +
                    "action buttons. Still write a text reply: the key point and one recommendation with its reason in 2-4 " +
                    "sentences, without re-listing the card's items. Several cards may be shown in one answer.",
                schema(required = listOf("card"), props = mapOf("card" to cardSchema)),
            ),
            ToolSpec(
                "finish",
                "End the task. The summary is the reply the user reads: the actual result in one or two short sentences, not just 'done'.",
                schema(
                    required = listOf("summary", "follow_up", "picture"),
                    props = mapOf(
                        "summary" to prop(
                            "string",
                            "The reply to the user, in the language of their latest message: like a friend texting back, " +
                                "the result first with its key value, usually one or two sentences (about 200 characters). " +
                                "A short list or table only when they asked for a list or comparison. No screens visited, " +
                                "no generic advice or filler. If it failed, why and what they can do instead.",
                        ),
                        "success" to prop("boolean", "False when the task could not be done (default true)."),
                        "follow_up" to prop(
                            "string",
                            "One short question to the user, in the same language as the summary: the natural next step you could do for them, or what " +
                                "they must answer or decide. The app decides whether to show it. \"\" only when nothing follows.",
                        ),
                        "picture" to enumProp(
                            "What of the screen, as it is when you finish, the app shows as a picture under your reply. The user did " +
                                "not watch you work: when the result can be seen on this screen, show it. part for just the thing point " +
                                "or box names (name it), screen for all of it. none when the screen does not show the result, or a few " +
                                "words say all there is to see.",
                            ResultPicture.entries.map { it.wire },
                        ),
                        "point" to prop(
                            "integer",
                            "Optional: the number of the one element on the screen now that your reply is about. " +
                                "The app points at it and outlines it. Leave it out otherwise. The user never sees element numbers, " +
                                "so the summary never mentions them.",
                        ),
                        "box" to arr(
                            num(),
                            "Optional, only for a thing with no element number of its own (part of a picture or video, or an area of the screen): its box " +
                                "on the latest screenshot as [ymin, xmin, ymax, xmax], each 0-1000.",
                        ),
                        "stay_in_app" to prop(
                            "boolean",
                            "True when the result IS the other app on screen - music/video playing, a call in progress, " +
                                "or a request that was only to open or show that app, page or map. Otherwise leave it " +
                                "unset, also after a game, a form or a photo: the app returns to the DoThis bot chat " +
                                "when you finish.",
                        ),
                    ),
                ),
            ),
        )
    }
}

private val latLng = obj("lat" to num(), "lng" to num(), required = listOf("lat", "lng"))

/** show_card's `card`: one object whose `kind` decides which other fields apply (checked by CardSpec.validate). */
private val cardSchema = buildJsonObject {
    put("type", "object")
    put(
        "description",
        "The card. Fields by kind - " +
            "places: title, center?{lat,lng} (the user's location or search origin, drawn as a blue dot), " +
            "items[1-10]{name, lat, lng, distance_m?, walk_min?, status_text?, phone?, address?} (nearest/best first; the app fills in center, distance_m and walk_min). " +
            "route: depart_at (HH:mm), arrive_at (HH:mm), summary, legs[{at (HH:mm), kind: walk|bus|subway|train|car, label, detail}], " +
            "dest{name, lat?, lng?}. " +
            "event: title, start (ISO 8601), end (ISO 8601), location?, reminder_min?, conflicts[{title, start, end}]. " +
            "photos: title, uris[1-60] (content:// URIs), filters?[{label, uris[] (subset of uris)}]. " +
            "results: title, items[1-10]{title, subtitle?, meta?, url?}, sources[{title, url}]. " +
            "draft: channel: sms|email|note, to?, subject?, body. " +
            "digest: groups[{label, tone: urgent|money|info|muted, items[{who?, text, at?, action?}]}]. " +
            "stat: label, value, delta?, bars?[{label, value (number)}]. " +
            "parcel: title (the item), status: received|in_transit|action_needed|out_for_delivery|pickup_ready|delivered|returning, carrier?, tracking?, source? (where you found it), " +
            "events?[{at, text}] (newest first).",
    )
    putJsonObject("properties") {
        put("kind", enumProp("Card type.", listOf("places", "route", "event", "photos", "results", "draft", "digest", "stat", "parcel")))
        put("title", str())
        put("center", latLng)
        put(
            "items",
            arr(
                buildJsonObject { put("type", "object") },
                "places: {name, lat, lng, distance_m?, walk_min?, status_text?, phone?, address?}; " +
                    "results: {title, subtitle?, meta?, url?}.",
            ),
        )
        put("depart_at", str("HH:mm"))
        put("arrive_at", str("HH:mm"))
        put("summary", str())
        put(
            "legs",
            arr(
                obj(
                    "at" to str("HH:mm"),
                    "kind" to enumProp("Leg type.", listOf("walk", "bus", "subway", "train", "car")),
                    "label" to str(),
                    "detail" to str(),
                    required = listOf("at", "kind", "label"),
                ),
            ),
        )
        put("dest", obj("name" to str(), "lat" to num(), "lng" to num(), required = listOf("name")))
        put("start", str("ISO 8601 date-time"))
        put("end", str("ISO 8601 date-time"))
        put("location", str())
        put("reminder_min", buildJsonObject { put("type", "integer") })
        put("conflicts", arr(obj("title" to str(), "start" to str(), "end" to str())))
        put("uris", arr(str(), "content:// URIs of photos."))
        put("filters", arr(obj("label" to str(), "uris" to arr(str()))))
        put("sources", arr(obj("title" to str(), "url" to str(), required = listOf("title", "url"))))
        put("channel", enumProp("Draft channel.", listOf("sms", "email", "note")))
        put("to", str())
        put("subject", str())
        put("body", str())
        put(
            "groups",
            arr(
                obj(
                    "label" to str(),
                    "tone" to enumProp("Group tone.", listOf("urgent", "money", "info", "muted")),
                    "items" to arr(obj("who" to str(), "text" to str(), "at" to str(), "action" to str())),
                ),
            ),
        )
        put("label", str())
        put("value", str())
        put("delta", str())
        put("bars", arr(obj("label" to str(), "value" to num())))
        put("status", enumProp("Parcel stage.", com.phoneuse.understand.ParcelStage.entries.map { it.wire }))
        put("carrier", str())
        put("tracking", str())
        put("source", str())
        put("events", arr(obj("at" to str(), "text" to str(), required = listOf("at", "text"))))
    }
    putJsonArray("required") { add(JsonPrimitive("kind")) }
}
