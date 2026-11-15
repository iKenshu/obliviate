package io.github.ttvclient.app.ui

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import io.github.ttvclient.app.ChatViewModel
import io.github.ttvclient.app.image.AnimationBudget
import io.github.ttvclient.app.perf.PerfSample
import io.github.ttvclient.app.player.PlayerStats
import io.github.ttvclient.app.player.PlayerViewModel
import kotlinx.coroutines.delay

/**
 * Fullscreen live video with no overlay. OK or any arrow brings up the lower third (channel and
 * EN VIVO mark) for a few seconds; OK also toggles the chat panel. Menu toggles the debug HUD.
 */
@Composable
fun PlayerScreen(
    player: PlayerViewModel,
    chat: ChatViewModel,
    perf: PerfSample,
    chatBudget: AnimationBudget,
) {
    val stats by player.stats.collectAsStateWithLifecycle()
    val messages by chat.messages.collectAsStateWithLifecycle()
    var showChat by rememberSaveable { mutableStateOf(true) }
    var showHud by rememberSaveable { mutableStateOf(false) }
    // Bumped on each key press; the lower third shows while the latest bump is fresh.
    var poke by remember { mutableIntStateOf(1) }
    var showLowerThird by remember { mutableStateOf(true) }
    LaunchedEffect(poke) {
        showLowerThird = true
        delay(LOWER_THIRD_MS)
        showLowerThird = false
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    // Live video can't be resumed later: drop it when hidden, fetch a fresh token when shown.
    LifecycleStartEffect(player) {
        player.start()
        onStopOrDispose { player.stop() }
    }

    Row(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyUp) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { showChat = !showChat; poke++; true }
                    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight -> { poke++; true }
                    Key.Menu, Key.Info -> { showHud = !showHud; true }
                    else -> false
                }
            },
    ) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            VideoSurface(player)
            if (showHud) Hud(player.channel, stats, perf, Modifier.align(Alignment.TopStart))
            // Plain fade on a graphics layer: cheap on low-end TVs, no layout work per frame.
            val alpha by animateFloatAsState(if (showLowerThird) 1f else 0f, tween(200), label = "lowerThird")
            if (alpha > 0f) {
                LowerThird(player.channel, stats.status, Modifier.align(Alignment.BottomStart).graphicsLayer { this.alpha = alpha })
            }
        }
        if (showChat) {
            ChatPanel(
                messages,
                chatBudget,
                Modifier
                    .width(360.dp)
                    .fillMaxHeight()
                    .background(Panel)
                    .padding(start = 8.dp, top = 27.dp, end = 40.dp, bottom = 27.dp), // overscan-safe
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(vm: PlayerViewModel) {
    AndroidView(
        factory = { ctx ->
            // PlayerView uses a SurfaceView: frames go straight to a hardware overlay, without
            // passing through Compose's render thread, which is what cheap TVs need.
            PlayerView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                player = vm.player
            }
        },
        onRelease = { it.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun LowerThird(channel: String, status: String, modifier: Modifier) {
    Row(
        modifier.padding(start = 48.dp, bottom = 40.dp).height(IntrinsicSize.Min),
    ) {
        Box(Modifier.fillMaxHeight().background(Signal).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Caps("En vivo", Ink, 16.sp)
        }
        Column(Modifier.background(Panel).padding(horizontal = 20.dp, vertical = 10.dp)) {
            Caps(channel, Ink, 30.sp)
            Text(statusLabel(status), color = Muted, fontSize = 14.sp, maxLines = 1)
        }
    }
}

private const val LOWER_THIRD_MS = 4_000L

private fun statusLabel(status: String): String = when {
    status.startsWith("playing") -> "Reproduciendo"
    status.startsWith("buffering") -> "Cargando…"
    status.startsWith("error") -> "Error de reproducción · reintentando"
    status.startsWith("ended") -> "La transmisión terminó"
    else -> "Conectando…"
}

@Composable
private fun Hud(channel: String, s: PlayerStats, perf: PerfSample, modifier: Modifier) {
    Column(
        modifier
            .padding(start = 32.dp, top = 20.dp)
            .background(Color(0xB3000000), RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text("#$channel · ${s.status}", color = Color.White, fontSize = 14.sp)
        Text(
            "%s · %s\ndropped %d · stalls %d · buffer %.1fs · live -%.1fs\nCPU %.0f%% (/%d) · PSS %.0f MB · heap %.0f · native %.0f · %d fps · jank %d".format(
                java.util.Locale.US,
                s.video, s.decoder, s.droppedFrames, s.rebuffers, s.bufferMs / 1000f, s.liveOffsetMs / 1000f,
                perf.cpuPercent, perf.cores, perf.pssMb, perf.javaHeapMb, perf.nativeHeapMb, perf.fps, perf.jankFrames,
            ),
            color = Muted,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            lineHeight = 15.sp,
        )
    }
}
