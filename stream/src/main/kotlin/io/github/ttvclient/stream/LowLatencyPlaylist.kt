package io.github.ttvclient.stream

import kotlin.math.ceil

/**
 * Makes a Twitch media playlist usable for ~2 s latency with a standard HLS player.
 *
 * Twitch's low-latency mode (`fast_bread=true`) differs from plain HLS in two ways:
 * - The next 1–2 segments, still being produced, are announced as `#EXT-X-TWITCH-PREFETCH:<url>`.
 *   The URL is the same one the segment gets in the next playlist refresh, and the edge streams it
 *   as it's encoded. Players that ignore the tag stay ~2 segments behind.
 * - `#EXT-X-TARGETDURATION` is 6 while segments are 1 s long. HLS players reload the playlist
 *   once per target duration, so they would see new segments only every 6 s.
 *
 * [rewrite] turns each prefetch tag into a normal segment (using the last segment duration) and
 * lowers the target duration to the longest segment actually in the playlist, also when there are
 * no tags (ad breaks). Master playlists come back unchanged.
 */
object LowLatencyPlaylist {
    private const val PREFETCH = "#EXT-X-TWITCH-PREFETCH:"
    private const val EXTINF = "#EXTINF:"
    private const val TARGET = "#EXT-X-TARGETDURATION:"

    fun rewrite(text: String): String {
        if (EXTINF !in text) return text
        val lines = text.lines()
        var lastDuration = 1.0
        var maxDuration = 0.0
        val out = ArrayList<String>(lines.size + 4)
        for (line in lines) {
            when {
                line.startsWith(EXTINF) -> {
                    line.removePrefix(EXTINF).substringBefore(',').trim().toDoubleOrNull()?.let {
                        lastDuration = it
                        maxDuration = maxOf(maxDuration, it)
                    }
                    out += line
                }
                line.startsWith(PREFETCH) -> {
                    out += "$EXTINF${"%.3f".format(java.util.Locale.US, lastDuration)},live"
                    out += line.removePrefix(PREFETCH).trim()
                    maxDuration = maxOf(maxDuration, lastDuration)
                }
                else -> out += line
            }
        }
        val target = ceil(maxDuration).toInt().coerceAtLeast(1)
        return out.joinToString("\n") { if (it.startsWith(TARGET)) "$TARGET$target" else it }
    }
}
