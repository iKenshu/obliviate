package io.github.ttvclient.stream

import java.time.Instant
import java.time.format.DateTimeParseException

/**
 * ExoPlayer measures live latency as device clock minus `#EXT-X-PROGRAM-DATE-TIME`, so a TV clock
 * that runs 1.5 s fast makes it play 1.5 s closer to the edge than asked, with no buffer left.
 */
object ClockSkew {
    private val SERVER_TIME = Regex("""SERVER-TIME="([0-9.]+)"""")
    private const val PDT = "#EXT-X-PROGRAM-DATE-TIME:"

    /** Device clock minus Twitch's clock, or null when [master] carries no server time. */
    fun fromMaster(master: String, nowMs: Long): Long? =
        SERVER_TIME.find(master)?.groupValues?.get(1)?.toDoubleOrNull()?.let { nowMs - (it * 1000).toLong() }

    /** Moves every program date in [playlist] onto the device clock. */
    fun shift(playlist: String, skewMs: Long): String {
        if (skewMs == 0L || PDT !in playlist) return playlist
        return playlist.lines().joinToString("\n") { line ->
            if (!line.startsWith(PDT)) return@joinToString line
            try {
                PDT + Instant.parse(line.removePrefix(PDT).trim()).plusMillis(skewMs)
            } catch (e: DateTimeParseException) {
                line
            }
        }
    }
}
