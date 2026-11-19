package io.github.ttvclient.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.time.Instant

/** The message a moderator pinned in a channel's chat. [color] is the sender's `#RRGGBB`, if any. */
data class PinnedMessage(
    val sender: String,
    val color: String?,
    val text: String,
    val pinnedBy: String?,
)

/**
 * The pinned chat message, readable by any viewer. Helix `/chat/pins` is moderator-only, so this uses
 * the public GQL endpoint for the current pin and the public `pinned-chat-updates-v1` PubSub topic as a
 * change signal: any event there just triggers a refetch, so we never parse PubSub payloads.
 */
class PinnedMessages(
    private val http: OkHttpClient,
    private val gqlUrl: String = GQL_URL,
    private val pubsubUrl: String = PUBSUB_URL,
) {
    /** Emits the current pin (null when none) and again on every change. Failures yield null, never throw. */
    fun watch(login: String, roomId: String): Flow<PinnedMessage?> = channelFlow {
        val refetch = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
        refetch.trySend(Unit)
        launch {
            while (true) {
                try {
                    signals(roomId).collect { refetch.trySend(Unit) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                delay(RECONNECT_MS)
            }
        }
        for (ignored in refetch) {
            send(try { fetch(login) } catch (e: CancellationException) { throw e } catch (_: Exception) { null })
        }
    }.distinctUntilChanged()

    suspend fun fetch(login: String): PinnedMessage? {
        val query = buildJsonObject {
            put("query", "{ channel(name:\"${login.lowercase().filter { it.isLetterOrDigit() || it == '_' }}\") { pinnedChatMessages { edges { node { endsAt pinnedBy { displayName } pinnedMessage { sender { displayName chatColor } content { text } } } } } } }")
        }.toString()
        val body = withContext(Dispatchers.IO) {
            val req = Request.Builder().url(gqlUrl)
                .header("Client-ID", CLIENT_ID)
                .post(query.toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(req).execute().use { if (it.isSuccessful) it.body?.string() else null }
        } ?: return null
        return parse(body)
    }

    private fun signals(roomId: String): Flow<Unit> = callbackFlow {
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val listen = buildJsonObject {
                    put("type", "LISTEN")
                    put("nonce", "pin")
                    putJsonObject("data") { putJsonArray("topics") { add(JsonPrimitive("pinned-chat-updates-v1.$roomId")) } }
                }
                webSocket.send(listen.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val type = runCatching { Json.parseToJsonElement(text).jsonObject["type"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                when (type) {
                    "MESSAGE" -> trySendBlocking(Unit)
                    "RECONNECT" -> webSocket.close(1000, "reconnect")
                }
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
                delay(PING_MS)
                ws.send("""{"type":"PING"}""")
            }
        }
        awaitClose { pinger.cancel(); ws.cancel() }
    }

    companion object {
        const val GQL_URL = "https://gql.twitch.tv/gql"
        const val PUBSUB_URL = "wss://pubsub-edge.twitch.tv/v1"
        /** The public web client's ID, the same one the player uses. */
        private const val CLIENT_ID = "kimne78kx3ncx6brgo4mv6wki5h1ko"
        private const val PING_MS = 240_000L
        private const val RECONNECT_MS = 5_000L

        /** First non-expired pin in a GQL response, or null. */
        internal fun parse(body: String, now: Instant = Instant.now()): PinnedMessage? {
            val edges = Json.parseToJsonElement(body).jsonObject["data"]?.jsonObject
                ?.get("channel")?.takeIf { it is JsonObject }?.jsonObject
                ?.get("pinnedChatMessages")?.takeIf { it is JsonObject }?.jsonObject
                ?.get("edges")?.jsonArray ?: return null
            for (edge in edges) {
                val node = edge.jsonObject["node"]?.takeIf { it is JsonObject }?.jsonObject ?: continue
                val ends = node["endsAt"]?.jsonPrimitive?.contentOrNull
                if (ends != null && runCatching { Instant.parse(ends).isBefore(now) }.getOrDefault(false)) continue
                val msg = node["pinnedMessage"]?.takeIf { it is JsonObject }?.jsonObject ?: continue
                val text = msg["content"]?.takeIf { it is JsonObject }?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                if (text.isNullOrBlank()) continue
                val sender = msg["sender"]?.takeIf { it is JsonObject }?.jsonObject
                return PinnedMessage(
                    sender = sender?.get("displayName")?.jsonPrimitive?.contentOrNull ?: "",
                    color = sender?.get("chatColor")?.jsonPrimitive?.contentOrNull,
                    text = text,
                    pinnedBy = node["pinnedBy"]?.takeIf { it is JsonObject }?.jsonObject
                        ?.get("displayName")?.jsonPrimitive?.contentOrNull,
                )
            }
            return null
        }
    }
}
