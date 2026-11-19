package io.github.ttvclient.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlin.random.Random

sealed interface ChatEvent {
    data object Connecting : ChatEvent
    data object Joined : ChatEvent
    data class Disconnected(val reason: String, val retryInMs: Long) : ChatEvent
    /** ROOMSTATE gives us the broadcaster's Twitch ID without needing Helix/auth. */
    data class RoomState(val channel: String, val roomId: String) : ChatEvent
    data class Message(val message: ChatMessage) : ChatEvent
    data class Notice(val text: String) : ChatEvent
    /** User timed out/banned ([userId] set) or whole chat cleared ([userId] null). */
    data class ClearChat(val userId: String?) : ChatEvent
    data class ClearMessage(val messageId: String) : ChatEvent
}

/**
 * Read-only Twitch chat over IRC-on-WebSocket. Uses the anonymous `justinfan` login,
 * which needs no OAuth. Reconnects with exponential backoff until the collector cancels.
 *
 * Writing to chat later needs a real `PASS oauth:<token>` with the `chat:edit` scope.
 */
class TwitchChatClient(
    private val http: OkHttpClient,
    private val url: String = DEFAULT_URL,
    /** Optional backlog shown once when the channel opens (see [RecentMessages]). */
    private val history: (suspend (channel: String) -> List<ChatMessage>)? = null,
) {
    fun connect(channel: String): Flow<ChatEvent> = channelFlow {
        val chan = channel.lowercase().removePrefix("#")
        var attempt = 0
        send(ChatEvent.Connecting)
        // Best effort and bounded: a slow or failing history service must not delay live chat.
        history?.let { load ->
            val old = try { withTimeoutOrNull(HISTORY_TIMEOUT_MS) { load(chan) } } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            old?.forEach { send(ChatEvent.Message(it)) }
        }
        while (true) {
            send(ChatEvent.Connecting)
            var reason = "closed"
            session(chan).collect { item ->
                when (item) {
                    is SessionEvent -> {
                        if (item.event is ChatEvent.Joined) attempt = 0
                        send(item.event)
                    }
                    is SessionEnd -> reason = item.reason
                }
            }
            val wait = backoffMs(attempt++)
            send(ChatEvent.Disconnected(reason, wait))
            delay(wait)
        }
    }

    private sealed interface SessionItem
    private data class SessionEvent(val event: ChatEvent) : SessionItem
    private data class SessionEnd(val reason: String) : SessionItem

    private fun session(chan: String): Flow<SessionItem> = callbackFlow {
        val closed = CompletableDeferred<Unit>()
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("CAP REQ :twitch.tv/tags twitch.tv/commands")
                webSocket.send("PASS SCHMOOPIIE")
                webSocket.send("NICK justinfan${Random.nextInt(10_000, 99_999)}")
                webSocket.send("JOIN #$chan")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                // One frame may carry several \r\n-separated lines.
                for (line in text.split("\r\n")) {
                    val msg = IrcMessage.parse(line) ?: continue
                    when (msg.command) {
                        "PING" -> webSocket.send("PONG :${msg.trailing ?: "tmi.twitch.tv"}")
                        "RECONNECT" -> webSocket.close(1000, "server requested reconnect")
                        else -> map(msg)?.let { trySendBlocking(SessionEvent(it)) }
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                end("closing $code $reason")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = end("closed $code $reason")

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                end("failure: ${t.javaClass.simpleName}: ${t.message}")

            private fun end(reason: String) {
                if (closed.complete(Unit)) {
                    trySendBlocking(SessionEnd(reason))
                    channel.close()
                }
            }
        }
        val ws = http.newWebSocket(Request.Builder().url(url).build(), listener)
        awaitClose { ws.cancel() }
    }

    private fun map(msg: IrcMessage): ChatEvent? = when (msg.command) {
        "PRIVMSG", "USERNOTICE" -> ChatMessage.fromIrc(msg)?.let { ChatEvent.Message(it) }
        "ROOMSTATE" -> msg.tags["room-id"]?.let {
            ChatEvent.RoomState(msg.params.firstOrNull()?.removePrefix("#").orEmpty(), it)
        }
        "JOIN" -> ChatEvent.Joined
        "NOTICE" -> ChatEvent.Notice(msg.trailing.orEmpty())
        "CLEARCHAT" -> ChatEvent.ClearChat(msg.tags["target-user-id"])
        "CLEARMSG" -> msg.tags["target-msg-id"]?.let { ChatEvent.ClearMessage(it) }
        else -> null
    }

    companion object {
        const val DEFAULT_URL = "wss://irc-ws.chat.twitch.tv:443"
        private const val HISTORY_TIMEOUT_MS = 4_000L

        internal fun backoffMs(attempt: Int): Long =
            (1_000L shl attempt.coerceAtMost(5)).coerceAtMost(30_000L) + Random.nextLong(0, 500)
    }
}
