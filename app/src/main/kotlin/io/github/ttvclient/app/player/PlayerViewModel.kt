package io.github.ttvclient.app.player

import android.content.Context
import io.github.ttvclient.app.AppSettings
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
import androidx.media3.exoplayer.LivePlaybackSpeedControl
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
import io.github.ttvclient.stream.CatchUpSpeed
import io.github.ttvclient.stream.ClockSkew
import io.github.ttvclient.stream.BackgroundBackupPlaylist
import io.github.ttvclient.stream.LowLatencyPlaylist
import io.github.ttvclient.stream.MasterPlaylist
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

data class PlayerStats(
    val status: String = "idle",
    val video: String = "-",
    val decoder: String = "-",
    val droppedFrames: Int = 0,
    val bufferMs: Long = 0,
    val liveOffsetMs: Long = 0,
    val rebuffers: Int = 0,
    val adBreak: Boolean = false,
    val adOnBackup: Boolean = false,
    val adSegmentsRemoved: Long = 0,
    val adSegmentsReplaced: Long = 0,
    val tailRegressions: Long = 0,
    /** Last chat message: how long it was held, and how long it took to reach the TV (clock-corrected). */
    val chatHoldMs: Long = 0,
    val chatArrivalMs: Long = 0,
)

@OptIn(UnstableApi::class)
private class CatchUpSpeedControl(private val base: LivePlaybackSpeedControl) : LivePlaybackSpeedControl by base {
    override fun getAdjustedPlaybackSpeed(liveOffsetUs: Long, bufferedDurationUs: Long) =
        CatchUpSpeed.adjust(base.getAdjustedPlaybackSpeed(liveOffsetUs, bufferedDurationUs), liveOffsetUs, bufferedDurationUs)
}

@OptIn(UnstableApi::class)
class PlayerViewModel(
    context: Context,
    http: OkHttpClient,
    val channel: String,
    maxHeight: Int?,
) : ViewModel() {

    private val streams = TwitchStreamClient(http, codecs = twitchCodecs(AppSettings(context)))

    private val videoHttp = http.newBuilder().cache(null).build()

    private val twitchBackup = TwitchBackupPlaylist(streams, videoHttp, channel)
    private val backup = BackgroundBackupPlaylist(twitchBackup)
    private val ads = AdPlaylistFilter(backup.let { real ->
        if (!BuildConfig.DEBUG) real else io.github.ttvclient.stream.BackupPlaylistSource {
            val t = try { real.mediaPlaylist() } catch (e: Throwable) { Log.w("BackupDump", "backup threw $e"); throw e }
            val lines = t?.lines().orEmpty()
            Log.w("BackupDump", "backup pick=${twitchBackup.lastPick} len=${t?.length} extinf=${lines.count { it.startsWith("#EXTINF") }} pdt=${lines.count { it.startsWith("#EXT-X-PROGRAM-DATE-TIME") }} " +
                "ads=${t?.contains("stitched-ad")} seq=${lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE") }} " +
                "firstPdt=${lines.firstOrNull { it.startsWith("#EXT-X-PROGRAM-DATE-TIME") }} lastPdt=${lines.lastOrNull { it.startsWith("#EXT-X-PROGRAM-DATE-TIME") }}")
            t
        }
    })

    private val playlists = TwitchLowLatencyParserFactory(ads)

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(
            HlsMediaSource.Factory(OkHttpDataSource.Factory(videoHttp))
                .setPlaylistParserFactory(playlists)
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
            CatchUpSpeedControl(
                DefaultLivePlaybackSpeedControl.Builder()
                    .setFallbackMaxPlaybackSpeed(MAX_CATCH_UP_SPEED)
                    .setTargetLiveOffsetIncrementOnRebufferMs(250)
                    .build(),
            ),
        )
        .build()
        .apply {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                // No adaptive bitrate: 2 s from live, segments arrive as fast as they're encoded,
                // so the bandwidth estimate equals the stream bitrate and ABR walks down to 160p.
                // Play the best rendition that fits the screen (or maxHeight) instead.
                .setForceHighestSupportedBitrate(true)
                .apply { if (maxHeight != null) setMaxVideoSize(Int.MAX_VALUE, maxHeight) }
                .build()
            playWhenReady = true
        }

    val options = PlayerOptions(context, player)
    val qualities: StateFlow<List<Quality>> get() = options.qualities
    val quality: StateFlow<Quality?> get() = options.quality
    val sourceQuality: StateFlow<Quality?> get() = options.source
    val chatSize: StateFlow<ChatSize> get() = options.chatSize
    val chatText: StateFlow<ChatText> get() = options.chatText
    val audioOnly: StateFlow<Boolean> get() = options.audioOnly
    /** Reloads: the audio-only rendition only exists in a master playlist cut down to it. */
    fun toggleAudioOnly() {
        options.toggleAudioOnly()
        playlists.audioOnly = options.audioOnly.value
        load(retryDelayMs = 0)
    }
    fun setQuality(q: Quality?) = options.setQuality(q)
    fun setChatSize(v: ChatSize) = options.setChatSize(v)
    fun toggleChat() = options.toggleChat()
    fun setChatText(v: ChatText) = options.setChatText(v)

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    fun togglePause() {
        player.playWhenReady = !player.playWhenReady
    }

    fun goLive() {
        seekToLiveEdge()
        player.playWhenReady = true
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

    private fun seekToLiveEdge() {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return player.seekToDefaultPosition()
        val window = timeline.getWindow(player.currentMediaItemIndex, Timeline.Window())
        if (window.durationMs == C.TIME_UNSET) return player.seekToDefaultPosition()
        player.seekTo(player.currentMediaItemIndex, (window.durationMs - GO_LIVE_OFFSET_MS).coerceAtLeast(0))
    }

    /** currentPosition is window-relative and drifts as the live playlist slides, even when frozen. */
    private fun periodPosition(): Long {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return player.currentPosition
        return player.currentPosition + timeline.getWindow(player.currentMediaItemIndex, Timeline.Window()).positionInFirstPeriodMs
    }

    private var underrunJob: Job? = null

    /** The TV's audio output sometimes never restarts after an underrun, freezing the picture with it. */
    private fun recoverFromUnderrun() {
        underrunJob?.cancel()
        underrunJob = viewModelScope.launch {
            delay(UNDERRUN_SETTLE_MS)
            val before = periodPosition()
            delay(UNDERRUN_CHECK_MS)
            val moved = periodPosition() - before
            if (player.playWhenReady && player.playbackState == Player.STATE_READY && moved in 0 until UNDERRUN_CHECK_MS / 10) {
                if (BuildConfig.DEBUG) Log.w("PlayerDump", "frozen after audio underrun, seeking to live")
                seekToLiveEdge()
            }
        }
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
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }
                update { it.copy(status = "error ${error.errorCodeName}") }
                load(retryDelayMs = (2_000L shl failures.coerceAtMost(4)))
                failures++
            }
        })
        if (BuildConfig.DEBUG) player.addAnalyticsListener(object : AnalyticsListener {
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
            override fun onAudioCodecError(t: AnalyticsListener.EventTime, e: Exception) { Log.w("PlayerDump", "AUDIO CODEC ERROR ${tag(t)}", e) }
            override fun onAudioSinkError(t: AnalyticsListener.EventTime, e: Exception) { Log.w("PlayerDump", "AUDIO SINK ERROR ${tag(t)}", e) }
            override fun onAudioUnderrun(t: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
                Log.w("PlayerDump", "audio underrun sink=${bufferSizeMs}ms sinceFeed=${elapsedSinceLastFeedMs}ms ${tag(t)}")
            }
            override fun onAudioPositionAdvancing(t: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) { Log.w("PlayerDump", "audio advancing ${tag(t)}") }
            override fun onAudioInputFormatChanged(t: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                Log.w("PlayerDump", "audio format ${format.sampleMimeType} ${format.sampleRate}Hz ch=${format.channelCount} ${tag(t)}")
            }
        })
        if (BuildConfig.DEBUG) viewModelScope.launch {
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

            override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) =
                recoverFromUnderrun()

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
                val pos = periodPosition()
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
                val behind = player.currentLiveOffset
                if (!inBreak && player.playWhenReady && behind != C.TIME_UNSET && behind > AUTO_SKIP_THRESHOLD_MS) {
                    if (behindSince == 0L) behindSince = now
                    if (now - behindSince > AUTO_SKIP_AFTER_MS) {
                        behindSince = 0
                        if (BuildConfig.DEBUG) Log.w("PlayerDump", "auto skip: live offset ${behind}ms, seeking to live")
                        seekToLiveEdge()
                    }
                } else behindSince = 0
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
                        chatHoldMs = lastChatHoldMs,
                        chatArrivalMs = lastChatArrivalMs,
                    )
                }
            }
        }
    }

    fun start() = load(retryDelayMs = 0)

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
                ads.reset()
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

    private fun playingTimeMs(): Long? {
        val timeline = player.currentTimeline
        if (timeline.isEmpty) return null
        val start = timeline.getWindow(player.currentMediaItemIndex, Timeline.Window()).windowStartTimeMs
        // Back to Twitch's clock, which ad times are in.
        return if (start == C.TIME_UNSET) null else start + player.currentPosition - playlists.clockSkewMs
    }

    /**
     * How long chat should hold a message sent at [sentAtMs] (Twitch clock) so it appears when the
     * picture reaches that moment. The video shows Twitch's present minus [PlayerStats.liveOffsetMs],
     * and the TV clock runs [ClockSkew] ahead of Twitch's.
     */
    @Volatile private var lastChatHoldMs = 0L
    @Volatile private var lastChatArrivalMs = 0L

    fun chatHoldMs(sentAtMs: Long): Long {
        val s = _stats.value
        val now = System.currentTimeMillis()
        lastChatArrivalMs = now - playlists.clockSkewMs - sentAtMs
        val hold = if (_paused.value || s.status != "playing") 0
        else (sentAtMs + playlists.clockSkewMs + s.liveOffsetMs - now).coerceIn(0, MAX_CHAT_HOLD_MS)
        lastChatHoldMs = hold
        return hold
    }

    private inline fun update(f: (PlayerStats) -> PlayerStats) { _stats.value = f(_stats.value) }

    override fun onCleared() {
        backup.close()
        player.release()
    }

    companion object {
        const val TARGET_LIVE_OFFSET_MS = 1_500L

        private const val GO_LIVE_OFFSET_MS = 1_500L

        private const val GO_LIVE_CHECK_MS = 2_500L
        private const val GO_LIVE_SLACK_MS = 1_500L

        const val SHOW_BEHIND_MS = 1_000L

        /** A stalled or spiking offset must not strand chat for long. */
        private const val MAX_CHAT_HOLD_MS = 6_000L

        private const val AUTO_SKIP_THRESHOLD_MS = 10_000L
        private const val AUTO_SKIP_AFTER_MS = 3_000L

        private const val CATCH_UP_THRESHOLD_MS = 12_000L

        private const val CATCH_UP_WINDOW_MS = 30_000L

        private const val STUCK_SEEK_MS = 8_000L
        private const val STUCK_RELOAD_MS = 20_000L

        private const val UNDERRUN_SETTLE_MS = 500L
        private const val UNDERRUN_CHECK_MS = 1_000L
        private const val FROZEN_SEEK_MS = 2_500L
        private const val FROZEN_RELOAD_MS = 12_000L

        // Times the target duration (1-2 s): a dropped ad break can freeze the playlist for minutes.
        const val PLAYLIST_STUCK_COEFFICIENT = 270.0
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

@OptIn(UnstableApi::class)
private class TwitchLowLatencyParserFactory(private val ads: AdPlaylistFilter) : HlsPlaylistParserFactory {
    private val default = DefaultHlsPlaylistParserFactory()

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
        wrap(default.createPlaylistParser())

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?,
    ): ParsingLoadable.Parser<HlsPlaylist> = wrap(default.createPlaylistParser(multivariantPlaylist, previousMediaPlaylist))

    private var prevIn: String? = null
    private var prevOut: String? = null
    private var prevEnd = Long.MIN_VALUE
    private var dumpedAds = 0
    private var lastAdAt = 0L

    @Volatile var audioOnly = false

    @Volatile var clockSkewMs = 0L
        private set

    private fun wrap(parser: ParsingLoadable.Parser<HlsPlaylist>) = ParsingLoadable.Parser { uri, input ->
        val raw = input.readBytes().decodeToString()
        if ("#EXT-X-STREAM-INF" in raw) {
            clockSkewMs = ClockSkew.fromMaster(raw, System.currentTimeMillis()) ?: 0
            Log.i("PerfHud", "clock_skew_ms=$clockSkewMs")
        }
        val shifted = ClockSkew.shift(LowLatencyPlaylist.rewrite(ads.filter(raw)), clockSkewMs)
        val text = if (audioOnly && "#EXT-X-STREAM-INF" in shifted) MasterPlaylist.audioOnly(shifted) else shifted
        if (BuildConfig.DEBUG) {
            dumpIfShrunk(raw, text)
            if (ads.inAdBreak && dumpedAds++ < 3) Log.w("PlaylistDump", "AD IN:\n${summary(raw)}\nAD OUT:\n${summary(text)}")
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

    private fun summary(text: String?): String = text.orEmpty().lines().filter { it.isNotBlank() }.joinToString("\n") {
        when {
            it.startsWith("#EXT-X-DATERANGE") -> it.take(110)
            it.startsWith("#EXT-X-TWITCH-PREFETCH:") -> "PREFETCH …" + it.takeLast(24)
            !it.startsWith("#") -> "  uri …" + it.takeLast(24)
            else -> it.take(110)
        }
    }
}
