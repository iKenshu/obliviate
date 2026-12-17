package io.github.ttvclient.api

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class LiveEventsTest {
    private fun msg(topic: String, inner: String) =
        """{"type":"MESSAGE","data":{"topic":"$topic","message":${kotlinx.serialization.json.JsonPrimitive(inner)}}}"""

    @Test fun `stream up and down parse, view counts and other topics do not`() {
        assertEquals(LiveEvent("7", true), LiveEvents.parse(msg("video-playback-by-id.7", """{"type":"stream-up","server_time":1.0,"play_delay":0}""")))
        assertEquals(LiveEvent("7", false), LiveEvents.parse(msg("video-playback-by-id.7", """{"type":"stream-down","server_time":1.0}""")))
        assertNull(LiveEvents.parse(msg("video-playback-by-id.7", """{"type":"viewcount","viewers":5}""")))
        assertNull(LiveEvents.parse(msg("polls.7", """{"type":"stream-up"}""")))
        assertNull(LiveEvents.parse("""{"type":"PONG"}"""))
        assertNull(LiveEvents.parse("not json"))
    }

    @Test fun `ids are split over sockets of 50 topics and events come through`() = runBlocking {
        val server = MockWebServer()
        val listens = CopyOnWriteArrayList<String>()
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                listens += text
                if (text.contains("video-playback-by-id.3\"")) webSocket.send(msg("video-playback-by-id.3", """{"type":"stream-up"}"""))
            }
        }))
        server.enqueue(MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                listens += text
                if (text.contains("video-playback-by-id.3\"")) webSocket.send(msg("video-playback-by-id.3", """{"type":"stream-up"}"""))
            }
        }))
        server.start()
        try {
            val events = LiveEvents(OkHttpClient(), server.url("/v1").toString().replace("http", "ws"))
            val ids = (1..60).map { it.toString() }
            val first = withTimeout(10_000) { events.watch(ids).first() }
            assertEquals(LiveEvent("3", true), first)
            withTimeout(5_000) { while (listens.size < 2) kotlinx.coroutines.delay(20) }
            val counts = listens.map { Regex("video-playback-by-id").findAll(it).count() }.sorted()
            assertEquals(listOf(10, 50), counts)
        } finally {
            server.shutdown()
        }
    }

    @Test fun `offer respects the cooldown and keeps the poll from repeating it`() {
        val a = LiveChannel("1", "a", "A", "", "", 0, "", "")
        val alerts = LiveAlerts(cooldownMs = 1000)
        assertTrue(alerts.offer(a, 0))
        assertEquals(false, alerts.offer(a, 500))
        assertTrue(alerts.offer(a, 2000))
        assertEquals(emptyList<LiveChannel>(), alerts.update(listOf(a), 3000))
    }

    @Test
    fun raidOnlyFiresOnGo() {
        fun frame(type: String) = """{"type":"MESSAGE","data":{"topic":"raid.1","message":"{\"type\":\"$type\",\"raid\":{\"target_login\":\"abc\",\"target_display_name\":\"Abc\",\"target_profile_image\":\"https://x/a-%s.png\"}}"}}"""
        assertEquals(Raid("abc", "Abc", "https://x/a-70x70.png"), LiveEvents.parseRaid(frame("raid_go_v2")))
        assertNull(LiveEvents.parseRaid(frame("raid_update_v2")))
        assertNull(LiveEvents.parseRaid("""{"type":"RESPONSE","error":""}"""))
    }
}

