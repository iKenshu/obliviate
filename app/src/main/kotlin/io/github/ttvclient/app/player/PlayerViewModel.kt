package io.github.ttvclient.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLivePlaybackSpeedControl
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistTracker
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.upstream.ParsingLoadable
import android.os.SystemClock
import android.util.Log
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import io.github.ttvclient.app.BuildConfig
import io.github.ttvclient.stream.AdPlaylistFilter
import io.github.ttvclient.stream.BackgroundBackupPlaylist
import io.github.ttvclient.stream.LowLatencyPlaylist
import io.github.ttvclient.stream.StreamOfflineException
import io.github.ttvclient.stream.TwitchBackupPlaylist
import io.github.ttvclient.stream.TwitchStreamClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** What the HUD shows about playback; updated from player callbacks on the main thread. */
data class PlayerStats(
    val status: String = "idle",
    val video: String = "-",
    val decoder: String = "-",
    val droppedFrames: Int = 0,
    val bufferMs: Long = 0,
    val liveOffsetMs: Long = 0,
    /** Stalls after playback started; the cost of sitting close to the live edge. */
    val rebuffers: Int = 0,
    /** Twitch is playing a stitched ad right now. */
    val adBreak: Boolean = false,
    /** During the ad we play the backup playlist's live video; false = holding the last frame. */
    val adOnBackup: Boolean = false,
    /** Ad segments dropped (no backup copy) since this player started. */
    val adSegmentsRemoved: Long = 0,
    /** Ad segments replaced with backup video since this player started. */
    val adSegmentsReplaced: Long = 0,
    /** Times the playlist end moved backwards (a crash trigger); should stay 0. */
    val tailRegressions: Long = 0,
)

/**
 * Owns one ExoPlayer for a live channel. Resolves the usher URL, plays it with Media3's HLS
 * source over the app's OkHttp client, and re-resolves on errors (tokens expire, edges rotate).
 */
@OptIn(UnstableApi::class)
class PlayerViewModel(
    context: Context,
    http: OkHttpClient,
    val channel: String,
    /** 0 = let the player choose; otherwise cap the rendition height (e.g. 720 on weak TVs). */
    maxHeight: Int,
) : ViewModel() {

    private val streams = TwitchStreamClient(http)

    // Same connection pool, but no HTTP cache: video segments would just churn the 10 MB JSON cache.
    private val videoHttp = http.newBuilder().cache(null).build()

    // During ads, plays the same segments as another player type sees them (often ad-free).
    // The backup playlist is polled on its own thread, so the filter never blocks the main refresh.
    private val twitchBackup = TwitchBackupPlaylist(streams, videoHttp, channel)
    private val backup = BackgroundBackupPlaylist(twitchBackup)
    private val ads = AdPlaylistFilter(backup.let { real ->
        if (!BuildConfig.DEBUG) real else io.github.ttvclient.stream.BackupPlaylistSource {
            // Debug-only diagnostics: what does the backup return during an ad?
            val t = try { real.mediaPlaylist() } catch (e: Throwable) { Log.w("BackupDump", "backup threw $e"); throw e }
            val lines = t?.lines().orEmpty()
            Log.w("BackupDump", "backup pick=${twitchBackup.lastPick} len=${t?.length} extinf=${lines.count { it.startsWith("#EXTINF") }} pdt=${lines.count { it.startsWith("#EXT-X-PROGRAM-DATE-TIME") }} " +
                "ads=${t?.contains("stitched-ad")} seq=${lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE") }} " +
                "firstPdt=${lines.firstOrNull { it.startsWith("#EXT-X-PROGRAM-DATE-TIME") }} lastPdt=${lines.lastOrNull { it.startsWith("#EXT-X-PROGRAM-DATE-TIME") }}")
            t
        }
    })

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(
            HlsMediaSource.Factory(OkHttpDataSource.Factory(videoHttp))
                .setPlaylistParserFactory(TwitchLowLatencyParserFactory(ads))
                // When an ad has no backup copy the filter drops it and the playlist stops growing
                // for the length of the break. ExoPlayer's default gives up after 3.5 target
                // durations (7 s here) with PlaylistStuckException, and the retry fetches a new
                // token, which starts with a fresh preroll. Wait out a long break instead.
                .setPlaylistTrackerFactory { dataSource, errorPolicy, parser ->
                    DefaultHlsPlaylistTracker(dataSource, errorPolicy, parser, PLAYLIST_STUCK_COEFFICIENT)
                },
        )
        // Near the live edge there is never much buffered: start and resume as soon as ~0.5–1 s
        // is available instead of ExoPlayer's 2.5 s / 5 s defaults, which would add that much latency.
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 30_000, 500, 1_000)
                .build(),
        )
        // After a stall ExoPlayer raises the target offset; keep that step small so it settles near 2 s.
        .setLivePlaybackSpeedControl(
            DefaultLivePlaybackSpeedControl.Builder()
                .setFallbackMaxPlaybackSpeed(MAX_CATCH_UP_SPEED)
                .setTargetLiveOffsetIncrementOnRebufferMs(250)
                .build(),
        )
        .build()
        .apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                // No adaptive bitrate: 2 s from live, segments arrive as fast as they're encoded,
                // so the bandwidth estimate equals the stream bitrate and ABR walks down to 160p.
                // Play the best rendition that fits the screen (or maxHeight) instead.
                .setForceHighestSupportedBitrate(true)
                .apply { if (maxHeight > 0) setMaxVideoSize(Int.MAX_VALUE, maxHeight) }
                .build()
            playWhenReady = true
        }

    /** Quality, chat width and chat text: shared with the VOD player. */
    val options = PlayerOptions(context, player)
    val qualities: StateFlow<List<Quality>> get() = options.qualities
    val quality: StateFlow<Quality?> get() = options.quality
    val chatSize: StateFlow<ChatSize> get() = options.chatSize
    val chatText: StateFlow<ChatText> get() = options.chatText
    fun setQuality(q: Quality?) = options.setQuality(q)
    fun setChatSize(v: ChatSize) = options.setChatSize(v)
    fun toggleChat() = options.toggleChat()
    fun setChatText(v: ChatText) = options.setChatText(v)

    /** True while the viewer has paused; the stream keeps going and we fall behind live. */
    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    fun togglePause() {
        player.playWhenReady = !player.playWhenReady
    }

    /** Jump to the live edge and play, e.g. after a pause or a long rebuffer. */
    fun goLive() {
        seekToLiveEdge()
        player.playWhenReady = true
        // One seek can miss: the target segment may not have arrived yet (playback stalls and
        // ExoPlayer raises its target offset), or the playlist moved while seeking. Check the
        // result, seek again once, and as a last resort restart the stream, which starts at the edge.
        goLiveJob?.cancel()
        goLiveJob = viewModelScope.launch {
            repeat(2) { attempt ->
                delay(GO_LIVE_CHECK_MS)
                val offset = player.currentLiveOffset
                if (offset == C.TIME_UNSET || offset <= GO_LIVE_OFFSET_MS + GO_LIVE_SLACK_MS) return@launch
                if (attempt == 0) seekToLiveEdge() else load(retryDelayMs = 0)
            }
        }
    }

    private var goLiveJob: Job? = null

    /**
     * Lands [GO_LIVE_OFFSET_MS] behind the newest segment. `seekToDefaultPosition` would land at
     * the 2 s default target; the window end already includes the prefetch segments, so 1.5 s
     * still falls inside a finished segment and the next one streams in as it is encoded.
     */
    private fun seekToLiveEdge() {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return player.seekToDefaultPosition()
        val window = timeline.getWindow(player.currentMediaItemIndex, Timeline.Window())
        if (window.durationMs == C.TIME_UNSET) return player.seekToDefaultPosition()
        player.seekTo(player.currentMediaItemIndex, (window.durationMs - GO_LIVE_OFFSET_MS).coerceAtLeast(0))
    }

    private val _stats = MutableStateFlow(PlayerStats())
    val stats: StateFlow<PlayerStats> = _stats.asStateFlow()

    private var loadJob: Job? = null
    private var failures = 0
    private var lastState = Player.STATE_IDLE

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) failures = 0
                val stalled = state == Player.STATE_BUFFERING && lastState == Player.STATE_READY
                lastState = state
                update { it.copy(status = stateName(state), rebuffers = it.rebuffers + if (stalled) 1 else 0) }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                _paused.value = !playWhenReady
            }

            override fun onTracksChanged(tracks: Tracks) = options.onTracksChanged(tracks)

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    // Fell behind the playlist window (slow network, long pause): jump to live edge.
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }
                update { it.copy(status = "error ${error.errorCodeName}") }
                // Expired token (403), edge gone (404), network drop: get a fresh URL.
                load(retryDelayMs = (2_000L shl failures.coerceAtMost(4)))
                failures++
            }
        })
        if (BuildConfig.DEBUG) player.addAnalyticsListener(object : AnalyticsListener {
            // Debug-only: why does playback sometimes freeze after an ad break?
            private fun tag(t: AnalyticsListener.EventTime) = "pos=${t.currentPlaybackPositionMs} buf=${t.totalBufferedDurationMs}"
            override fun onPlaybackStateChanged(t: AnalyticsListener.EventTime, state: Int) { Log.w("PlayerDump", "state=${stateName(state)} ${tag(t)}") }
            override fun onIsPlayingChanged(t: AnalyticsListener.EventTime, isPlaying: Boolean) { Log.w("PlayerDump", "isPlaying=$isPlaying ${tag(t)}") }
            override fun onPlayerError(t: AnalyticsListener.EventTime, error: PlaybackException) { Log.w("PlayerDump", "ERROR ${error.errorCodeName} ${tag(t)}", error) }
            override fun onPositionDiscontinuity(t: AnalyticsListener.EventTime, old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                Log.w("PlayerDump", "discontinuity reason=$reason ${old.positionMs}->${new.positionMs} period ${old.periodUid != null}->${new.periodUid != null}")
            }
            override fun onLoadError(t: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData, error: java.io.IOException, wasCanceled: Boolean) {
                Log.w("PlayerDump", "LOAD ERROR ${loadEventInfo.uri.lastPathSegment} canceled=$wasCanceled", error)
            }
            override fun onDownstreamFormatChanged(t: AnalyticsListener.EventTime, mediaLoadData: MediaLoadData) {
                if (mediaLoadData.trackType == C.TRACK_TYPE_VIDEO) Log.w("PlayerDump", "format ${mediaLoadData.trackFormat?.describe()} ${tag(t)}")
            }
            override fun onVideoCodecError(t: AnalyticsListener.EventTime, e: Exception) { Log.w("PlayerDump", "VIDEO CODEC ERROR", e) }
        })
        if (BuildConfig.DEBUG) viewModelScope.launch {
            // Every 5 s: where playback is, so a freeze shows as a position that stops moving.
            while (true) {
                delay(5_000)
                Log.w("PlayerDump", "tick state=${stateName(player.playbackState)} playWhenReady=${player.playWhenReady} loading=${player.isLoading} " +
                    "pos=${player.currentPosition} buffered=${player.bufferedPosition} offset=${player.currentLiveOffset} " +
                    "ad(in=${ads.inAdBreak} backup=${ads.onBackup} replaced=${ads.replacedSegments} removed=${ads.removedSegments})")
            }
        }
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
                update { it.copy(droppedFrames = it.droppedFrames + droppedFrames) }
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
            ) = update { it.copy(decoder = decoderName) }

            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?,
            ) = update { it.copy(video = format.describe()) }
        })
        viewModelScope.launch {
            var wasInBreak = false
            var catchUpUntil = 0L
            var behindSince = 0L
            var stuckSince = 0L
            var stuckStep = 0
            var lastPos = -1L
            var lastPosAt = 0L
            var frozenStep = 0
            while (true) {
                delay(1_000)
                // An ad break buffers far more video than usual, so playback comes out of it 15 s or
                // more behind live. Once the break is over, jump to the live edge, but only if we
                // really are that far behind: a short lag is normal and a seek costs a rebuffer.
                val inBreak = ads.inAdBreak
                val now = SystemClock.elapsedRealtime()
                if (wasInBreak && !inBreak) catchUpUntil = now + CATCH_UP_WINDOW_MS
                wasInBreak = inBreak
                if (!inBreak && now < catchUpUntil) {
                    val offset = player.currentLiveOffset
                    if (offset != C.TIME_UNSET && offset > CATCH_UP_THRESHOLD_MS) {
                        catchUpUntil = 0
                        if (BuildConfig.DEBUG) Log.w("PlayerDump", "catch up: live offset ${offset}ms after the ad break, seeking to live")
                        seekToLiveEdge()
                    }
                }
                // Safety net for any freeze outside an ad break (for example the stream stays in
                // "buffering" once a break ends): first jump to the live edge, then start over with
                // a fresh token. During a break the wait is intended (see PLAYLIST_STUCK_COEFFICIENT).
                if (!inBreak && player.playWhenReady && player.playbackState == Player.STATE_BUFFERING) {
                    if (stuckSince == 0L) stuckSince = now
                    val stuckFor = now - stuckSince
                    if (stuckStep == 0 && stuckFor > STUCK_SEEK_MS) {
                        stuckStep = 1
                        if (BuildConfig.DEBUG) Log.w("PlayerDump", "stuck buffering ${stuckFor}ms, seeking to live")
                        seekToLiveEdge()
                    } else if (stuckStep == 1 && stuckFor > STUCK_RELOAD_MS) {
                        stuckSince = now
                        stuckStep = 0
                        if (BuildConfig.DEBUG) Log.w("PlayerDump", "stuck buffering ${stuckFor}ms, reloading the stream")
                        load(retryDelayMs = 0)
                    }
                } else { stuckSince = 0; stuckStep = 0 }
                // Frozen picture: the state says "playing" but the position stops moving. Seen at the
                // first backup segment of an ad break (a format switch the decoder never gets past),
                // with the buffer filling up behind it. Seek to live to make the decoder start over,
                // and reload if that doesn't unfreeze it. Applies inside ad breaks too.
                val pos = player.currentPosition
                if (pos != lastPos || !player.playWhenReady || player.playbackState != Player.STATE_READY) {
                    lastPos = pos; lastPosAt = now; frozenStep = 0
                } else {
                    val frozenFor = now - lastPosAt
                    if (frozenStep == 0 && frozenFor > FROZEN_SEEK_MS) {
                        frozenStep = 1
                        if (BuildConfig.DEBUG) Log.w("PlayerDump", "frozen at ${pos}ms for ${frozenFor}ms, seeking to live")
                        seekToLiveEdge()
                    } else if (frozenStep == 1 && frozenFor > FROZEN_RELOAD_MS) {
                        frozenStep = 0; lastPosAt = now
                        if (BuildConfig.DEBUG) Log.w("PlayerDump", "frozen at ${pos}ms for ${frozenFor}ms, reloading the stream")
                        load(retryDelayMs = 0)
                    }
                }
                // Speeding up (1.08x) takes minutes to recover a long delay. Past a threshold, skip
                // ahead instead: the stretch in between is dropped, like Twitch's own player does.
                val behind = player.currentLiveOffset
                if (!inBreak && player.playWhenReady && behind != C.TIME_UNSET && behind > AUTO_SKIP_THRESHOLD_MS) {
                    if (behindSince == 0L) behindSince = now
                    if (now - behindSince > AUTO_SKIP_AFTER_MS) {
                        behindSince = 0
                        if (BuildConfig.DEBUG) Log.w("PlayerDump", "auto skip: live offset ${behind}ms, seeking to live")
                        seekToLiveEdge()
                    }
                } else behindSince = 0
                // The banner follows what is on screen: the player runs 5-18 s behind the newest
                // segment, so ads.inAdBreak would show it that much early and hide it that much early.
                val playing = ads.adAt(playingTimeMs() ?: Long.MIN_VALUE)
                if (BuildConfig.DEBUG && (playing != null) != _stats.value.adBreak) {
                    Log.w("PlayerDump", "banner ${if (playing != null) "ON" else "OFF"} (edge inAdBreak=${ads.inAdBreak} offset=${player.currentLiveOffset}ms)")
                }
                update {
                    it.copy(
                        bufferMs = player.totalBufferedDuration,
                        liveOffsetMs = player.currentLiveOffset.takeIf { o -> o != C.TIME_UNSET } ?: 0,
                        adBreak = playing != null,
                        adOnBackup = playing == true,
                        adSegmentsRemoved = ads.removedSegments,
                        adSegmentsReplaced = ads.replacedSegments,
                        tailRegressions = ads.tailRegressions,
                    )
                }
            }
        }
    }

    /** Called when the screen becomes visible. Always fetches a fresh token. */
    fun start() = load(retryDelayMs = 0)

    /** Called when the screen is hidden: a live stream can't be resumed later anyway. */
    fun stop() {
        loadJob?.cancel()
        player.stop()
        update { it.copy(status = "stopped") }
    }

    private fun load(retryDelayMs: Long) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (retryDelayMs > 0) {
                update { it.copy(status = "${it.status}; retry in ${retryDelayMs / 1000}s") }
                delay(retryDelayMs)
            }
            update { it.copy(status = "resolving") }
            try {
                val stream = streams.resolve(channel)
                ads.reset() // new token: new session numbering, often starting with a preroll
                player.setMediaItem(
                    MediaItem.Builder()
                        .setUri(stream.masterUrl)
                        .setMimeType(MimeTypes.APPLICATION_M3U8)
                        // Twitch playlists carry no EXT-X-SERVER-CONTROL, so ExoPlayer would sit
                        // 3 target durations behind live. With prefetch segments exposed (see
                        // TwitchLowLatencyParserFactory) it can aim for ~2 s and speed up to catch up.
                        .setLiveConfiguration(
                            MediaItem.LiveConfiguration.Builder()
                                .setTargetOffsetMs(TARGET_LIVE_OFFSET_MS)
                                .setMinOffsetMs(1_000)
                                .setMinPlaybackSpeed(0.97f)
                                .setMaxPlaybackSpeed(MAX_CATCH_UP_SPEED)
                                .build(),
                        )
                        .build(),
                )
                player.prepare()
            } catch (e: CancellationException) {
                throw e
            } catch (e: StreamOfflineException) {
                update { it.copy(status = "offline") }
                load(retryDelayMs = 30_000)
            } catch (e: Exception) {
                update { it.copy(status = "resolve failed: ${e.message}") }
                load(retryDelayMs = (2_000L shl failures.coerceAtMost(4)).also { failures++ })
            }
        }
    }

    /** Stream time (epoch ms) of the frame being shown, or null before the timeline has dates. */
    private fun playingTimeMs(): Long? {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return null
        val start = timeline.getWindow(player.currentMediaItemIndex, Timeline.Window()).windowStartTimeMs
        return if (start == C.TIME_UNSET) null else start + player.currentPosition
    }

    private inline fun update(f: (PlayerStats) -> PlayerStats) { _stats.value = f(_stats.value) }

    override fun onCleared() {
        backup.close()
        player.release()
    }

    companion object {
        const val TARGET_LIVE_OFFSET_MS = 1_500L

        /** Where "Ir al vivo" lands, behind the newest (prefetch) segment. */
        private const val GO_LIVE_OFFSET_MS = 1_500L

        /** "Ir al vivo" is verified this long after the seek; more than the slack behind means it missed. */
        private const val GO_LIVE_CHECK_MS = 2_500L
        private const val GO_LIVE_SLACK_MS = 1_500L

        /** The control bar offers "Ir al vivo" once playback is this far behind the target. */
        const val SHOW_BEHIND_MS = 1_000L

        /** Behind live by more than this for [AUTO_SKIP_AFTER_MS]: skip to live instead of catching up. */
        private const val AUTO_SKIP_THRESHOLD_MS = 10_000L
        private const val AUTO_SKIP_AFTER_MS = 3_000L

        /** After an ad break, seek to live when playback is more than this far behind. */
        private const val CATCH_UP_THRESHOLD_MS = 12_000L

        /** How long after a break ends we keep checking before giving up. */
        private const val CATCH_UP_WINDOW_MS = 30_000L

        /** Stuck in buffering outside an ad break for this long: seek to live; then reload at the second. */
        private const val STUCK_SEEK_MS = 8_000L
        private const val STUCK_RELOAD_MS = 20_000L

        /** Playing but the position hasn't moved for this long: seek to live; then reload at the second. */
        private const val FROZEN_SEEK_MS = 5_000L
        private const val FROZEN_RELOAD_MS = 12_000L

        /** × the 2 s target duration: about 3 minutes, longer than Twitch's usual ad breaks. */
        const val PLAYLIST_STUCK_COEFFICIENT = 90.0
        /** Audio is time-stretched (pitch kept), so a few percent faster is barely noticeable. */
        const val MAX_CATCH_UP_SPEED = 1.08f
    }

    private fun stateName(state: Int) = when (state) {
        Player.STATE_IDLE -> "idle"
        Player.STATE_BUFFERING -> "buffering"
        Player.STATE_READY -> "playing"
        Player.STATE_ENDED -> "ended"
        else -> state.toString()
    }

    private fun Format.describe(): String {
        val fps = if (frameRate > 0) "@%.0f".format(java.util.Locale.US, frameRate) else ""
        return "${width}x$height$fps ${bitrate.takeIf { it > 0 }?.let { "${it / 1000}kbps " } ?: ""}${codecs ?: ""}".trim()
    }
}

/**
 * Feeds every media playlist through [AdPlaylistFilter] and then [LowLatencyPlaylist.rewrite]
 * before ExoPlayer parses it. Order matters: the ad filter decides which prefetch hints survive.
 */
@OptIn(UnstableApi::class)
private class TwitchLowLatencyParserFactory(private val ads: AdPlaylistFilter) : HlsPlaylistParserFactory {
    private val default = DefaultHlsPlaylistParserFactory()

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
        wrap(default.createPlaylistParser())

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?,
    ): ParsingLoadable.Parser<HlsPlaylist> = wrap(default.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist))

    // Debug-only diagnostics: when the playlist we hand ExoPlayer ends earlier than the previous
    // one, log both refreshes (before and after our filters) so the shrink can be explained.
    private var prevIn: String? = null
    private var prevOut: String? = null
    private var prevEnd = Long.MIN_VALUE
    private var dumpedAds = 0
    private var lastAdAt = 0L

    private fun wrap(parser: ParsingLoadable.Parser<HlsPlaylist>) = ParsingLoadable.Parser { uri, input ->
        val raw = input.readBytes().decodeToString()
        val text = LowLatencyPlaylist.rewrite(ads.filter(raw))
        if (BuildConfig.DEBUG) {
            dumpIfShrunk(raw, text)
            if (ads.inAdBreak && dumpedAds++ < 3) Log.w("PlaylistDump", "AD IN:\n${summary(raw)}\nAD OUT:\n${summary(text)}")
            // One compact line per refresh during and for 3 min after an ad break.
            val now = System.currentTimeMillis()
            if (ads.inAdBreak || ads.onBackup) lastAdAt = now
            if (now - lastAdAt < 180_000) Log.w("PlaylistDump", "refresh ${compact(raw)} => ${compact(text)} ad(in=${ads.inAdBreak} backup=${ads.onBackup})")
        }
        parser.parse(uri, text.byteInputStream())
    }

    @Synchronized
    private fun dumpIfShrunk(raw: String, out: String) {
        if (!out.startsWith("#EXTM3U") || "#EXTINF:" !in out) return
        val seq = out.lineSequence().firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }
            ?.substringAfter(':')?.trim()?.toLongOrNull() ?: return
        val end = seq + out.lineSequence().count { it.isNotBlank() && !it.startsWith("#") }
        if (end < prevEnd) {
            Log.w("PlaylistDump", "TAIL SHRANK end $prevEnd -> $end ads(inBreak=${ads.inAdBreak} backup=${ads.onBackup})")
            Log.w("PlaylistDump", "PREV IN:\n${summary(prevIn)}")
            Log.w("PlaylistDump", "PREV OUT:\n${summary(prevOut)}")
            Log.w("PlaylistDump", "NOW IN:\n${summary(raw)}")
            Log.w("PlaylistDump", "NOW OUT:\n${summary(out)}")
        }
        prevIn = raw; prevOut = out; prevEnd = end
    }

    /** seq, segment count, where discontinuities sit, and the first and last stamps. */
    private fun compact(text: String): String {
        val lines = text.lines()
        val seq = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')
        val dseq = lines.firstOrNull { it.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE:") }?.substringAfter(':')
        var n = 0; val disc = mutableListOf<Int>()
        for (l in lines) when { l == "#EXT-X-DISCONTINUITY" -> disc += n; l.isNotBlank() && !l.startsWith("#") -> n++ }
        val pdt = lines.filter { it.startsWith("#EXT-X-PROGRAM-DATE-TIME:") }.map { it.substringAfter(':').substringAfter('T').removeSuffix("Z") }
        val ads = lines.count { it.contains("Amazon|") || it.startsWith("#EXTINF") && !it.contains(",live") && !it.endsWith(",") }
        return "seq=$seq dseq=$dseq n=$n disc@$disc pdt=${pdt.firstOrNull()}..${pdt.lastOrNull()} adInf=$ads"
    }

    /** One short line per playlist line, with URLs cut to their tail. */
    private fun summary(text: String?): String = text.orEmpty().lines().filter { it.isNotBlank() }.joinToString("\n") {
        when {
            it.startsWith("#EXT-X-DATERANGE") -> it.take(110)
            it.startsWith("#EXT-X-TWITCH-PREFETCH:") -> "PREFETCH …" + it.takeLast(24)
            !it.startsWith("#") -> "  uri …" + it.takeLast(24)
            else -> it.take(110)
        }
    }
}
