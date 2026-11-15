package io.github.ttvclient.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** A chat message from a VOD, [offsetMs] from the start of the video. */
data class ReplayComment(val offsetMs: Long, val message: ChatMessage)

/**
 * Reads a VOD's chat from gql.twitch.tv, anonymously. Only paging by video offset works without
 * Twitch's integrity token (the `cursor` argument is refused), so each call asks for "the
 * messages around second N" and gets ~50 of them starting at or just before N.
 */
class VodChatClient(
    private val http: OkHttpClient,
    private val clientId: String = WEB_CLIENT_ID,
    private val url: String = GQL_URL,
) {
    suspend fun page(videoId: String, offsetSec: Int, channel: String, roomId: String?): List<ReplayComment> =
        withContext(Dispatchers.IO) {
            val body = buildJsonObject { put("query", query(videoId, offsetSec)) }.toString()
            val req = Request.Builder().url(url).header("Client-ID", clientId).post(body.toRequestBody(JSON)).build()
            val text = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("GQL HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
            parse(text, channel, roomId)
        }

    companion object {
        const val WEB_CLIENT_ID = "kimne78kx3ncx6brgo4mv6wki5h1ko"
        private const val GQL_URL = "https://gql.twitch.tv/gql"
        private val JSON = "application/json".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        private fun query(videoId: String, offsetSec: Int): String {
            // Video IDs are numeric; anything else would break out of the query string.
            require(videoId.all { it.isDigit() }) { "bad video id $videoId" }
            return "{ video(id: \"$videoId\") { comments(contentOffsetSeconds: ${offsetSec.coerceAtLeast(0)}) { edges { node { " +
                "id contentOffsetSeconds createdAt commenter { id login displayName } " +
                "message { userColor userBadges { setID version } fragments { text emote { emoteID } } } } } } } }"
        }

        /** Turns a GQL response into messages, oldest first. Emote fragments become emote ranges. */
        internal fun parse(text: String, channel: String, roomId: String?): List<ReplayComment> {
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse { throw IOException("not JSON: ${text.take(200)}") }
            val video = (root["data"] as? JsonObject)?.get("video") as? JsonObject
                ?: throw IOException("no video: ${text.take(200)}")
            val comments = video["comments"] as? JsonObject
                ?: throw IOException("no comments: ${(root["errors"] ?: text).toString().take(200)}")
            return comments.arr("edges").mapNotNull { (it as? JsonObject)?.obj("node")?.toComment(channel, roomId) }
                .sortedBy { it.offsetMs }
        }

        private fun JsonObject.toComment(channel: String, roomId: String?): ReplayComment? {
            val id = str("id") ?: return null
            val offset = (this["contentOffsetSeconds"] as? JsonPrimitive)?.intOrNull ?: return null
            // Deleted accounts come back with a null commenter.
            val user = obj("commenter")
            val login = user?.str("login") ?: return null
            val msg = obj("message") ?: return null
            val sb = StringBuilder()
            val emotes = ArrayList<TwitchEmoteRange>()
            for (f in msg.arr("fragments")) {
                val frag = f as? JsonObject ?: continue
                val t = frag.str("text").orEmpty()
                val emoteId = frag.obj("emote")?.str("emoteID")
                if (emoteId != null && t.isNotEmpty()) emotes += TwitchEmoteRange(emoteId, sb.length, sb.length + t.length)
                sb.append(t)
            }
            var body = sb.toString()
            // Replay keeps /me messages as plain text with the ACTION wrapper.
            val action = body.startsWith("\u0001ACTION ")
            if (action) {
                val shift = "\u0001ACTION ".length
                body = body.removePrefix("\u0001ACTION ").removeSuffix("\u0001")
                for (i in emotes.indices) emotes[i] = emotes[i].let { it.copy(start = it.start - shift, endExclusive = it.endExclusive - shift) }
                emotes.removeAll { it.start < 0 || it.endExclusive > body.length }
            }
            return ReplayComment(
                offsetMs = offset * 1000L,
                message = ChatMessage(
                    id = id,
                    channel = channel,
                    roomId = roomId,
                    userId = user.str("id"),
                    login = login,
                    displayName = user.str("displayName")?.takeIf { it.isNotEmpty() } ?: login,
                    color = msg.str("userColor")?.takeIf { it.isNotEmpty() },
                    text = body,
                    isAction = action,
                    badges = msg.arr("userBadges").mapNotNull { b ->
                        val o = b as? JsonObject ?: return@mapNotNull null
                        Badge(o.str("setID") ?: return@mapNotNull null, o.str("version").orEmpty())
                    },
                    twitchEmotes = emotes,
                    timestampMs = 0,
                ),
            )
        }

        private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.obj(k: String) = this[k] as? JsonObject
        private fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty()
    }
}

/**
 * Plays a VOD's chat in step with the video: messages come out as [ChatEvent.Message] when the
 * player passes their offset. A jump in [positionMs] (seek) clears the chat and refills it with
 * the last few seconds before the new position, as if the viewer had been there all along.
 *
 * [fetch] returns the page "around second N" (see [VodChatClient.page]).
 */
class VodChatReplay(
    private val channel: String,
    private val roomId: String,
    private val fetch: suspend (offsetSec: Int) -> List<ReplayComment>,
    private val tickMs: Long = 250,
) {
    fun events(positionMs: StateFlow<Long>): Flow<ChatEvent> = flow {
        emit(ChatEvent.RoomState(channel, roomId))
        emit(ChatEvent.Joined)
        val pending = ArrayDeque<ReplayComment>()
        val seen = LinkedHashSet<String>()
        /** Second the next page starts at; null = (re)start from the playhead. */
        var next: Int? = null
        /** Pages in a row that brought nothing new; past the end of the chat this keeps growing. */
        var stale = 0
        var lastPos = -1L
        var retryAt = 0L
        var clock = 0L

        while (true) {
            val pos = positionMs.value
            val seeked = lastPos >= 0 && (pos < lastPos - SEEK_BACK_MS || pos > lastPos + SEEK_FORWARD_MS)
            if (seeked) {
                pending.clear(); seen.clear(); next = null; stale = 0; retryAt = 0
                emit(ChatEvent.ClearChat(null))
            }
            lastPos = pos

            // Keep some chat ahead of the playhead. A few pages per tick at most.
            var fetches = 0
            while (stale < MAX_STALE && clock >= retryAt && fetches < MAX_FETCHES_PER_TICK) {
                val haveUntil = pending.lastOrNull()?.offsetMs ?: -1
                if (next != null && haveUntil > pos + PREFETCH_MS) break
                val from = next ?: ((pos / 1000).toInt() - BACKLOG_SEC).coerceAtLeast(0)
                val page = try {
                    fetch(from)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    emit(ChatEvent.Disconnected(e.message ?: e.toString(), RETRY_MS))
                    retryAt = clock + RETRY_MS
                    break
                }
                fetches++
                val newOnes = page.filter { seen.add(it.message.id) }
                while (seen.size > MAX_SEEN) seen.remove(seen.first())
                pending.addAll(newOnes)
                stale = if (newOnes.isEmpty()) stale + 1 else 0
                val last = page.lastOrNull()?.let { (it.offsetMs / 1000).toInt() }
                // Pages start at or just before the requested second, so asking again at the last
                // second seen continues the chat. If that doesn't move forward (a whole page in
                // one busy second, or the end of the chat), step one second.
                next = if (last != null && last > from) last else from + 1
            }

            // After a start, seek or stall many messages are due at once: show only the newest.
            val due = pending.count { it.offsetMs <= pos }
            repeat((due - BACKLOG_MESSAGES).coerceAtLeast(0)) { pending.removeFirst() }
            while (pending.isNotEmpty() && pending.first().offsetMs <= pos) {
                emit(ChatEvent.Message(pending.removeFirst().message))
            }
            delay(tickMs)
            clock += tickMs
        }
    }

    private companion object {
        const val SEEK_BACK_MS = 3_000L
        const val SEEK_FORWARD_MS = 15_000L
        const val PREFETCH_MS = 20_000L
        const val BACKLOG_SEC = 10
        const val BACKLOG_MESSAGES = 40
        const val RETRY_MS = 3_000L
        const val MAX_SEEN = 4_000
        /** Past the last message every page is old news; stop asking until the next seek. */
        const val MAX_STALE = 5
        const val MAX_FETCHES_PER_TICK = 3
    }
}
