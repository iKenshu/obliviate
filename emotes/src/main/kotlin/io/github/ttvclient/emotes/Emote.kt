package io.github.ttvclient.emotes

enum class EmoteProvider { TWITCH, SEVENTV, BTTV, FFZ }

enum class EmoteScope { GLOBAL, CHANNEL }

/**
 * A resolved emote. URLs are indexed by scale: index 0 = 1x, 1 = 2x, 2 = 4x (or the provider's
 * nearest). [staticUrls] point to a single-frame version, used when the animation budget is
 * exhausted. [width]/[height] are the 1x pixel size and only matter for aspect ratio.
 */
data class Emote(
    val code: String,
    val id: String,
    val provider: EmoteProvider,
    val scope: EmoteScope,
    val urls: List<String>,
    val staticUrls: List<String>?,
    val animated: Boolean,
    /** 7TV zero-width / BTTV overlay / FFZ overlay modifier: drawn on top of the previous emote. */
    val zeroWidth: Boolean,
    val width: Int,
    val height: Int,
) {
    val aspectRatio: Float get() = if (height > 0) width.toFloat() / height else 1f

    /** Smallest URL whose scale covers [scale] (1.0 = 1x). Keeps decode sizes small on TVs. */
    fun urlFor(scale: Float, static: Boolean = false): String {
        val list = if (static && staticUrls != null) staticUrls else urls
        val idx = when {
            scale <= 1.01f -> 0
            scale <= 2.01f -> 1
            else -> 2
        }
        return list[idx.coerceAtMost(list.lastIndex)]
    }

    companion object {
        fun twitch(id: String, code: String) = Emote(
            code = code,
            id = id,
            provider = EmoteProvider.TWITCH,
            scope = EmoteScope.GLOBAL,
            urls = listOf("1.0", "2.0", "3.0").map { "https://static-cdn.jtvnw.net/emoticons/v2/$id/default/dark/$it" },
            staticUrls = listOf("1.0", "2.0", "3.0").map { "https://static-cdn.jtvnw.net/emoticons/v2/$id/static/dark/$it" },
            // Unknown without the Helix emote API; "default" serves a GIF if the emote is animated.
            animated = false,
            zeroWidth = false,
            width = 28,
            height = 28,
        )
    }
}
