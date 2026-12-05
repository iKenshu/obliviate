package io.github.ttvclient.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClockSkewTest {
    @Test fun readsSkewFromMasterServerTime() {
        val master = "#EXTM3U\n#EXT-X-TWITCH-INFO:NODE=\"x\",SERVER-TIME=\"1796498713.55\",STREAM-TIME=\"85258.5\""
        assertEquals(1_530L, ClockSkew.fromMaster(master, 1_796_498_715_080))
        assertNull(ClockSkew.fromMaster("#EXTM3U", 1_796_498_715_080))
    }

    @Test fun shiftsOnlyProgramDates() {
        val media = "#EXTM3U\n#EXT-X-PROGRAM-DATE-TIME:2026-12-05T19:11:59.354Z\n#EXTINF:2.000,live\na.ts"
        assertEquals(
            "#EXTM3U\n#EXT-X-PROGRAM-DATE-TIME:2026-12-05T19:12:00.884Z\n#EXTINF:2.000,live\na.ts",
            ClockSkew.shift(media, 1_530),
        )
        assertEquals(media, ClockSkew.shift(media, 0))
    }
}
