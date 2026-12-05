package io.github.ttvclient.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdPlaylistFilterTest {
    private fun live(name: String) = listOf("#EXTINF:1.000,live", "https://edge.example/$name.ts")
    private fun ad(name: String) = listOf(
        "#EXT-X-DATERANGE:ID=\"stitched-ad-$name\",CLASS=\"twitch-stitched-ad\",START-DATE=\"2026-11-15T14:43:07Z\"",
        "#EXTINF:2.002,Amazon|123",
        "https://edge.example/ad-$name.ts",
    )

    private fun playlist(seq: Long, vararg segments: List<String>, prefetch: String? = "next") = buildList {
        add("#EXTM3U"); add("#EXT-X-VERSION:3"); add("#EXT-X-TARGETDURATION:6"); add("#EXT-X-MEDIA-SEQUENCE:$seq")
        segments.forEach { addAll(it) }
        if (prefetch != null) add("#EXT-X-TWITCH-PREFETCH:https://edge.example/$prefetch.ts")
    }.joinToString("\n")

    private fun String.mediaSequence() = lines().first { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }.substringAfter(':').toLong()
    private fun String.uris() = lines().filter { it.startsWith("https://") }
    private fun String.prefetch() = lines().filter { it.startsWith("#EXT-X-TWITCH-PREFETCH") }

    private fun String.numbered(): Map<String, Long> {
        val seq = mediaSequence()
        return uris().withIndex().associate { (i, u) -> u to seq + i }
    }

    @Test fun playlistWithoutAdsIsUntouched() {
        val f = AdPlaylistFilter()
        val text = playlist(100, live("a"), live("b"))
        assertEquals(text, f.filter(text))
        assertFalse(f.inAdBreak)
    }

    @Test fun masterPlaylistIsUntouched() {
        val master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nhttps://x/720.m3u8"
        assertEquals(master, AdPlaylistFilter().filter(master))
    }

    @Test fun adSegmentsAreRemovedAndBreakIsReported() {
        val f = AdPlaylistFilter()
        val out = f.filter(playlist(100, live("a"), live("b"), ad("1"), ad("2")))
        assertEquals(listOf("https://edge.example/a.ts", "https://edge.example/b.ts"), out.uris())
        assertTrue(f.inAdBreak)
        assertEquals(2, f.removedSegments)
        assertTrue("prefetch during an ad points at ad media", out.prefetch().isEmpty())
        assertFalse(out.contains("stitched-ad"))
    }

    @Test fun liveSegmentsKeepGapFreeStableNumbersAcrossRefreshes() {
        val f = AdPlaylistFilter()
        val r1 = f.filter(playlist(100, live("a"), live("b"), ad("1"))).numbered()
        val r2 = f.filter(playlist(101, live("b"), ad("1"), ad("2"))).numbered()
        val r3 = f.filter(playlist(102, ad("1"), ad("2"), live("c"))).numbered()
        val r4 = f.filter(playlist(103, ad("2"), live("c"), live("d"))).numbered()
        val r5 = f.filter(playlist(104, live("c"), live("d"), live("e"))).numbered()

        val b = "https://edge.example/b.ts"
        val c = "https://edge.example/c.ts"
        assertEquals(r1[b], r2[b])
        assertEquals("c follows b directly", r1[b]!! + 1, r3[c])
        assertEquals(r3[c], r4[c])
        assertEquals(r3[c], r5[c])
        assertEquals(r5[c]!! + 2, r5["https://edge.example/e.ts"])
        assertFalse(f.inAdBreak)
    }

    @Test fun firstLiveSegmentAfterAdIsADiscontinuityEvenAfterTheAdScrollsOut() {
        val f = AdPlaylistFilter()
        f.filter(playlist(100, live("a"), ad("1")))
        val during = f.filter(playlist(101, ad("1"), live("c"), live("d"))).lines()
        assertEquals("#EXT-X-DISCONTINUITY-SEQUENCE:1", during.first { it.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE") })

        val f2 = AdPlaylistFilter()
        val out = f2.filter(playlist(100, live("a"), ad("1"), live("c"))).lines()
        val c = out.indexOf("https://edge.example/c.ts")
        assertEquals("#EXT-X-DISCONTINUITY", out[c - 2])
        assertEquals("#EXT-X-DISCONTINUITY-SEQUENCE:0", out.first { it.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE") })

        val later = f2.filter(playlist(102, live("c"), live("d"))).lines()
        assertEquals("#EXT-X-DISCONTINUITY-SEQUENCE:1", later.first { it.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE") })
        assertFalse(later.contains("#EXT-X-DISCONTINUITY"))
    }

    @Test fun prefetchComesBackOnceAdMarkersAreGone() {
        val f = AdPlaylistFilter()
        f.filter(playlist(100, live("a"), ad("1")))
        val out = f.filter(playlist(102, live("c"), live("d"), prefetch = "e"))
        assertEquals(listOf("#EXT-X-TWITCH-PREFETCH:https://edge.example/e.ts"), out.prefetch())
    }

    private val marker = "#EXT-X-DATERANGE:ID=\"stitched-ad-9\",CLASS=\"twitch-stitched-ad\",START-DATE=\"2026-11-15T14:43:07Z\""

    @Test fun announcedAdWithoutAdSegmentsKeepsPrefetchSoThePlaylistEndNeverMovesBack() {
        val f = AdPlaylistFilter()
        f.filter(playlist(100, live("a"), ad("1")))
        val before = LowLatencyPlaylist.rewrite(f.filter(playlist(110, live("a"), live("b"), live("c"), prefetch = "d")))
        val withMarker = LowLatencyPlaylist.rewrite(
            f.filter(playlist(111, listOf(marker) + live("b"), live("c"), live("d"), prefetch = "e")),
        )
        fun end(t: String) = t.mediaSequence() + t.uris().size
        assertEquals("the hint must survive as a segment", 1, withMarker.prefetchAsSegments())
        assertTrue(end(withMarker) >= end(before))
        assertEquals(0L, f.tailRegressions)
    }

    @Test fun hintsAfterTheAdMarkerAreNotExposedSoTheEndNeverMovesBack() {
        // Real shape seen on the TV: live hint, then marker + discontinuity, then two ad-media hints.
        fun raw(seq: Long, tail: List<String>) = (
            listOf("#EXTM3U", "#EXT-X-VERSION:3", "#EXT-X-TARGETDURATION:6", "#EXT-X-MEDIA-SEQUENCE:$seq") + tail
            ).joinToString("\n")
        val h = "#EXT-X-TWITCH-PREFETCH:https://edge.example/"
        val f = AdPlaylistFilter()
        f.filter(playlist(100, live("a"), ad("1")))
        val first = LowLatencyPlaylist.rewrite(
            f.filter(raw(110, live("a") + live("b") + live("c") + listOf("$h" + "p1.ts", marker, "#EXT-X-DISCONTINUITY", "$h" + "ad2.ts", "$h" + "p3.ts"))),
        )
        assertEquals(first, 1, first.uris().count { it.endsWith("/p1.ts") })
        assertEquals(0, first.uris().count { it.endsWith("/ad2.ts") || it.endsWith("/p3.ts") })
        val second = LowLatencyPlaylist.rewrite(
            f.filter(raw(111, live("b") + live("c") + live("p1") + ad("2") + ad("3"))),
        )
        fun end(t: String) = t.mediaSequence() + t.uris().size
        assertTrue("end ${end(second)} < ${end(first)}", end(second) >= end(first))
        assertEquals(0L, f.tailRegressions)
    }

    private fun String.prefetchAsSegments() = uris().count { it.endsWith("/e.ts") }

    @Test fun worksWithLowLatencyRewriteAfterIt() {
        val f = AdPlaylistFilter()
        f.filter(playlist(100, live("a"), ad("1")))
        val out = LowLatencyPlaylist.rewrite(f.filter(playlist(102, live("c"), live("d"), prefetch = "e")))
        assertEquals(3, out.lines().count { it.startsWith("#EXTINF") })
        assertEquals("#EXT-X-TARGETDURATION:1", out.lines().first { it.startsWith("#EXT-X-TARGETDURATION") })
    }

    private fun backupLive(name: String) = listOf("#EXTINF:2.000,live", "https://backup.example/$name.ts")

    @Test fun adSegmentsAreReplacedWithBackupSegmentsOfTheSameNumber() {
        val backup = playlist(100, backupLive("a"), backupLive("b"), backupLive("c"), backupLive("d"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        val out = f.filter(playlist(100, live("a"), live("b"), ad("1"), ad("2")))
        assertEquals(
            listOf("https://edge.example/a.ts", "https://edge.example/b.ts", "https://backup.example/c.ts", "https://backup.example/d.ts"),
            out.uris(),
        )
        assertEquals(100, out.mediaSequence())
        assertEquals(2, f.replacedSegments)
        assertEquals(0, f.removedSegments)
        assertTrue(f.inAdBreak)
        assertTrue(f.onBackup)
        assertEquals(1, out.lines().count { it == "#EXT-X-DISCONTINUITY" })
        assertFalse(out.contains("stitched-ad"))
    }

    @Test fun switchingBackToLiveIsADiscontinuityAndNumbersStayStable() {
        var backup = playlist(100, backupLive("a"), backupLive("b"), backupLive("c"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        val r1 = f.filter(playlist(100, live("a"), live("b"), ad("1"))).numbered()
        backup = playlist(101, backupLive("b"), backupLive("c"), backupLive("d"), prefetch = null)
        val r2 = f.filter(playlist(101, live("b"), ad("1"), live("d")))
        assertEquals(102L, r1["https://backup.example/c.ts"])
        assertEquals(102L, r2.numbered()["https://backup.example/c.ts"])
        assertEquals(103L, r2.numbered()["https://edge.example/d.ts"])
        assertEquals(2, r2.lines().count { it == "#EXT-X-DISCONTINUITY" })
        assertFalse(f.onBackup)
    }

    @Test fun adAtTheEdgeWaitsForTheBackupToCatchUp() {
        var backup = playlist(100, backupLive("a"), backupLive("b"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        val r1 = f.filter(playlist(100, live("a"), live("b"), ad("1")))
        assertEquals(listOf("https://edge.example/a.ts", "https://edge.example/b.ts"), r1.uris())
        assertEquals(0, f.removedSegments)
        backup = playlist(100, backupLive("a"), backupLive("b"), backupLive("c"), prefetch = null)
        val r2 = f.filter(playlist(100, live("a"), live("b"), ad("1")))
        assertEquals("https://backup.example/c.ts", r2.uris().last())
        assertEquals(1, f.replacedSegments)
    }

    @Test fun backupWithAdsToo_fallsBackToDropping() {
        val backup = playlist(100, backupLive("a"), backupLive("b"), ad("x"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        val out = f.filter(playlist(100, live("a"), live("b"), ad("1")))
        assertEquals(listOf("https://edge.example/a.ts", "https://edge.example/b.ts"), out.uris())
        assertEquals(1, f.removedSegments)
        assertFalse(f.onBackup)
    }

    // Shapes seen on the live API: a fresh `site` token starts with a preroll numbered from 0,
    // while `embed` uses the channel's live numbering. Both stamp segments on the same 2 s grid.
    private fun at(sec: Int) = "#EXT-X-PROGRAM-DATE-TIME:2026-11-15T17:49:%02d.406Z".format(sec)
    private fun datedAd(sec: Int) = listOf(
        "#EXT-X-DATERANGE:ID=\"stitched-ad-1\",CLASS=\"twitch-stitched-ad\",START-DATE=\"2026-11-15T17:49:28.406Z\"",
        at(sec), "#EXTINF:2.000,Amazon|2474283100495.0", "https://edge.example/ad-$sec.ts",
    )
    private fun datedLive(sec: Int, host: String = "edge") =
        listOf(at(sec), "#EXTINF:2.000,live", "https://$host.example/live-$sec.ts")

    @Test fun prerollIsReplacedByDateEvenThoughSequenceNumbersDiffer() {
        val backup = playlist(2091, datedLive(26, "backup"), datedLive(28, "backup"), datedLive(30, "backup"), datedLive(32, "backup"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        val out = f.filter(playlist(0, datedAd(30), datedAd(32)))
        assertEquals(listOf("https://backup.example/live-30.ts", "https://backup.example/live-32.ts"), out.uris())
        assertEquals(2, f.replacedSegments)
        assertEquals(0, f.removedSegments)
        assertTrue(f.onBackup)
        assertTrue("dates are kept for the player", out.contains(at(30)))
    }

    @Test fun backupStampedAFractionOfASecondApartStillReplacesTheAd() {
        // Seen on the TV: main stamps at .578, the backup's grid at .346.
        fun off(sec: Int) = "#EXT-X-PROGRAM-DATE-TIME:2026-11-15T17:49:%02d.346Z".format(sec)
        fun backupLive(sec: Int) = listOf(off(sec), "#EXTINF:2.000,live", "https://backup.example/live-$sec.ts")
        fun mainAd(sec: Int) = listOf(
            "#EXT-X-DATERANGE:ID=\"stitched-ad-1\",CLASS=\"twitch-stitched-ad\",START-DATE=\"2026-11-15T17:49:28.578Z\"",
            "#EXT-X-PROGRAM-DATE-TIME:2026-11-15T17:49:%02d.578Z".format(sec), "#EXTINF:2.000,Amazon|2474283100495.0", "https://edge.example/ad-$sec.ts",
        )
        val backup = playlist(2091, backupLive(28), backupLive(30), backupLive(32), prefetch = null)
        val f = AdPlaylistFilter { backup }
        val out = f.filter(playlist(0, mainAd(30), mainAd(32)))
        assertEquals(listOf("https://backup.example/live-30.ts", "https://backup.example/live-32.ts"), out.uris())
        assertEquals(2, f.replacedSegments)
        assertEquals(0, f.removedSegments)
    }

    @Test fun adStampedLessThanASegmentAfterTheLastNeverRepeatsABackupSegment() {
        // A backup segment played twice sends the audio 2 s back in time.
        val backup = playlist(2091, datedLive(28, "backup"), datedLive(30, "backup"), datedLive(32, "backup"), datedLive(34, "backup"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        val first = f.filter(playlist(0, datedAd(30), datedAd(31)))
        assertEquals(listOf("https://backup.example/live-30.ts", "https://backup.example/live-32.ts"), first.uris())
        val next = f.filter(playlist(0, datedAd(30), datedAd(31), datedAd(33)))
        assertEquals("https://backup.example/live-34.ts", next.uris().last())
        assertEquals(3, next.uris().distinct().size)
    }

    @Test fun shortSegmentAtTheSeamBetweenAdsDoesNotReportTheBreakAsUncovered() {
        // Seen on the TV: one ad ends in a 0.235 s segment and the next one starts right after it.
        fun ad(ms: String) = listOf(
            "#EXT-X-DATERANGE:ID=\"stitched-ad-1\",CLASS=\"twitch-stitched-ad\",START-DATE=\"2026-11-15T17:49:28.406Z\"",
            "#EXT-X-PROGRAM-DATE-TIME:2026-11-15T17:49:${ms}Z", "#EXTINF:2.000,Amazon|1", "https://edge.example/ad-$ms.ts",
        )
        val backup = playlist(2091, datedLive(30, "backup"), datedLive(32, "backup"), datedLive(34, "backup"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        val out = f.filter(playlist(0, ad("30.406"), ad("30.641"), ad("32.641")))
        assertEquals(listOf("https://backup.example/live-30.ts", "https://backup.example/live-32.ts"), out.uris())
        assertEquals(true, f.adAt(java.time.Instant.parse("2026-11-15T17:49:31.500Z").toEpochMilli()))
    }

    @Test fun adsAreFilledFromTheBackupsPrefetchHintsWithoutWaitingForTheFinishedSegment() {
        // Finished segments show up ~6 s later than their hints, which drains the buffer.
        val backup = playlist(2091, datedLive(28, "backup"), datedLive(30, "backup"), prefetch = "hint-32")
        val f = AdPlaylistFilter { backup }
        val out = f.filter(playlist(0, datedAd(30), datedAd(32)))
        assertEquals(listOf("https://backup.example/live-30.ts", "https://edge.example/hint-32.ts"), out.uris())
        assertTrue("the hinted segment is dated", out.contains(at(32)))
        assertEquals(2, f.replacedSegments)
    }

    @Test fun prerollAheadOfTheBackupWaitsThenFills() {
        var backup = playlist(2091, datedLive(28, "backup"), datedLive(30, "backup"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        val r1 = f.filter(playlist(0, datedAd(30), datedAd(32)))
        assertEquals(listOf("https://backup.example/live-30.ts"), r1.uris())
        assertEquals(0, f.removedSegments)
        backup = playlist(2092, datedLive(30, "backup"), datedLive(32, "backup"), prefetch = null)
        val r2 = f.filter(playlist(0, datedAd(30), datedAd(32)))
        assertEquals("https://backup.example/live-32.ts", r2.uris().last())
        assertEquals(r1.mediaSequence(), r2.mediaSequence())
        assertEquals(2, f.replacedSegments)
    }

    @Test fun backupSeveralSegmentsBehindWaitsInsteadOfDroppingTheMiddleOnes() {
        // Seen on the TV: the backup ended 3 segments (6 s) before the main playlist.
        var backup = playlist(2091, datedLive(24, "backup"), datedLive(26, "backup"), datedLive(28, "backup"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        val ads = arrayOf(datedAd(28), datedAd(30), datedAd(32), datedAd(34))
        val r1 = f.filter(playlist(0, *ads))
        assertEquals(listOf("https://backup.example/live-28.ts"), r1.uris())
        assertEquals(0, f.removedSegments)
        backup = playlist(2093, datedLive(28, "backup"), datedLive(30, "backup"), datedLive(32, "backup"), datedLive(34, "backup"), prefetch = null)
        val r2 = f.filter(playlist(0, *ads))
        assertEquals(4, r2.uris().size)
        assertEquals(0, f.removedSegments)
    }

    @Test fun deadBackupFarBehindStillDropsTheAds() {
        val backup = playlist(2091, datedLive(0, "backup"), datedLive(2, "backup"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        f.filter(playlist(0, datedAd(50), datedAd(52)))
        assertEquals(2, f.removedSegments)
    }

    @Test fun fmp4BackupSegmentsBringTheirOwnInitSegment() {
        val backupMap = "#EXT-X-MAP:URI=\"https://backup.example/init.mp4\""
        val backup = listOf("#EXTM3U", "#EXT-X-MEDIA-SEQUENCE:2091", backupMap, *datedLive(30, "backup").toTypedArray(), *datedLive(32, "backup").toTypedArray())
            .joinToString("\n")
        val f = AdPlaylistFilter { backup }
        val adWithMap = listOf("#EXT-X-DISCONTINUITY", "#EXT-X-MAP:URI=\"https://edge.example/ad-init.mp4\"") + datedAd(30)
        val out = f.filter(playlist(0, adWithMap, datedAd(32))).lines()
        assertEquals(listOf(backupMap), out.filter { it.startsWith("#EXT-X-MAP") })
        assertTrue("map comes before the first segment", out.indexOf(backupMap) < out.indexOfFirst { it.startsWith("https://") })

        val liveMap = "#EXT-X-MAP:URI=\"https://edge.example/init.mp4\""
        val after = f.filter(playlist(1, datedAd(32), listOf("#EXT-X-DISCONTINUITY", liveMap) + datedLive(34))).lines()
        assertEquals(listOf(backupMap, liveMap), after.filter { it.startsWith("#EXT-X-MAP") })
    }

    @Test fun resetStartsOverForANewSession() {
        val f = AdPlaylistFilter()
        f.filter(playlist(40, live("a"), ad("1"), live("c")))
        f.reset()
        assertFalse(f.inAdBreak)
        val text = playlist(0, live("x"), live("y"))
        assertEquals(text, f.filter(text))
    }

    @Test fun adAtReportsWhatIsPlayingAtAStreamTimeNotTheNewestSegment() {
        val backup = playlist(2091, datedLive(30, "backup"), datedLive(32, "backup"), prefetch = null)
        val f = AdPlaylistFilter { backup }
        f.filter(playlist(0, datedLive(28), datedAd(30), datedAd(32)))
        fun ms(sec: Int) = java.time.Instant.parse("2026-11-15T17:49:%02d.406Z".format(sec)).toEpochMilli()
        assertEquals("live before the break", null, f.adAt(ms(28) + 500))
        assertEquals("backup video inside the break", true, f.adAt(ms(30) + 500))
        assertEquals(true, f.adAt(ms(32) + 1_000))
        assertEquals("live after the break", null, f.adAt(ms(35)))
    }

    @Test fun failingBackupBehavesLikeNoBackup() {
        val f = AdPlaylistFilter { null }
        val out = f.filter(playlist(100, live("a"), live("b"), ad("1")))
        assertEquals(2, out.uris().size)
        assertEquals(1, f.removedSegments)
    }
}
