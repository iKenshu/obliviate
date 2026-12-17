package io.github.ttvclient.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** A channel went live ([live] true, "stream-up") or offline ("stream-down"). */
data class LiveEvent(val channelId: String, val live: Boolean)

/** The watched channel is sending its viewers to [targetLogin] right now. */
data class Raid(val targetLogin: String, val targetName: String, val targetAvatar: String?)

/**
 * Instant "went live" signals for many channels over Twitch's public PubSub topic
 * `video-playback-by-id.<id>`, which needs no login. A connection takes 50 topics, so the ids are
 * split over several sockets. Each socket reconnects by itself; the flow ends only when cancelled.
 */
class LiveEvents(
    private val http: OkHttpClient,
    private val pubsubUrl: String = PUBSUB_URL,
    private val reconnectMs: Long = 5_000L,
    private val pingMs: Long = 240_000L,
) {
    fun watch(channelIds: Collection<String>): Flow<LiveEvent> = channelFlow {
        for (chunk in channelIds.distinct().chunked(TOPICS_PER_SOCKET)) {
            launch { reconnecting(listenMessage(chunk), ::parse).collect { send(it) } }
        }
    }

    /** Raids leaving [channelId], from the public topic `raid.<id>`. */
    fun raids(channelId: String): Flow<Raid> = reconnecting(listenMessage(listOf("$RAID_TOPIC$channelId"), prefix = ""), ::parseRaid)

    private fun <T : Any> reconnecting(listen: String, parse: (String) -> T?): Flow<T> = flow {
        while (true) {
            try {
                emitAll(socket(listen, parse))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            delay(reconnectMs)
        }
    }

    private fun <T : Any> socket(listen: String, parse: (String) -> T?): Flow<T> = callbackFlow {
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(listen)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (isReconnect(text)) { webSocket.close(1000, "reconnect"); return }
                parse(text)?.let { trySendBlocking(it) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(t)
            }
        }
        val ws = http.newWebSocket(Request.Builder().url(pubsubUrl).build(), listener)
        val pinger = launch {
            while (true) {
                delay(pingMs)
                ws.send("""{"type":"PING"}""")
            }
        }
        awaitClose { pinger.cancel(); ws.cancel() }
    }

    companion object {
        const val PUBSUB_URL = "wss://pubsub-edge.twitch.tv/v1"
        const val TOPICS_PER_SOCKET = 50
        private const val TOPIC = "video-playback-by-id."

        private const val RAID_TOPIC = "raid."

        internal fun listenMessage(ids: List<String>, prefix: String = TOPIC): String = buildJsonObject {
            put("type", "LISTEN")
            put("nonce", "live")
            putJsonObject("data") { putJsonArray("topics") { ids.forEach { add(JsonPrimitive("$prefix$it")) } } }
        }.toString()

        internal fun isReconnect(text: String): Boolean =
            runCatching { Json.parseToJsonElement(text).jsonObject["type"]?.jsonPrimitive?.contentOrNull == "RECONNECT" }
                .getOrDefault(false)

        /** Only `raid_go_v2`: the earlier `raid_update_v2` can still be cancelled. */
        internal fun parseRaid(text: String): Raid? = runCatching {
            val data = Json.parseToJsonElement(text).jsonObject["data"] as? JsonObject ?: return null
            if (data["topic"]?.jsonPrimitive?.contentOrNull?.startsWith(RAID_TOPIC) != true) return null
            val inner = Json.parseToJsonElement(data["message"]?.jsonPrimitive?.contentOrNull ?: return null).jsonObject
            if (inner["type"]?.jsonPrimitive?.contentOrNull != "raid_go_v2") return null
            val raid = inner["raid"] as? JsonObject ?: return null
            fun field(name: String) = raid[name]?.jsonPrimitive?.contentOrNull
            val login = field("target_login") ?: return null
            Raid(login, field("target_display_name") ?: login, field("target_profile_image")?.replace("%s", "70x70"))
        }.getOrNull()

        internal fun parse(text: String): LiveEvent? = runCatching {
            val root = Json.parseToJsonElement(text).jsonObject
            if (root["type"]?.jsonPrimitive?.contentOrNull != "MESSAGE") return null
            val data = root["data"] as? JsonObject ?: return null
            val topic = data["topic"]?.jsonPrimitive?.contentOrNull ?: return null
            if (!topic.startsWith(TOPIC)) return null
            val inner = Json.parseToJsonElement(data["message"]?.jsonPrimitive?.contentOrNull ?: return null).jsonObject
            val live = when (inner["type"]?.jsonPrimitive?.contentOrNull) {
                "stream-up" -> true
                "stream-down" -> false
                else -> return null
            }
            LiveEvent(topic.removePrefix(TOPIC), live)
        }.getOrNull()
    }
}
