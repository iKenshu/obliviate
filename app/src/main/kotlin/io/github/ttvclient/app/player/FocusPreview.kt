package io.github.ttvclient.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import io.github.ttvclient.stream.TwitchStreamClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * One muted ExoPlayer that plays the focused live card on the home screen. Quality is capped at
 * [maxHeight] and 30 fps to keep CPU down; playback stops by itself after [MAX_PLAY_MS]; no ad filtering and no
 * low-latency tricks: it is a few seconds of picture, muted, and is dropped as soon as focus moves.
 */
@OptIn(UnstableApi::class)
class FocusPreview(
    context: Context,
    http: OkHttpClient,
    private val maxHeight: Int = 480,
    /** Stop by itself after this long; null keeps playing (the picture-in-picture window) and retries on errors. */
    private val maxPlayMs: Long? = MAX_PLAY_MS,
) {
    private val streams = TwitchStreamClient(http)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    val player: ExoPlayer = ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(HlsMediaSource.Factory(OkHttpDataSource.Factory(http.newBuilder().cache(null).build())))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(3_000, 8_000, 500, 1_000).build())
        .build()
        .apply {
            volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setForceHighestSupportedBitrate(true)
                .setMaxVideoSize(Int.MAX_VALUE, maxHeight)
                // Same 720p, half the frames to decode and composite; a still-moving preview needs no 60.
                .setMaxVideoFrameRate(30)
                .build()
            playWhenReady = true
        }

    /** The channel being previewed; null when idle. */
    var channel: String? by mutableStateOf(null)
        private set

    /** True once the first frame of [channel] is on screen. */
    var showing: Boolean by mutableStateOf(false)
        private set

    init {
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() { if (channel != null) showing = true }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // A long-lived window outlasts tokens and edge rotations: resolve again shortly.
                val c = channel ?: return
                if (maxPlayMs != null) return
                scope.launch {
                    delay(RETRY_MS)
                    if (channel == c) { channel = null; play(c) }
                }
            }
        })
    }

    fun play(login: String) {
        if (channel == login) return
        stop()
        channel = login
        job = scope.launch {
            try {
                val stream = streams.resolve(login)
                player.setMediaItem(MediaItem.Builder().setUri(stream.masterUrl).setMimeType(MimeTypes.APPLICATION_M3U8).build())
                player.prepare()
                // A preview is a peek, not a viewing: after a while the card goes back to its still.
                if (maxPlayMs != null) {
                    delay(maxPlayMs)
                    stop(login)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Offline or rate limited: the card just keeps its still thumbnail.
                if (channel == login) channel = null
            }
        }
    }

    fun stop(login: String? = null) {
        if (login != null && channel != login) return
        job?.cancel()
        job = null
        channel = null
        showing = false
        player.stop()
        player.clearMediaItems()
    }

    private companion object {
        const val MAX_PLAY_MS = 15_000L
        const val RETRY_MS = 3_000L
    }

    fun release() {
        scope.cancel()
        player.release()
    }
}
