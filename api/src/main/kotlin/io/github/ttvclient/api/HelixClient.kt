package io.github.ttvclient.api

import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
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

/** Followed channels split for the TV: live ones (most viewers first), then the rest A–Z. */
data class Following(val live: List<LiveChannel>, val offline: List<FollowedChannel>)

/** The Helix calls the app needs, all as the signed-in user. Needs the `user:read:follows` scope. */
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
        val avatars = profileImages(account, offline.map { it.userId })
        Following(
            live = live.sortedByDescending { it.viewerCount },
            offline = offline.map { it.copy(profileImageUrl = avatars[it.userId]) }.sortedBy { it.displayName.lowercase() },
        )
    }

    private suspend fun profileImages(account: Account, ids: List<String>): Map<String, String> =
        ids.chunked(100).flatMap { chunk ->
            val url = "$baseUrl/users".toHttpUrl().newBuilder().apply { chunk.forEach { addQueryParameter("id", it) } }.build()
            get(account, url.toString()).objects("data")
        }.mapNotNull { u -> u.str("profile_image_url")?.let { u.req("id") to it } }.toMap()

    /** Follows `pagination.cursor` until it runs out or [maxPages] is reached. */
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
        val SCOPES = listOf("user:read:follows")
    }
}
