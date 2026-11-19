package io.github.ttvclient.emotes.providers

import io.github.ttvclient.emotes.BadgeImage
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient

/**
 * Third-party chat badges, keyed by Twitch user id. FFZ and BTTV publish one bulk list; 7TV only
 * answers per user (their `style.badge_id`), so that one is looked up on demand.
 */
class UserBadgeClient(
    private val http: OkHttpClient,
    private val ffzUrl: String = "https://api.frankerfacez.com/v1/badges/ids",
    private val bttvUrl: String = "https://api.betterttv.net/3/cached/badges",
    private val sevenTvUrl: String = "https://7tv.io/v3/users/twitch",
    private val sevenTvCdn: String = "https://cdn.7tv.app/badge",
) {
    suspend fun ffz(): Map<String, List<BadgeImage>> {
        val body = http.getStringOrNull(ffzUrl) ?: return emptyMap()
        val dto = EmoteJson.decodeFromString<FfzBadgesDto>(body)
        val out = HashMap<String, MutableList<BadgeImage>>()
        for (b in dto.badges) {
            val urls = listOf("1", "2", "4").mapNotNull { b.urls[it] }.map { if (it.startsWith("//")) "https:$it" else it }
            if (urls.isEmpty()) continue
            val img = BadgeImage("ffz/${b.id}", b.title, urls)
            for (uid in dto.users[b.id.toString()].orEmpty()) out.getOrPut(uid.toString()) { mutableListOf() } += img
        }
        return out
    }

    suspend fun bttv(): Map<String, List<BadgeImage>> {
        val body = http.getStringOrNull(bttvUrl) ?: return emptyMap()
        return EmoteJson.decodeFromString<List<BttvBadgeDto>>(body)
            .mapNotNull { d ->
                val svg = d.badge?.svg ?: return@mapNotNull null
                d.providerId to listOf(BadgeImage("bttv/${d.providerId}", d.badge.description.ifEmpty { "BetterTTV" }, listOf(svg)))
            }.toMap()
    }

    /** The user's equipped 7TV badge, or null when they have none or aren't on 7TV. */
    suspend fun sevenTv(twitchId: String): BadgeImage? {
        val body = http.getStringOrNull("$sevenTvUrl/$twitchId") ?: return null
        val id = EmoteJson.decodeFromString<SevenTvUserDto>(body).style?.badge_id?.takeIf { it.isNotEmpty() } ?: return null
        return BadgeImage("7tv/$id", "7TV badge", listOf("1x", "2x", "3x").map { "$sevenTvCdn/$id/$it.webp" })
    }

    @Serializable internal data class FfzBadgeDto(val id: Int, val title: String = "", val urls: Map<String, String> = emptyMap())
    @Serializable internal data class FfzBadgesDto(val badges: List<FfzBadgeDto> = emptyList(), val users: Map<String, List<Long>> = emptyMap())
    @Serializable internal data class BttvInnerDto(val description: String = "", val svg: String? = null)
    @Serializable internal data class BttvBadgeDto(val providerId: String, val badge: BttvInnerDto? = null)
    @Serializable internal data class SevenTvStyleDto(val badge_id: String? = null)
    @Serializable internal data class SevenTvUserDto(val style: SevenTvStyleDto? = null)
}
