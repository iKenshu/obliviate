package io.github.ttvclient.stream

import java.time.Instant
import kotlin.math.abs

/**
 * Replaces or removes Twitch's server-side stitched ads in media playlists.
 *
 * Twitch inserts ad segments straight into the live playlist. Live segments are titled `live`
 * (`#EXTINF:1.000,live`); ad segments carry another title (`#EXTINF:2.002,Amazon|...`) and come
 * with `#EXT-X-DATERANGE` tags of class `twitch-stitched-ad`. This is the same detection the
 * TwitchAdSolutions `vaft` script uses.
 *
 * With a [backup] source, each ad segment is swapped for the backup segment with the same
 * `#EXT-X-PROGRAM-DATE-TIME`, which is the live video the ad covered (see [TwitchBackupPlaylist]).
 * Twitch stamps every segment, ads included, on the same 2 s grid in every player type. Sequence
 * numbers don't line up: the `site` playlist numbers each session from 0, starting with the
 * preroll, while other player types use the channel's live numbering. Segments without a date
 * fall back to matching by sequence number. Video and audio keep going, usually at a lower rendition, with an
 * `#EXT-X-DISCONTINUITY` at each switch so the decoder resets for the new resolution. When the
 * backup hasn't published a segment yet and it's at the end of the window, the filter holds it
 * back for a refresh instead of giving up on it.
 *
 * Ad segments with no backup copy are dropped. Dropping alone would break the player: HLS
 * numbers segments by position from `#EXT-X-MEDIA-SEQUENCE`, so every live segment after a
 * removed ad would take the number of a segment the player already loaded, and it would skip or
 * repeat video. So the filter numbers the segments it keeps as one gap-free sequence
 * (remembering, across refreshes, which numbers were dropped), marks the jump with
 * `#EXT-X-DISCONTINUITY`, and writes its own `#EXT-X-DISCONTINUITY-SEQUENCE`. While dropped ads
 * run, the picture holds on the last live frame.
 *
 * One instance per player; call [reset] when the player loads a new playlist URL (new token,
 * new session numbering). Twitch renditions share segment numbers and ad positions, so one
 * state serves every rendition. Thread-safe: ExoPlayer parses playlists on its loader threads,
 * which is also where the blocking [backup] fetch runs.
 * Run it before [LowLatencyPlaylist.rewrite], which turns prefetch hints into segments.
 */
class AdPlaylistFilter(private val backup: BackupPlaylistSource? = null) {
    private val lock = Any()

    private enum class Kind { LIVE, AD, BACKUP }

    /** Original sequence number → what we decided to play there, for segments still in the window. */
    private val seen = HashMap<Long, Kind>()

    /** The backup segment played in place of an ad, by sequence number. */
    private val replacements = HashMap<Long, Segment>()

    /** Kept segments that get a discontinuity in our output, still in the window. */
    private val discontinuous = HashSet<Long>()

    /** Dropped ads and kept discontinuities below the current window, already pruned from the maps. */
    private var adsBelow = 0L
    private var discontinuitiesBelow = 0L
    private var windowStart = Long.MIN_VALUE

    /** Once Twitch has sent an ad, every later playlist is renumbered. Before that, none is touched. */
    private var renumbering = false

    /** True when the last playlist ended in an ad: Twitch is in an ad break right now. */
    @Volatile var inAdBreak = false
        private set

    /** True when the newest segment we output came from the backup: the ad is being skipped with live video. */
    @Volatile var onBackup = false
        private set

    /** Ad segments dropped (no backup copy) since this filter was created. */
    @Volatile var removedSegments = 0L
        private set

    /** Ad segments replaced with backup video since this filter was created. */
    @Volatile var replacedSegments = 0L
        private set

    /** Times the end of the playlist we output moved backwards, which can crash the player. */
    @Volatile var tailRegressions = 0L
        private set

    /**
     * Stream time (epoch ms) of every dated ad segment we have decided on → true when it was swapped
     * for backup video, false when it was dropped. Lets the UI say whether what is playing right now
     * is an ad, however far behind the live edge the player is.
     */
    private val adTimes = java.util.TreeMap<Long, Boolean>()

    private var lastEnd = Long.MIN_VALUE
    private var lastFirstKept = Long.MIN_VALUE

    /** Forget everything: the next playlist starts a new session with its own numbering. */
    fun reset() = synchronized(lock) {
        lastEnd = Long.MIN_VALUE; lastFirstKept = Long.MIN_VALUE
        seen.clear(); replacements.clear(); discontinuous.clear()
        adsBelow = 0; discontinuitiesBelow = 0; windowStart = Long.MIN_VALUE
        renumbering = false; inAdBreak = false; onBackup = false
        adTimes.clear()
    }

    /**
     * What the player shows at stream time [timeMs] (epoch ms): null for live video, true for an ad
     * covered with backup video, false for an ad with nothing to show. Unlike [inAdBreak], which
     * follows the newest segment Twitch published, this follows the segment being played.
     */
    fun adAt(timeMs: Long): Boolean? = synchronized(lock) {
        val e = adTimes.floorEntry(timeMs) ?: return null
        if (timeMs < e.key + AD_SEGMENT_MS) e.value else null
    }

    fun filter(text: String): String {
        if (!text.startsWith("#EXTM3U") || EXTINF !in text) return text // master playlist or junk
        synchronized(lock) { return filterLocked(text) }
    }

    private fun filterLocked(text: String): String {
        val playlist = parse(text)
        val segments = playlist.segments

        val hasAdMarkers = AD_MARKERS.any { it in text }
        if (!renumbering && segments.none { it.isAd } && !hasAdMarkers) {
            inAdBreak = false
            onBackup = false
            return text
        }
        renumbering = true
        prune(playlist.mediaSequence)

        // Only ask the backup when there are ads we haven't decided on yet.
        val needBackup = backup != null && segments.any { it.isAd && it.seq !in seen }
        val backupSegments = if (needBackup) {
            backup?.mediaPlaylist()?.let { b -> runCatching { parse(b).segments }.getOrNull() }
        } else null
        val backupLive = backupSegments.orEmpty().filterNot { it.isAd }
        val backupTimed = backupLive.filter { it.time != null }
        val backupBySeq = backupLive.associateBy { it.seq }
        val backupLastTime = backupSegments?.lastOrNull()?.time
        val backupLastSeq = backupSegments?.lastOrNull()?.seq

        // Record what this refresh shows. Decide each segment once, when first seen, so numbers and
        // discontinuities stay stable after it scrolls out of the window.
        var cut = segments.size
        var previous: Kind? = null
        for ((i, s) in segments.withIndex()) {
            var kind = seen[s.seq]
            if (kind == null) {
                val swap = when {
                    !s.isAd -> null
                    s.time != null -> nearestByTime(backupTimed, s.time)
                    else -> backupBySeq[s.seq]
                }
                // Seen live: the backup trails the main playlist by 3 to 6 segments, so more than the
                // last couple of ads have no copy yet. Wait for any that are newer than the backup's
                // end (up to MAX_DEFER_MS); a gap in the middle of the backup is a real hole.
                val waitForBackup = if (s.time != null) {
                    backupLastTime != null && backupLastTime < s.time && s.time - backupLastTime <= MAX_DEFER_MS
                } else {
                    backupLastSeq != null && backupLastSeq < s.seq && i >= segments.size - DEFER_TAIL
                }
                if (s.isAd && swap == null && waitForBackup) {
                    cut = i // the backup should have it on the next refresh
                    break
                }
                kind = when {
                    !s.isAd -> Kind.LIVE
                    swap != null -> Kind.BACKUP.also { replacements[s.seq] = swap; replacedSegments++ }
                    else -> Kind.AD.also { removedSegments++ }
                }
                seen[s.seq] = kind
                if (s.isAd && s.time != null) {
                    adTimes[s.time] = kind == Kind.BACKUP
                    // Keep ten minutes: breaks are far shorter and the player is never that far behind.
                    while (adTimes.firstKey() < s.time - AD_HISTORY_MS) adTimes.pollFirstEntry()
                }
                val played = replacements[s.seq] ?: s
                if (kind != Kind.AD &&
                    (previous == Kind.AD || (previous != null && previous != kind) || DISCONTINUITY in played.tags)
                ) discontinuous += s.seq
            }
            previous = kind
        }

        val decided = segments.subList(0, cut)
        val kept = decided.filter { seen[it.seq] != Kind.AD }
        inAdBreak = segments.lastOrNull()?.isAd ?: false
        onBackup = decided.lastOrNull()?.let { seen[it.seq] } == Kind.BACKUP

        val firstKept = kept.firstOrNull()?.seq ?: (playlist.mediaSequence + cut)
        val outSequence = firstKept - adsBelow - seen.count { (seq, k) -> k == Kind.AD && seq < firstKept }
        val outDiscontinuities = discontinuitiesBelow + discontinuous.count { it <= firstKept }

        val out = ArrayList<String>(text.length / 40)
        for (line in playlist.header) {
            when {
                line.startsWith(MEDIA_SEQUENCE) -> out += "$MEDIA_SEQUENCE$outSequence"
                line.startsWith(DISCONTINUITY_SEQUENCE) -> Unit
                line.startsWith(MAP) -> Unit // written per segment below
                else -> out += line
            }
        }
        val insertAt = out.indexOfFirst { it.startsWith(MEDIA_SEQUENCE) }.let { if (it < 0) out.size else it + 1 }
        out.add(insertAt, "$DISCONTINUITY_SEQUENCE$outDiscontinuities")

        // fMP4 segments only decode with their own init segment. A backup segment's map usually sits
        // in the backup playlist's header, so write each segment's map wherever it changes.
        var map: String? = null
        for (s in kept) {
            val played = replacements[s.seq] ?: s
            // The first segment's discontinuity is already counted in DISCONTINUITY-SEQUENCE.
            if (s.seq in discontinuous && s.seq != firstKept) out += DISCONTINUITY
            if (played.map != null && played.map != map) {
                out += played.map
                map = played.map
            }
            out += played.tags.filterNot { it == DISCONTINUITY || it.startsWith(MAP) || it.startsWith("#EXT-X-DATERANGE") }
            out += played.uri
        }
        // During a break hints always point at ad media, so skip them while an ad segment is in the
        // window; costs a second of latency. A bare marker (an announced ad with no ad segment yet)
        // doesn't count: dropping the hints then made the playlist end move backwards, and the
        // player, already queued for the segment after the old end, crashed in HlsChunkSource with
        // IndexOutOfBounds and reloaded in a loop.
        val hints = !inAdBreak && segments.none { it.isAd } && cut == segments.size && kept.isNotEmpty()
        if (hints) out += playlist.prefetch
        val end = outSequence + kept.size + if (hints) playlist.prefetch.size else 0
        if (end < lastEnd && firstKept >= lastFirstKept) tailRegressions++
        lastEnd = end
        lastFirstKept = firstKept
        return out.joinToString("\n")
    }

    /**
     * The backup segment stamped closest to [time], within [TIME_TOLERANCE_MS]. Both playlists use the
     * same 2 s grid, but the stamps can sit a fraction of a second apart (seen live: `.578` against
     * `.346`), so an exact match never finds the segment an ad replaced.
     */
    private fun nearestByTime(candidates: List<Segment>, time: Long): Segment? =
        candidates.minByOrNull { abs(it.time!! - time) }?.takeIf { abs(it.time!! - time) <= TIME_TOLERANCE_MS }

    /**
     * Forget segments that left the window, keeping their counts. A jump past segments we never
     * saw (long pause, reconnect) counts them as live video.
     */
    private fun prune(windowFirst: Long) {
        if (windowFirst <= windowStart) return
        windowStart = windowFirst
        val gone = seen.keys.filter { it < windowFirst }
        for (seq in gone) {
            if (seen.remove(seq) == Kind.AD) adsBelow++
            replacements.remove(seq)
            if (discontinuous.remove(seq)) discontinuitiesBelow++
        }
    }

    /**
     * [time] is the segment's `#EXT-X-PROGRAM-DATE-TIME` in epoch ms, when it has one. [map] is the
     * `#EXT-X-MAP` line in effect for it (fMP4 init segment), from its own tags or anywhere above.
     */
    private class Segment(val seq: Long, val tags: List<String>, val uri: String, val isAd: Boolean, val time: Long?, val map: String?)

    private class Parsed(
        val mediaSequence: Long,
        val header: List<String>,
        val segments: List<Segment>,
        val prefetch: List<String>,
    )

    /** Splits a media playlist into header, segments (tags + URI), and trailing prefetch hints. */
    private fun parse(text: String): Parsed {
        val lines = text.lines()
        val mediaSequence = lines.firstOrNull { it.startsWith(MEDIA_SEQUENCE) }
            ?.removePrefix(MEDIA_SEQUENCE)?.trim()?.toLongOrNull() ?: 0L
        val header = ArrayList<String>()
        val segments = ArrayList<Segment>()
        val prefetch = ArrayList<String>()
        var pending = ArrayList<String>()
        var inSegments = false
        var map: String? = null
        var hintsEnded = false
        for (line in lines) {
            // Twitch puts the ad marker and a discontinuity between the hints: the hints before it
            // are live video, the ones after it are the ad's media. Exposing those as segments
            // makes the playlist end move backwards once they turn into ad segments we drop.
            if (prefetch.isNotEmpty() && (line == DISCONTINUITY || (line.startsWith("#EXT-X-DATERANGE") && AD_MARKERS.any { it in line }))) {
                hintsEnded = true
            }
            when {
                line.isBlank() -> Unit
                line.startsWith(PREFETCH) -> if (!hintsEnded) prefetch += line
                line.startsWith("#") -> {
                    if (line.startsWith(MAP)) map = line
                    if (line.startsWith(EXTINF) || line == DISCONTINUITY ||
                        line.startsWith(PROGRAM_DATE_TIME) || line.startsWith("#EXT-X-DATERANGE")
                    ) inSegments = true
                    if (inSegments) pending += line else header += line
                }
                else -> {
                    val extinf = pending.lastOrNull { it.startsWith(EXTINF) }
                    val title = extinf?.substringAfter(',', "")?.trim().orEmpty()
                    val time = pending.lastOrNull { it.startsWith(PROGRAM_DATE_TIME) }
                        ?.let { runCatching { Instant.parse(it.removePrefix(PROGRAM_DATE_TIME).trim()).toEpochMilli() }.getOrNull() }
                    segments += Segment(mediaSequence + segments.size, pending, line, isAd = !title.startsWith("live"), time, map)
                    pending = ArrayList()
                }
            }
        }
        return Parsed(mediaSequence, header, segments, prefetch)
    }

    private companion object {
        /** Half a 2 s segment: closer than this, a backup segment is the one an ad replaced. */
        const val TIME_TOLERANCE_MS = 1_000L
        const val EXTINF = "#EXTINF:"
        const val PREFETCH = "#EXT-X-TWITCH-PREFETCH:"
        const val MEDIA_SEQUENCE = "#EXT-X-MEDIA-SEQUENCE:"
        const val DISCONTINUITY_SEQUENCE = "#EXT-X-DISCONTINUITY-SEQUENCE:"
        const val DISCONTINUITY = "#EXT-X-DISCONTINUITY"
        const val PROGRAM_DATE_TIME = "#EXT-X-PROGRAM-DATE-TIME:"
        const val MAP = "#EXT-X-MAP:"
        val AD_MARKERS = listOf("stitched-ad", "twitch-stitched", "EXT-X-CUE-OUT", "twitch-maf-ad")

        /** Undated ad segments this close to the end of the window may wait a refresh for the backup. */
        const val DEFER_TAIL = 2

        /** Dated ad segments newer than the backup's end wait for it, unless it is this far behind (dead backup). */
        const val MAX_DEFER_MS = 30_000L

        /** Ads sit on the same 2 s grid as live segments; a little slack for stamps that don't. */
        const val AD_SEGMENT_MS = 2_500L
        const val AD_HISTORY_MS = 600_000L
    }
}
