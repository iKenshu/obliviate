package io.github.ttvclient.stream

/**
 * Stretches of a VOD where Twitch muted the audio (usually copyrighted music). Twitch keeps the
 * video but serves those segments as `<n>-muted.ts`, so they show in the media playlist's URLs.
 * Returns playhead ranges in milliseconds, with neighbouring muted segments merged.
 */
object MutedSegments {
    fun parse(media: String): List<LongRange> {
        val out = ArrayList<LongRange>()
        var pos = 0.0
        var dur = 0.0
        var runStart = -1.0
        for (raw in media.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF:") -> dur = line.substring(8).substringBefore(',').toDoubleOrNull() ?: 0.0
                line.isNotEmpty() && !line.startsWith("#") -> {
                    if ("-muted" in line) { if (runStart < 0) runStart = pos }
                    else if (runStart >= 0) { out += (runStart * 1000).toLong()..(pos * 1000).toLong(); runStart = -1.0 }
                    pos += dur
                }
            }
        }
        if (runStart >= 0) out += (runStart * 1000).toLong()..(pos * 1000).toLong()
        return out
    }
}
