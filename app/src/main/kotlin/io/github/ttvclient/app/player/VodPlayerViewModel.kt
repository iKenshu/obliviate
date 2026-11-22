package io.github.ttvclient.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import io.github.ttvclient.api.Video
import io.github.ttvclient.stream.TwitchStreamClient
import io.github.ttvclient.stream.VodUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** What the VOD screen shows besides the picture. */
sealed interface VodStatus {
    data object Loading : VodStatus
    data object Buffering : VodStatus
    data object Playing : VodStatus
    data object Ended : VodStatus
    /** Usher refused the video: sub-only, deleted or still processing. Not retried. */
    data class Unavailable(val subOnly: Boolean) : VodStatus
    data class Error(val message: String) : VodStatus
}

/**
 * Owns one ExoPlayer for a past broadcast, highlight or upload. Unlike live, the whole video is
 * seekable and [positionMs] drives the chat replay. Playback errors (expired token, edge gone)
 * re-resolve the playlist and continue from where it stopped.
 */
@OptIn(UnstableApi::class)
class VodPlayerViewModel(
    context: Context,
    http: OkHttpClient,
    val video: Video,
    val channel: io.github.ttvclient.app.channel.ChannelRef,
    private val progress: VodProgress,
) : ViewModel() {

    private val streams = TwitchStreamClient(http)
    private val videoHttp = http.newBuilder().cache(null).build()

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(HlsMediaSource.Factory(OkHttpDataSource.Factory(videoHttp)))
        .setSeekBackIncrementMs(SEEK_BACK_MS)
        .setSeekForwardIncrementMs(SEEK_FORWARD_MS)
        .build()
        .apply { playWhenReady = true }

    val options = PlayerOptions(context, player)

    private val _status = MutableStateFlow<VodStatus>(VodStatus.Loading)
    val status: StateFlow<VodStatus> = _status.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    /** Playhead, sampled a few times a second. The chat replay follows this. */
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    /** From the player once known; Helix's rounded duration until then. */
    private val _durationMs = MutableStateFlow(video.durationSec * 1000L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    /** Stretches where Twitch muted the audio, in playhead milliseconds. Marked on the timeline. */
    private val _mutedRanges = MutableStateFlow<List<LongRange>>(emptyList())
    val mutedRanges: StateFlow<List<LongRange>> = _mutedRanges.asStateFlow()

    private var loadJob: Job? = null
    private var loaded = false
    private var failures = 0

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_READY -> { failures = 0; _status.value = VodStatus.Playing }
                    Player.STATE_BUFFERING -> _status.value = VodStatus.Buffering
                    Player.STATE_ENDED -> { _status.value = VodStatus.Ended; saveProgress() }
                }
                player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.let { _durationMs.value = it }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                _paused.value = !playWhenReady
            }

            override fun onTracksChanged(tracks: Tracks) = options.onTracksChanged(tracks)

            override fun onPlayerError(error: PlaybackException) {
                _status.value = VodStatus.Error(error.errorCodeName)
                // Tokens expire and edges rotate: resolve again and continue where it stopped.
                load(resumeAtMs = _positionMs.value, retryDelayMs = 2_000L shl failures.coerceAtMost(4))
                failures++
            }
        })
        viewModelScope.launch {
            var ticks = 0
            while (true) {
                _positionMs.value = player.currentPosition
                if (++ticks % SAVE_EVERY_TICKS == 0 && player.isPlaying) saveProgress()
                delay(POSITION_TICK_MS)
            }
        }
    }

    /** Called when the screen becomes visible: loads once, afterwards the video waits paused. */
    fun start() {
        // Pick up where it stopped last time, a few seconds earlier so the scene has context.
        if (!loaded) load(resumeAtMs = ((progress.get(video.id)?.positionMs ?: 0L) - RESUME_REWIND_MS).coerceAtLeast(0), retryDelayMs = 0)
    }

    private fun saveProgress() {
        if (loaded) progress.save(video, channel, player.currentPosition, _durationMs.value)
    }

    /** Called when the screen is hidden. A VOD can wait, so just pause. */
    fun stop() {
        saveProgress()
        player.playWhenReady = false
    }

    fun togglePause() {
        if (player.playbackState == Player.STATE_ENDED) {
            player.seekTo(0)
            player.playWhenReady = true
        } else {
            player.playWhenReady = !player.playWhenReady
        }
    }

    fun seekBy(deltaMs: Long) = seekTo(player.currentPosition + deltaMs)

    fun seekTo(positionMs: Long) {
        val max = _durationMs.value.takeIf { it > 0 } ?: Long.MAX_VALUE
        val to = positionMs.coerceIn(0, max)
        player.seekTo(to)
        _positionMs.value = to
    }

    private fun load(resumeAtMs: Long, retryDelayMs: Long) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (retryDelayMs > 0) delay(retryDelayMs)
            if (_status.value !is VodStatus.Error) _status.value = VodStatus.Loading
            try {
                val url = streams.resolveVod(video.id)
                player.setMediaItem(
                    MediaItem.Builder().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build(),
                    resumeAtMs,
                )
                player.prepare()
                loaded = true
                _mutedRanges.value = streams.vodMutedRanges(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: VodUnavailableException) {
                _status.value = VodStatus.Unavailable(subOnly = e.code == 403)
            } catch (e: Exception) {
                _status.value = VodStatus.Error(e.message ?: e.toString())
                load(resumeAtMs, retryDelayMs = (2_000L shl failures.coerceAtMost(4)).also { failures++ })
            }
        }
    }

    override fun onCleared() {
        saveProgress()
        player.release()
    }

    companion object {
        const val SEEK_BACK_MS = 10_000L
        const val SEEK_FORWARD_MS = 30_000L
        private const val POSITION_TICK_MS = 250L
        private const val SAVE_EVERY_TICKS = 40 // every ~10 s of playback
        private const val RESUME_REWIND_MS = 5_000L

        /**
         * One scrub step on the timeline. Taps move 10 s; holding a key speeds up (the remote
         * repeats ~20 times a second), so a multi-hour VOD can be crossed in a few seconds.
         */
        fun scrubStepMs(repeatCount: Int, durationMs: Long): Long = when {
            repeatCount < 6 -> 10_000L
            repeatCount < 16 -> 30_000L
            repeatCount < 30 -> 60_000L
            else -> maxOf(120_000L, durationMs / 100)
        }
    }
}
