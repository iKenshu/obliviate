package io.github.ttvclient.emotes.providers

import io.github.ttvclient.emotes.Emote
import io.github.ttvclient.emotes.EmoteProvider
import io.github.ttvclient.emotes.EmoteScope
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient

/** BetterTTV cached API v3. Verified 2026-11-14. */
class BttvClient(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://api.betterttv.net/3",
    private val cdn: String = "https://cdn.betterttv.net/emote",
) {
    suspend fun global(): List<Emote> {
        val body = http.getStringOrNull("$baseUrl/cached/emotes/global") ?: return emptyList()
        return EmoteJson.decodeFromString<List<EmoteDto>>(body).map { it.toEmote(EmoteScope.GLOBAL) }
    }

    suspend fun channel(twitchUserId: String): List<Emote> {
        val body = http.getStringOrNull("$baseUrl/cached/users/twitch/$twitchUserId") ?: return emptyList()
        val user = EmoteJson.decodeFromString<UserDto>(body)
        return (user.channelEmotes + user.sharedEmotes).map { it.toEmote(EmoteScope.CHANNEL) }
    }

    /** An emote announced over the live socket, which carries no size: same defaults as the cached API. */
    internal fun channelEmote(id: String, code: String, animated: Boolean): Emote =
        EmoteDto(id = id, code = code, animated = animated).toEmote(EmoteScope.CHANNEL)

    @Serializable
    internal data class UserDto(
        val channelEmotes: List<EmoteDto> = emptyList(),
        val sharedEmotes: List<EmoteDto> = emptyList(),
    )

    @Serializable
    internal data class EmoteDto(
        val id: String,
        val code: String,
        val animated: Boolean = false,
        val width: Int? = null,
        val height: Int? = null,
    )

    private fun EmoteDto.toEmote(scope: EmoteScope) = Emote(
        code = code,
        id = id,
        provider = EmoteProvider.BTTV,
        scope = scope,
        urls = listOf("1x", "2x", "3x").map { "$cdn/$id/$it.webp" },
        staticUrls = if (animated) listOf("1x", "2x", "3x").map { "$cdn/$id/static/$it.webp" } else null,
        animated = animated,
        zeroWidth = code in ZERO_WIDTH_CODES,
        width = width ?: 28,
        height = height ?: 28,
    )

    companion object {
        /** BTTV has no zero-width flag in the API; these global overlays are hard-coded by clients. */
        val ZERO_WIDTH_CODES = setOf(
            "SoSnowy", "IceCold", "SantaHat", "TopHat", "ReinDeer", "CandyCane", "cvMask", "cvHazmat",
        )
    }
}
