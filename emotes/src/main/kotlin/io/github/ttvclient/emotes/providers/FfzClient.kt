package io.github.ttvclient.emotes.providers

import io.github.ttvclient.emotes.Emote
import io.github.ttvclient.emotes.EmoteProvider
import io.github.ttvclient.emotes.EmoteScope
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient

/** FrankerFaceZ API v1. Verified 2026-11-14. */
class FfzClient(
    private val http: OkHttpClient,
    private val baseUrl: String = "https://api.frankerfacez.com/v1",
) {
    suspend fun global(): List<Emote> {
        val body = http.getStringOrNull("$baseUrl/set/global") ?: return emptyList()
        val dto = EmoteJson.decodeFromString<GlobalDto>(body)
        // Only default_sets are global for everyone; other sets are opt-in / addon sets.
        return dto.default_sets.flatMap { id -> dto.sets[id.toString()]?.emoticons.orEmpty() }
            .mapNotNull { it.toEmote(EmoteScope.GLOBAL) }
    }

    suspend fun channel(twitchUserId: String): List<Emote> {
        val body = http.getStringOrNull("$baseUrl/room/id/$twitchUserId") ?: return emptyList()
        return EmoteJson.decodeFromString<RoomDto>(body).sets.values
            .flatMap { it.emoticons }
            .mapNotNull { it.toEmote(EmoteScope.CHANNEL) }
    }

    @Serializable
    internal data class GlobalDto(val default_sets: List<Int> = emptyList(), val sets: Map<String, SetDto> = emptyMap())

    @Serializable
    internal data class RoomDto(val sets: Map<String, SetDto> = emptyMap())

    @Serializable
    internal data class SetDto(val emoticons: List<EmoticonDto> = emptyList())

    @Serializable
    internal data class EmoticonDto(
        val id: Long,
        val name: String,
        val width: Int = 28,
        val height: Int = 28,
        val urls: Map<String, String> = emptyMap(),
        val animated: Map<String, String>? = null,
        val modifier: Boolean = false,
        val modifier_flags: Int = 0,
    )

    private fun EmoticonDto.toEmote(scope: EmoteScope): Emote? {
        // Effect modifiers (ffzHyper, ffzSpin…) transform the previous emote instead of drawing.
        // Not supported yet, so skip them rather than render a broken image.
        if (modifier && modifier_flags != 0) return null
        val static = scaleList(urls) ?: return null
        val anim = animated?.let { scaleList(it) }
        return Emote(
            code = name,
            id = id.toString(),
            provider = EmoteProvider.FFZ,
            scope = scope,
            urls = anim ?: static,
            staticUrls = if (anim != null) static else null,
            animated = anim != null,
            zeroWidth = modifier,
            width = width,
            height = height,
        )
    }

    private fun scaleList(map: Map<String, String>): List<String>? {
        val list = listOf("1", "2", "4").mapNotNull { map[it] }
        if (list.isEmpty()) return null
        return list.map { if (it.startsWith("//")) "https:$it" else it }
    }
}
