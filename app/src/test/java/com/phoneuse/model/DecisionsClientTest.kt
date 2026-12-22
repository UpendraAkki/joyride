package com.phoneuse.model

import com.phoneuse.agent.PilotQuestion
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class DecisionsClientTest {
    private val server = MockWebServer().apply { start() }
    private val client = DecisionsClient("k", OkHttpClient(), url = server.url("/decisions").toString())
    private val questions = mapOf("q" to PilotQuestion("Which?", mapOf("a" to "A", "b" to "B")))
    private val answer = """{"answers":{"q":{"choice":"a","confidence":0.9}},"usage":{"total_input_tokens":300}}"""

    @After fun stop() = server.shutdown()

    private fun body() = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject

    @Test fun aPictureGoesBesideTheTextAtLowResolution() = runTest {
        server.enqueue(MockResponse().setBody(answer))
        val reply = client.decide("the screen", questions, byteArrayOf(1, 2, 3))
        assertEquals("a", reply.answers.getValue("q").choice)
        val input = body()["input"]!!.jsonArray
        assertEquals("the screen", input[0].jsonObject["text"]!!.jsonPrimitive.content)
        val image = input[1].jsonObject
        assertEquals("image", image["type"]!!.jsonPrimitive.content)
        assertEquals("image/jpeg", image["mime_type"]!!.jsonPrimitive.content)
        assertEquals("low", image["resolution"]!!.jsonPrimitive.content)
        assertEquals(listOf<Byte>(1, 2, 3), Base64.getDecoder().decode(image["data"]!!.jsonPrimitive.content).toList())
    }

    @Test fun aRefusedPictureIsAskedAgainInTextAndNotSentAgain() = runTest {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"bad input"}"""))
        server.enqueue(MockResponse().setBody(answer))
        server.enqueue(MockResponse().setBody(answer))
        assertEquals("a", client.decide("the screen", questions, byteArrayOf(1)).answers.getValue("q").choice)
        assertTrue(body()["input"] is JsonArray)
        assertEquals(JsonPrimitive("the screen"), body()["input"])
        client.decide("next", questions, byteArrayOf(1))
        assertEquals(JsonPrimitive("next"), body()["input"])
    }

    @Test fun withoutAPictureTheInputStaysText() = runTest {
        server.enqueue(MockResponse().setBody(answer))
        client.decide("plain", questions)
        val body: JsonObject = body()
        assertEquals(JsonPrimitive("plain"), body["input"])
    }
}
