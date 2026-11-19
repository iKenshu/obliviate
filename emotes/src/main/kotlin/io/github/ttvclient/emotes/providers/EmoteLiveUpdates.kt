package io.github.ttvclient.emotes.providers

import io.github.ttvclient.emotes.EmoteChange
import io.github.ttvclient.emotes.EmoteProvider
import io.github.ttvclient.emotes.EmoteScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * Emotes added or removed on a channel while it is open, from 7TV's EventAPI and BetterTTV's
 * socket (FFZ offers nothing comparable). Two idle sockets, a few small messages a day; each
 * reconnects with backoff, and a failing one never takes the other down.
 */
class EmoteLiveUpdates internal constructor(
    http: OkHttpClient,
    private val seventv: SevenTvClient,
    private val bttv: BttvClient,
) {
    constructor(http: OkHttpClient) : this(http, SevenTvClient(http), BttvClient(http))

    // WebSockets live long: no read timeout, and protocol pings notice a dead connection.
    private val wsHttp = http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).pingInterval(30, TimeUnit.SECONDS).build()

    fun changes(twitchUserId: String, sevenTvSetId: String?): Flow<EmoteChange> = channelFlow {
        if (sevenTvSetId != null) launch {
            reconnecting {
                runSocket(
                    SEVENTV_URL,
                    onOpen = { },
                    onText = { ws, text ->
                        // The server greets first (op 1); subscribe to the channel's set once it has.
                        if (isSevenTvHello(text)) {
                            ws.send("""{"op":35,"d":{"type":"emote_set.update","condition":{"object_id":"$sevenTvSetId"}}}""")
                        }
                        for (c in parseSevenTvDispatch(text, sevenTvSetId)) launch {
                            when (c) {
                                is SevenTvChange.Remove -> send(EmoteChange.Removed(EmoteProvider.SEVENTV, c.id))
                                is SevenTvChange.Add -> {
                                    // The event normally carries the file list; if not, ask for it.
                                    val full = if (c.emote.data != null) c.emote
                                    else runCatching { seventv.emoteData(c.emote.id) }.getOrNull()?.let { c.emote.copy(data = it) }
                                    with(SevenTvClient) { full?.toEmote(EmoteScope.CHANNEL) }?.let { send(EmoteChange.Added(it)) }
                                }
                            }
                        }
                    },
                )
            }
        }
        val key = "twitch:$twitchUserId"
        launch {
            reconnecting {
                runSocket(
                    BTTV_URL,
                    onOpen = { ws -> ws.send("""{"name":"join_channel","data":{"name":"$key"}}""") },
                    onText = { _, text -> parseBttvEvent(text, key, bttv)?.let { trySend(it) } },
                )
            }
        }
    }.buffer(Channel.UNLIMITED)

    /** Suspends until the socket closes or fails. */
    private suspend fun runSocket(url: String, onOpen: (WebSocket) -> Unit, onText: (WebSocket, String) -> Unit) {
        val done = CompletableDeferred<Unit>()
        val ws = wsHttp.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = onOpen(webSocket)
            override fun onMessage(webSocket: WebSocket, text: String) = onText(webSocket, text)
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                done.complete(Unit)
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { done.complete(Unit) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { done.complete(Unit) }
        })
        try { done.await() } finally { ws.cancel() }
    }

    private suspend fun reconnecting(connect: suspend () -> Unit) {
        var backoff = MIN_BACKOFF_MS
        while (true) {
            val started = System.currentTimeMillis()
            try { connect() } catch (e: CancellationException) { throw e } catch (_: Throwable) { }
            // A connection that held for a while was healthy: start the backoff over.
            if (System.currentTimeMillis() - started > HEALTHY_MS) backoff = MIN_BACKOFF_MS
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    private companion object {
        const val SEVENTV_URL = "wss://events.7tv.io/v3"
        const val BTTV_URL = "wss://sockets.betterttv.net/ws"
        const val MIN_BACKOFF_MS = 2_000L
        const val MAX_BACKOFF_MS = 60_000L
        const val HEALTHY_MS = 30_000L
    }
}
