package io.github.ttvclient.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Chat history from the community recent-messages service (the same one Chatterino uses), so a
 * channel opens with its last lines instead of an empty list. Lines come back as raw IRC, oldest first.
 */
class RecentMessages(
    private val http: OkHttpClient,
    private val baseUrl: String = DEFAULT_URL,
) {
    suspend fun fetch(channel: String, limit: Int = 50): List<ChatMessage> {
        val chan = channel.lowercase().removePrefix("#")
        val body = withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url("$baseUrl/$chan?limit=$limit").build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                r.body?.string()
            }
        } ?: return emptyList()
        return parse(body)
    }

    companion object {
        const val DEFAULT_URL = "https://recent-messages.robotty.de/api/v2/recent-messages"

        /** Only chat lines and notices become messages; moderation lines in the history are ignored. */
        internal fun parse(body: String): List<ChatMessage> {
            val lines = Json.parseToJsonElement(body).jsonObject["messages"]?.jsonArray ?: return emptyList()
            return lines.mapNotNull { el ->
                val irc = IrcMessage.parse(el.jsonPrimitive.content) ?: return@mapNotNull null
                if (irc.command == "PRIVMSG" || irc.command == "USERNOTICE") ChatMessage.fromIrc(irc) else null
            }
        }
    }
}
