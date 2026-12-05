package io.github.ttvclient.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

sealed interface YouTubeEvent {
    data object Live : YouTubeEvent
    data object Offline : YouTubeEvent
    data object Failed : YouTubeEvent
    data class Message(val id: String, val authorId: String, val author: String, val text: String) : YouTubeEvent
    data class Deleted(val id: String) : YouTubeEvent
    data class AuthorRemoved(val authorId: String) : YouTubeEvent
}

/**
 * Reads a YouTube live chat the way youtube.com's own pop-out does: no API key, no sign-in, no
 * quota, and no promise that the page shape stays the same.
 */
class YouTubeChat(private val http: OkHttpClient, private val baseUrl: String = "https://www.youtube.com") {

    /** Follows [handle]'s live chat, waiting for the next stream while the channel is offline. Never completes. */
    fun watch(handle: String): Flow<YouTubeEvent> = flow {
        // A reconnect replays the backlog, and a repeated id would crash the keyed chat list.
        val seen = LinkedHashSet<String>()
        while (true) {
            var wait = OFFLINE_RETRY_MS
            try {
                val session = open(handle)
                if (session == null) {
                    emit(YouTubeEvent.Offline)
                } else {
                    var continuation: String? = session.continuation
                    var first = true
                    while (continuation != null) {
                        val page = poll(continuation, session.clientVersion) ?: break
                        if (first) emit(YouTubeEvent.Live)
                        // The first page is the whole backlog; only its tail belongs next to live chat.
                        for (e in if (first) page.events.takeLast(BACKLOG) else page.events) {
                            if (e is YouTubeEvent.Message) {
                                if (!seen.add(e.id)) continue
                                if (seen.size > SEEN_IDS) seen.remove(seen.first())
                            }
                            emit(e)
                        }
                        first = false
                        continuation = page.continuation
                        delay(POLL_MS)
                    }
                    emit(YouTubeEvent.Offline)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emit(YouTubeEvent.Failed)
                wait = ERROR_RETRY_MS
            }
            delay(wait)
        }
    }.distinctUntilChanged { a, b -> a == b && a !is YouTubeEvent.Message }

    private suspend fun open(handle: String): Session? {
        val live = "$baseUrl/".toHttpUrl().newBuilder().addPathSegment(handle).addPathSegment("live").build()
        val videoId = liveVideoId(get(live.toString())) ?: return null
        return session(get("$baseUrl/live_chat?is_popout=1&v=$videoId"))
    }

    private suspend fun get(url: String): String =
        call(Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Accept-Language", "en").build())

    private suspend fun poll(continuation: String, clientVersion: String): Page? {
        val body = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", "WEB")
                    put("clientVersion", clientVersion)
                }
            }
            put("continuation", continuation)
        }.toString()
        val request = Request.Builder().url("$baseUrl/youtubei/v1/live_chat/get_live_chat?prettyPrint=false")
            .header("User-Agent", USER_AGENT)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return page(call(request))
    }

    private suspend fun call(request: Request): String = withContext(Dispatchers.IO) {
        http.newCall(request).execute().use {
            check(it.isSuccessful) { "YouTube HTTP ${it.code}" }
            it.body!!.string()
        }
    }

    internal data class Session(val continuation: String, val clientVersion: String)
    internal data class Page(val events: List<YouTubeEvent>, val continuation: String?)

    companion object {
        private const val POLL_MS = 3_000L
        private const val OFFLINE_RETRY_MS = 60_000L
        private const val ERROR_RETRY_MS = 15_000L
        private const val BACKLOG = 15
        private const val SEEN_IDS = 500
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36"

        private val HANDLE = Regex("""@[\p{L}\p{M}\p{N}._-]{1,100}""")
        private val CANONICAL_WATCH = Regex("""<link rel="canonical" href="https://www\.youtube\.com/watch\?v=([\w-]{11})">""")
        private val INITIAL_DATA = Regex("""(?:var ytInitialData|window\["ytInitialData"])\s*=\s*""")
        private val CLIENT_VERSION = Regex(""""INNERTUBE_CLIENT_VERSION":"([^"]+)"""")

        /** `@handle` from what the viewer typed (a handle with or without `@`, or a channel URL); null if neither. */
        fun handle(input: String): String? {
            val name = input.trim().substringAfter("youtube.com/").substringBefore('/').substringBefore('?')
            return ("@" + name.removePrefix("@")).takeIf { HANDLE.matches(it) }
        }

        internal fun liveVideoId(html: String): String? = CANONICAL_WATCH.find(html)?.groupValues?.get(1)

        /** Null when the video has no open chat. */
        internal fun session(html: String): Session? {
            val version = CLIENT_VERSION.find(html)?.groupValues?.get(1) ?: return null
            val start = INITIAL_DATA.find(html)?.range?.last?.plus(1) ?: return null
            val end = html.indexOf(";</script>", start).takeIf { it > start } ?: return null
            val renderer = Json.parseToJsonElement(html.substring(start, end))["contents"]["liveChatRenderer"] ?: return null
            // The menu is [Top chat, Live chat]; Live chat is unfiltered, like Twitch's.
            val unfiltered = renderer["header"]["liveChatHeaderRenderer"]["viewSelector"]["sortFilterSubMenuRenderer"]["subMenuItems"]
                .items().getOrNull(1)["continuation"]["reloadContinuationData"]["continuation"].string()
            val continuation = unfiltered ?: nextContinuation(renderer) ?: return null
            return Session(continuation, version)
        }

        /** Null once the chat has ended. */
        internal fun page(body: String): Page? {
            val chat = Json.parseToJsonElement(body)["continuationContents"]["liveChatContinuation"] ?: return null
            return Page(chat["actions"].items().mapNotNull(::event), nextContinuation(chat))
        }

        private fun nextContinuation(chat: JsonElement?): String? =
            (chat["continuations"].items().firstOrNull() as? JsonObject)?.values?.firstNotNullOfOrNull { it["continuation"].string() }

        private fun event(action: JsonElement): YouTubeEvent? {
            action["addChatItemAction"]["item"]["liveChatTextMessageRenderer"]?.let { m ->
                val text = m["message"]["runs"].items().joinToString("") { run ->
                    run["text"].string() ?: run["emoji"]?.let(::emoji).orEmpty()
                }.trim()
                if (text.isEmpty()) return null
                return YouTubeEvent.Message(
                    id = m["id"].string() ?: return null,
                    authorId = m["authorExternalChannelId"].string() ?: return null,
                    author = m["authorName"]["simpleText"].string()?.removePrefix("@") ?: return null,
                    text = text,
                )
            }
            // Moderation: a removed message or a banned viewer must disappear here too.
            for (key in listOf("removeChatItemAction", "markChatItemAsDeletedAction")) {
                action[key]["targetItemId"].string()?.let { return YouTubeEvent.Deleted(it) }
            }
            for (key in listOf("removeChatItemByAuthorAction", "markChatItemsByAuthorAsDeletedAction")) {
                action[key]["externalChannelId"].string()?.let { return YouTubeEvent.AuthorRemoved(it) }
            }
            return null
        }

        /** Unicode emoji carry the character as their id; a channel's own emotes only have a `:name:` shortcut. */
        private fun emoji(e: JsonElement): String? =
            if ((e["isCustomEmoji"] as? JsonPrimitive)?.contentOrNull == "true") e["shortcuts"].items().lastOrNull().string()
            else e["emojiId"].string()

        private operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
        private fun JsonElement?.items(): List<JsonElement> = (this as? JsonArray).orEmpty()
        private fun JsonElement?.string(): String? = (this as? JsonPrimitive)?.contentOrNull
    }
}
