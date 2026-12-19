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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Google's Decisions API (Gemini Decision models): typed questions over one shared input, answered as calibrated
 * probabilities with no output tokens. Only the input is billed, once per request however many questions ride on
 * it, and the free tier allows far more requests a day than the chat models.
 */
class DecisionsClient(
    private val apiKey: String,
    private val http: OkHttpClient,
    private val model: String = MODEL,
) : Pilot {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun decide(input: String, questions: Map<String, PilotQuestion>): PilotReply {
        val body = buildJsonObject {
            put("model", model)
            put("input", input)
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
        val request = Request.Builder().url(URL)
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
