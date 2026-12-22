package com.phoneuse.model

import com.phoneuse.agent.Pilot
import com.phoneuse.agent.PilotAnswer
import com.phoneuse.agent.PilotQuestion
import com.phoneuse.agent.PilotReply
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64

/**
 * Google's Decisions API (Gemini Decision models): typed questions over one shared input, answered as calibrated
 * probabilities with no output tokens. Only the input is billed, once per request however many questions ride on
 * it, and the free tier allows far more requests a day than the chat models.
 */
class DecisionsClient(
    private val apiKey: String,
    private val http: OkHttpClient,
    private val model: String = MODEL,
    private val url: String = URL,
) : Pilot {
    private val json = Json { ignoreUnknownKeys = true }

    /** The API turned a picture down once (a bad request): the rest of the session asks in text only. */
    @Volatile
    private var picturesRefused = false

    override val takesImages: Boolean get() = !picturesRefused

    override suspend fun decide(input: String, questions: Map<String, PilotQuestion>): PilotReply = decide(input, questions, null)

    override suspend fun decide(input: String, questions: Map<String, PilotQuestion>, image: ByteArray?): PilotReply {
        if (image == null || picturesRefused) return send(input, questions, null)
        return try {
            send(input, questions, image)
        } catch (e: ModelException) {
            // A refused picture must not cost the request (and a refusal would turn the decision model off).
            if (e.status != 400) throw e
            picturesRefused = true
            send(input, questions, null)
        }
    }

    private suspend fun send(input: String, questions: Map<String, PilotQuestion>, image: ByteArray?): PilotReply {
        val body = buildJsonObject {
            put("model", model)
            if (image == null) {
                put("input", input)
            } else {
                // A low resolution is enough to tell an empty page from a full one, at a few hundred tokens.
                putJsonArray("input") {
                    addJsonObject {
                        put("type", "text")
                        put("text", input)
                    }
                    addJsonObject {
                        put("type", "image")
                        put("data", Base64.getEncoder().encodeToString(image))
                        put("mime_type", "image/jpeg")
                        put("resolution", "low")
                    }
                }
            }
            putJsonObject("questions") {
                for ((name, q) in questions) {
                    putJsonObject(name) {
                        put("type", "choice")
                        put("instructions", q.instructions)
                        putJsonObject("criteria") { for ((key, description) in q.options) put(key, description) }
                    }
                }
            }
        }.toString()
        val request = Request.Builder().url(url)
            .header("x-goog-api-key", apiKey)
            .post(body.toRequestBody(JSON))
            .build()
        val started = System.nanoTime()
        return withContext(Dispatchers.IO) {
            try {
                http.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) throw ModelException(response.code, text.take(300))
                    val root = json.parseToJsonElement(text).jsonObject
                    val answers = (root["answers"] as? JsonObject).orEmpty().mapNotNull { (name, value) ->
                        val a = value as? JsonObject ?: return@mapNotNull null
                        val choice = (a["choice"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                        val confidence = (a["confidence"] as? JsonPrimitive)?.doubleOrNull
                            ?: ((a["probabilities"] as? JsonObject)?.get(choice) as? JsonPrimitive)?.doubleOrNull ?: 0.0
                        name to PilotAnswer(choice, confidence)
                    }.toMap()
                    val tokens = ((root["usage"] as? JsonObject)?.get("total_input_tokens") as? JsonPrimitive)?.intOrNull ?: 0
                    PilotReply(answers, tokens, (System.nanoTime() - started) / 1_000_000)
                }
            } catch (e: IOException) {
                throw ModelException(null, "Network error: ${e.message}", failure = ModelFailure.NETWORK)
            }
        }
    }

    companion object {
        const val MODEL = "gemini-decision-2"
        private const val URL = "https://generativelanguage.googleapis.com/v1beta/decisions"
        private val JSON = "application/json".toMediaType()
    }
}
