package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import io.github.ttvclient.api.Video
import kotlinx.coroutines.CancellationException

/** A clip is a short MP4: no chat, no controls. OK pauses (or replays), left and right jump 5 s. */
@Composable
fun ClipScreen(clip: Video, resolve: suspend (String) -> String) {
    val context = LocalContext.current
    val player = remember(clip.id) { ExoPlayer.Builder(context).setSeekBackIncrementMs(5_000).setSeekForwardIncrementMs(5_000).build() }
    var failed by remember(clip.id) { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { failed = true }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }
    LaunchedEffect(player) {
        try {
            player.setMediaItem(MediaItem.fromUri(resolve(clip.id)))
            player.prepare()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed = true
        }
    }
    LifecycleStartEffect(player) {
        player.play()
        onStopOrDispose { player.pause() }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Box(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(focus).focusable().onKeyEvent { e ->
            val handled = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter ||
                e.key == Key.DirectionLeft || e.key == Key.DirectionRight || e.key == Key.MediaPlayPause
            if (handled && e.type == KeyEventType.KeyUp) when (e.key) {
                Key.DirectionLeft -> player.seekBack()
                Key.DirectionRight -> player.seekForward()
                else -> if (player.playbackState == Player.STATE_ENDED) { player.seekTo(0); player.play() }
                    else { player.playWhenReady = !player.playWhenReady }
            }
            handled
        },
    ) {
        VideoSurface(player)
        Column(Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = 27.dp, end = 360.dp)) {
            Text(clip.title, color = Ink, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (failed) Text(t(R.string.clip_failed), color = Signal, fontSize = 16.sp)
        }
    }
}
