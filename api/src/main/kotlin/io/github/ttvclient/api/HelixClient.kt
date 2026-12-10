package io.github.ttvclient.api

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

data class LiveChannel(
    val userId: String,
    val login: String,
    val displayName: String,
    val title: String,
    val gameName: String,
    val viewerCount: Int,
    val startedAt: String,
    /** Template with {width} and {height}; see [thumbnail]. */
    val thumbnailTemplate: String,
    val profileImageUrl: String? = null,
) {
    fun thumbnail(width: Int, height: Int): String =
        thumbnailTemplate.replace("{width}", width.toString()).replace("{height}", height.toString())
}

data class FollowedChannel(
    val userId: String,
    val login: String,
    val displayName: String,
    val profileImageUrl: String? = null,
)

data class ChannelHit(
    val userId: String,
    val login: String,
    val displayName: String,
    val profileImageUrl: String?,
    val isLive: Boolean,
    /** Current game while live, otherwise the last one streamed. */
    val gameName: String,
    val title: String,
)

data class Video(
    val id: String,
    val userId: String,
    val title: String,
    /** "archive" (past broadcast), "highlight" or "upload". */
    val type: String,
    /** ISO-8601 UTC. */
    val createdAt: String,
    val durationSec: Int,
    val viewCount: Int,
    /** Template with %{width} and %{height}; empty while the broadcast is still live. */
    val thumbnailTemplate: String,
) {
    fun thumbnail(width: Int, height: Int): String? = thumbnailTemplate.takeIf { it.isNotEmpty() }
        ?.replace("%{width}", width.toString())?.replace("%{height}", height.toString())

    companion object {
        /** Helix durations look like "3h2m1s", "12m5s" or "40s". */
        fun parseDuration(s: String): Int =
            Regex("""(\d+)([hms])""").findAll(s).sumOf { m ->
                val n = m.groupValues[1].toInt()
                when (m.groupValues[2]) { "h" -> n * 3600; "m" -> n * 60; else -> n }
            }
    }
}

/** A game or category. [boxArtTemplate] has {width} and {height}; see [boxArt]. */
data class Category(val id: String, val name: String, val boxArtTemplate: String) {
    fun boxArt(width: Int, height: Int): String =
        boxArtTemplate.replace("{width}", width.toString()).replace("{height}", height.toString())
}

/** One chat badge image. [urls] are 1x, 2x and 4x (18, 36 and 72 px). */
data class ChatBadge(val key: String, val title: String, val urls: List<String>)

/** Twitch's verdict on a sent chat message: [dropReason] says why it was refused, when it was. */
data class ChatSendResult(val sent: Boolean, val dropReason: String?)

data class UserProfile(val displayName: String, val avatar: String?)

/** Followed channels split for the TV: live ones (most viewers first), then the rest A–Z. */
data class Following(val live: List<LiveChannel>, val offline: List<FollowedChannel>)

/** The Helix calls the app needs, all as the signed-in user. Needs `user:read:follows`, plus `user:write:chat` to send. */
class HelixClient(
    private val http: OkHttpClient,
    private val clientId: String,
    private val session: TwitchSession,
    private val baseUrl: String = "https://api.twitch.tv/helix",
    /** 100 per page; caps very large follow lists. */
    private val maxPages: Int = 20,
) {

    suspend fun following(): Following = session.authorized { account ->
        val live = pages(account, "streams/followed", "user_id" to account.userId).map { it.toLive() }
        val liveIds = live.mapTo(HashSet()) { it.userId }
        val offline = pages(account, "channels/followed", "user_id" to account.userId)
            .map { FollowedChannel(it.req("broadcaster_id"), it.req("broadcaster_login"), it.req("broadcaster_name")) }
            .filter { it.userId !in liveIds }
        val avatars = profileImages(account, live.map { it.userId } + offline.map { it.userId })
        Following(
            live = live.map { it.copy(profileImageUrl = avatars[it.userId]) }.sortedByDescending { it.viewerCount },
            offline = offline.map { it.copy(profileImageUrl = avatars[it.userId]) }.sortedBy { it.displayName.lowercase() },
        )
    }

    /** Only the followed channels that are live now (one cheap call, for polling). Needs `user:read:follows`. */
    suspend fun followedLive(): List<LiveChannel> = session.authorized { account ->
        pages(account, "streams/followed", "user_id" to account.userId).map { it.toLive() }
    }

    /** Ids of every followed channel, live or not, for the live-event sockets. Needs `user:read:follows`. */
    suspend fun followedIds(): List<String> = session.authorized { account ->
        pages(account, "channels/followed", "user_id" to account.userId).map { it.req("broadcaster_id") }
    }

    /** The channel's newest videos, all types, newest first. Needs no extra scope. */
    suspend fun videos(userId: String, max: Int = 60): List<Video> = session.authorized { account ->
        val url = "$baseUrl/videos".toHttpUrl().newBuilder()
            .addQueryParameter("user_id", userId)
            .addQueryParameter("first", max.coerceIn(1, 100).toString())
            .addQueryParameter("sort", "time")
            .build()
        get(account, url.toString()).objects("data").map { v ->
            Video(
                id = v.req("id"),
                userId = v.req("user_id"),
                title = v.str("title").orEmpty(),
                type = v.str("type").orEmpty(),
                createdAt = v.str("created_at").orEmpty(),
                durationSec = Video.parseDuration(v.str("duration").orEmpty()),
                viewCount = v.int("view_count") ?: 0,
                thumbnailTemplate = v.str("thumbnail_url").orEmpty(),
            )
        }
    }

    /** The channel's most viewed clips of all time, as [Video]s of type "clip" ([Video.id] is the slug). */
    suspend fun clips(userId: String, max: Int = 60): List<Video> = session.authorized { account ->
        val url = "$baseUrl/clips".toHttpUrl().newBuilder()
            .addQueryParameter("broadcaster_id", userId)
            .addQueryParameter("first", max.coerceIn(1, 100).toString())
            .build()
        get(account, url.toString()).objects("data").map { c ->
            Video(
                id = c.req("id"),
                userId = c.req("broadcaster_id"),
                title = c.str("title").orEmpty(),
                type = "clip",
                createdAt = c.str("created_at").orEmpty(),
                durationSec = c.str("duration")?.toDoubleOrNull()?.toInt() ?: 0,
                viewCount = c.int("view_count") ?: 0,
                thumbnailTemplate = c.str("thumbnail_url").orEmpty(),
            )
        }
    }

    /** The most watched live streams on Twitch right now, most viewers first. Needs no extra scope. */
    suspend fun topStreams(max: Int = 24): List<LiveChannel> = session.authorized { account ->
        val url = "$baseUrl/streams".toHttpUrl().newBuilder().addQueryParameter("first", max.coerceIn(1, 100).toString()).build()
        get(account, url.toString()).objects("data").map { it.toLive() }
    }

    /** Channels whose name matches [query] (live ones first, as Twitch ranks them). Needs no extra scope. */
    suspend fun searchChannels(query: String, max: Int = 24): List<ChannelHit> = session.authorized { account ->
        val url = "$baseUrl/search/channels".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("first", max.coerceIn(1, 100).toString())
            .build()
        get(account, url.toString()).objects("data").map { c ->
            ChannelHit(
                userId = c.req("id"),
                login = c.req("broadcaster_login"),
                displayName = c.str("display_name") ?: c.req("broadcaster_login"),
                profileImageUrl = c.str("thumbnail_url")?.takeIf { it.isNotEmpty() },
                isLive = (c["is_live"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true",
                gameName = c.str("game_name").orEmpty(),
                title = c.str("title").orEmpty(),
            )
        }
    }

    /** The most watched categories on Twitch right now. Needs no extra scope. */
    suspend fun topCategories(max: Int = 60): List<Category> = session.authorized { account ->
        val url = "$baseUrl/games/top".toHttpUrl().newBuilder().addQueryParameter("first", max.coerceIn(1, 100).toString()).build()
        get(account, url.toString()).objects("data").map { it.toCategory() }
    }

    /** Categories whose name matches [query]. Needs no extra scope. */
    suspend fun searchCategories(query: String, max: Int = 48): List<Category> = session.authorized { account ->
        val url = "$baseUrl/search/categories".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("first", max.coerceIn(1, 100).toString())
            .build()
        get(account, url.toString()).objects("data").map { it.toCategory() }
    }

    /** Live streams in one category, most viewers first. Needs no extra scope. */
    suspend fun categoryStreams(gameId: String, max: Int = 48): List<LiveChannel> = session.authorized { account ->
        val url = "$baseUrl/streams".toHttpUrl().newBuilder()
            .addQueryParameter("game_id", gameId)
            .addQueryParameter("first", max.coerceIn(1, 100).toString())
            .build()
        get(account, url.toString()).objects("data").map { it.toLive() }
    }

    suspend fun liveStream(userId: String): LiveChannel? = session.authorized { account ->
        val url = "$baseUrl/streams".toHttpUrl().newBuilder().addQueryParameter("user_id", userId).build()
        get(account, url.toString()).objects("data").firstOrNull()?.toLive()
    }

    /** Live stream of a channel by login, or null when it is offline. */
    suspend fun liveStreamByLogin(login: String): LiveChannel? = session.authorized { account ->
        val url = "$baseUrl/streams".toHttpUrl().newBuilder().addQueryParameter("user_login", login).build()
        get(account, url.toString()).objects("data").firstOrNull()?.toLive()
    }

    /** Profile picture of any user id, or null. */
    suspend fun avatar(userId: String): String? = session.authorized { account ->
        profileImages(account, listOf(userId))[userId]
    }

    /**
     * Chat badge images: the global set, or [broadcasterId]'s channel set (subscriber months, bits,
     * custom names). Keys are `setId/version`, as in the IRC `badges` tag. Needs no extra scope.
     */
    suspend fun chatBadges(broadcasterId: String? = null): List<ChatBadge> = session.authorized { account ->
        val url = if (broadcasterId == null) "$baseUrl/chat/badges/global"
        else "$baseUrl/chat/badges".toHttpUrl().newBuilder().addQueryParameter("broadcaster_id", broadcasterId).build().toString()
        get(account, url).objects("data").flatMap { set ->
            val setId = set.req("set_id")
            set.objects("versions").mapNotNull { v ->
                val one = v.str("image_url_1x") ?: return@mapNotNull null
                ChatBadge(
                    key = "$setId/${v.req("id")}",
                    title = v.str("title").orEmpty(),
                    urls = listOf(one, v.str("image_url_2x") ?: one, v.str("image_url_4x") ?: v.str("image_url_2x") ?: one),
                )
            }
        }
    }

    /** Name and avatar of any user id, or null when Twitch doesn't know it. */
    suspend fun profile(userId: String): UserProfile? = session.authorized { account ->
        val url = "$baseUrl/users".toHttpUrl().newBuilder().addQueryParameter("id", userId).build()
        get(account, url.toString()).objects("data").firstOrNull()?.let { UserProfile(it.str("display_name") ?: it.req("login"), it.str("profile_image_url")) }
    }

    /** Profile picture of the signed-in account, or null if Twitch has none. */
    suspend fun myAvatar(): String? = session.authorized { account ->
        profileImages(account, listOf(account.userId))[account.userId]
    }

    private suspend fun profileImages(account: Account, ids: List<String>): Map<String, String> =
        ids.chunked(100).flatMap { chunk ->
            val url = "$baseUrl/users".toHttpUrl().newBuilder().apply { chunk.forEach { addQueryParameter("id", it) } }.build()
            get(account, url.toString()).objects("data")
        }.mapNotNull { u -> u.str("profile_image_url")?.let { u.req("id") to it } }.toMap()

    private suspend fun pages(account: Account, path: String, vararg params: Pair<String, String>): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        var cursor: String? = null
        repeat(maxPages) {
            val url = "$baseUrl/$path".toHttpUrl().newBuilder().apply {
                params.forEach { (k, v) -> addQueryParameter(k, v) }
                addQueryParameter("first", "100")
                cursor?.let { addQueryParameter("after", it) }
            }.build()
            val page = get(account, url.toString())
            out += page.objects("data")
            cursor = (page["pagination"] as? JsonObject)?.str("cursor")?.takeIf { it.isNotEmpty() }
            if (cursor == null) return out
        }
        return out
    }

    /** Sends [text] to [broadcasterId]'s chat as the signed-in user. Needs the `user:write:chat` scope. */
    suspend fun sendChatMessage(broadcasterId: String, text: String): ChatSendResult = session.authorized { account ->
        val body = buildJsonObject {
            put("broadcaster_id", broadcasterId)
            put("sender_id", account.userId)
            put("message", text)
        }.toString()
        val r = http.send(
            Request.Builder().url("$baseUrl/chat/messages")
                .header("Client-Id", clientId)
                .header("Authorization", "Bearer ${account.accessToken}")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build(),
        )
        when (r.code) {
            200 -> parseObject(r.body).objects("data").firstOrNull()?.let {
                ChatSendResult(
                    sent = (it["is_sent"] as? JsonPrimitive)?.booleanOrNull == true,
                    dropReason = (it["drop_reason"] as? JsonObject)?.str("message"),
                )
            } ?: throw IOException("Helix chat/messages: empty response")
            401 -> throw UnauthorizedException()
            else -> throw IOException("Helix chat/messages HTTP ${r.code}: ${errorMessage(r.body) ?: ""}")
        }
    }

    private suspend fun get(account: Account, url: String): JsonObject {
        val r = http.send(
            Request.Builder().url(url)
                .header("Client-Id", clientId)
                .header("Authorization", "Bearer ${account.accessToken}")
                .build(),
        )
        return when (r.code) {
            200 -> parseObject(r.body)
            401 -> throw UnauthorizedException()
            else -> throw IOException("Helix ${url.substringAfter(baseUrl).substringBefore('?')} HTTP ${r.code}: ${errorMessage(r.body) ?: ""}")
        }
    }

    private fun JsonObject.toCategory() = Category(
        id = req("id"),
        name = str("name").orEmpty(),
        boxArtTemplate = str("box_art_url").orEmpty(),
    )

    private fun JsonObject.toLive() = LiveChannel(
        userId = req("user_id"),
        login = req("user_login"),
        displayName = str("user_name") ?: req("user_login"),
        title = str("title").orEmpty(),
        gameName = str("game_name").orEmpty(),
        viewerCount = int("viewer_count") ?: 0,
        startedAt = str("started_at").orEmpty(),
        thumbnailTemplate = str("thumbnail_url").orEmpty(),
    )

    companion object {
        const val SCOPE_WRITE_CHAT = "user:write:chat"
        val SCOPES = listOf("user:read:follows", SCOPE_WRITE_CHAT)
    }
}
