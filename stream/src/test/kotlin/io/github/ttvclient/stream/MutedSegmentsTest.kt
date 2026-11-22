package io.github.ttvclient.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class MutedSegmentsTest {
    @Test fun mergesAdjacentMutedSegmentsAndKeepsTheTail() {
        val m = """
            #EXTM3U
            #EXTINF:10.000,
            0.ts
            #EXTINF:10.000,
            1-muted.ts
            #EXTINF:10.000,
            2-muted.ts
            #EXTINF:10.000,
            3.ts
            #EXTINF:5.500,
            4-muted.ts
        """.trimIndent()
        assertEquals(listOf(10_000L..30_000L, 40_000L..45_500L), MutedSegments.parse(m))
    }

    @Test fun noMutedSegmentsGivesNothing() = assertEquals(emptyList<LongRange>(), MutedSegments.parse("#EXTINF:2.0,\n0.ts"))
}
