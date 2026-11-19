package io.github.ttvclient.emotes.providers

import io.github.ttvclient.emotes.Emote
import io.github.ttvclient.emotes.EmoteProvider
import io.github.ttvclient.emotes.EmoteScope
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient

/** 7TV REST API v3. Verified 2026-11-14 against https://7tv.io/v3. */
class SevenTvClient(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://7tv.io/v3",
) {
    suspend fun global(): List<Emote> {
        val body = http.getStringOrNull("$baseUrl/emote-sets/global") ?: return emptyList()
        return EmoteJson.decodeFromString<EmoteSetDto>(body).emotes.mapNotNull { it.toEmote(EmoteScope.GLOBAL) }
    }

    /** Returns the channel's active set plus its ID (needed later for the 7TV EventAPI). */
    suspend fun channel(twitchUserId: String): ChannelSet {
        val body = http.getStringOrNull("$baseUrl/users/twitch/$twitchUserId") ?: return ChannelSet(null, emptyList())
        val set = EmoteJson.decodeFromString<UserDto>(body).emote_set ?: return ChannelSet(null, emptyList())
        return ChannelSet(set.id, set.emotes.mapNotNull { it.toEmote(EmoteScope.CHANNEL) })
    }

    /** One emote's data, for live additions whose event carries only the id and alias. */
    internal suspend fun emoteData(id: String): EmoteDataDto? {
        val body = http.getStringOrNull("$baseUrl/emotes/$id") ?: return null
        return EmoteJson.decodeFromString<EmoteDataDto>(body)
    }

    data class ChannelSet(val emoteSetId: String?, val emotes: List<Emote>)

    @Serializable
    internal data class UserDto(val emote_set: EmoteSetDto? = null)

    @Serializable
    internal data class EmoteSetDto(val id: String? = null, val emotes: List<ActiveEmoteDto> = emptyList())

    @Serializable
    internal data class ActiveEmoteDto(
        val id: String,
        /** Alias used in this set; can differ from data.name. */
        val name: String,
        val flags: Int = 0,
        val data: EmoteDataDto? = null,
    )

    @Serializable
    internal data class EmoteDataDto(
        val flags: Int = 0,
        val animated: Boolean = false,
        val host: HostDto? = null,
    )

    @Serializable
    internal data class HostDto(val url: String, val files: List<FileDto> = emptyList())

    @Serializable
    internal data class FileDto(
        val name: String,
        val static_name: String? = null,
        val width: Int = 0,
        val height: Int = 0,
        val format: String = "",
    )

    companion object {
        /** Active-emote flag in the set (`flags & 1`) and the emote's own flag (`data.flags & 256`). */
        private const val ACTIVE_ZERO_WIDTH = 1
        private const val DATA_ZERO_WIDTH = 1 shl 8

        internal fun ActiveEmoteDto.toEmote(scope: EmoteScope): Emote? {
            val d = data ?: return null
            val host = d.host ?: return null
            // WEBP decodes on every Android TV; AVIF needs API 31+.
            val webp = host.files.filter { it.format == "WEBP" }.associateBy { it.name }
            val scales = listOf("1x.webp", "2x.webp", "4x.webp").mapNotNull { webp[it] }
            if (scales.isEmpty()) return null
            val base = "https:" + host.url.removePrefix("https:")
            return Emote(
                code = name,
                id = id,
                provider = EmoteProvider.SEVENTV,
                scope = scope,
                urls = scales.map { "$base/${it.name}" },
                staticUrls = if (d.animated) scales.map { "$base/${it.static_name ?: it.name}" } else null,
                animated = d.animated,
                zeroWidth = (flags and ACTIVE_ZERO_WIDTH) != 0 || (d.flags and DATA_ZERO_WIDTH) != 0,
                width = scales[0].width,
                height = scales[0].height,
            )
        }
    }
}
