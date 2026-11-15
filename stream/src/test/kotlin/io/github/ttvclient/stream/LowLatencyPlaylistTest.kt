package io.github.ttvclient.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LowLatencyPlaylistTest {
    // Shape of a real ohnepixel/caedrel247 720p60 playlist with fast_bread=true (URLs shortened).
    private val media = """
        #EXTM3U
        #EXT-X-VERSION:3
        #EXT-X-TARGETDURATION:6
        #EXT-X-MEDIA-SEQUENCE:97348
        #EXT-X-TWITCH-ELAPSED-SECS:97348.000
        #EXT-X-PROGRAM-DATE-TIME:2026-11-15T14:43:07.674Z
        #EXTINF:1.000,live
        https://edge.example/v1/segment/a.ts
        #EXT-X-PROGRAM-DATE-TIME:2026-11-15T14:43:08.674Z
        #EXTINF:1.000,live
        https://edge.example/v1/segment/b.ts
        #EXT-X-TWITCH-PREFETCH:https://edge.example/v1/segment/c.ts
        #EXT-X-TWITCH-PREFETCH:https://edge.example/v1/segment/d.ts
    """.trimIndent()

    @Test fun prefetchBecomesSegmentsAndTargetDurationMatchesSegments() {
        val out = LowLatencyPlaylist.rewrite(media).lines()
        assertFalse(out.any { it.startsWith("#EXT-X-TWITCH-PREFETCH") })
        assertEquals("#EXT-X-TARGETDURATION:1", out.first { it.startsWith("#EXT-X-TARGETDURATION") })
        assertEquals(
            listOf(
                "#EXTINF:1.000,live", "https://edge.example/v1/segment/c.ts",
                "#EXTINF:1.000,live", "https://edge.example/v1/segment/d.ts",
            ),
            out.takeLast(4),
        )
        assertEquals(4, out.count { it.startsWith("#EXTINF") })
    }

    @Test fun longestSegmentSetsTargetDuration() {
        // Stitched ads can carry longer segments; the target must still cover them.
        val withAd = media.replaceFirst("#EXTINF:1.000,live", "#EXTINF:2.002,Amazon")
        assertEquals("#EXT-X-TARGETDURATION:3", LowLatencyPlaylist.rewrite(withAd).lines()[2])
    }

    @Test fun playlistsWithoutPrefetchAreUntouched() {
        val plain = media.lines().filterNot { it.startsWith("#EXT-X-TWITCH-PREFETCH") }.joinToString("\n")
        assertEquals(plain, LowLatencyPlaylist.rewrite(plain))
    }
}
