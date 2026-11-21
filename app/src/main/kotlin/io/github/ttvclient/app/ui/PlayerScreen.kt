package io.github.ttvclient.app.ui

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import io.github.ttvclient.app.ChatViewModel
import io.github.ttvclient.app.image.AnimationBudget
import io.github.ttvclient.app.perf.PerfSample
import io.github.ttvclient.app.player.ChatSize
import io.github.ttvclient.app.player.ChatText
import io.github.ttvclient.app.player.PlayerStats
import io.github.ttvclient.app.player.PlayerViewModel
import kotlinx.coroutines.delay

/**
 * Fullscreen live video. Any key brings up the control bar (pause, back to live, quality, chat
 * width, chat text, stats); ←/→ moves between buttons, OK acts or opens a button's menu, ↓ or Back
 * hides the bar, which also hides itself after a few idle seconds unless paused. Menu toggles stats.
 */
@Composable
fun PlayerScreen(
    player: PlayerViewModel,
    chat: ChatViewModel,
    perf: PerfSample,
    chatBudget: AnimationBudget,
    now: NowInfo? = null,
    pip: PipHost? = null,
    /** Opens the channel page (its videos); null until the channel is known. */
    onVideos: (() -> Unit)? = null,
) {
    val stats by player.stats.collectAsStateWithLifecycle()
    val messages by chat.messages.collectAsStateWithLifecycle()
    val pin by chat.pin.collectAsStateWithLifecycle()
    val activity by chat.activity.collectAsStateWithLifecycle()
    val qualities by player.qualities.collectAsStateWithLifecycle()
    val quality by player.quality.collectAsStateWithLifecycle()
    val chatSize by player.chatSize.collectAsStateWithLifecycle()
    val chatText by player.chatText.collectAsStateWithLifecycle()
    val paused by player.paused.collectAsStateWithLifecycle()
    var showHud by rememberSaveable { mutableStateOf(false) }

    var showControls by remember { mutableStateOf(true) }
    var focused by remember { mutableIntStateOf(0) }
    var menuIndex by remember { mutableStateOf<Int?>(null) }
    // Bumped on each key press; the bar hides once the latest bump goes stale.
    var poke by remember { mutableIntStateOf(0) }
    LaunchedEffect(poke, showControls, menuIndex, paused) {
        if (showControls && menuIndex == null && !paused) {
            delay(CONTROLS_IDLE_MS)
            showControls = false
        }
    }
    BackHandler(enabled = showControls) {
        if (menuIndex != null) menuIndex = null else showControls = false
    }
    // Choosing the second channel: a list over the video, driven by the same key handler.
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerIndex by remember { mutableIntStateOf(0) }
    var candidates by remember { mutableStateOf<List<io.github.ttvclient.api.LiveChannel>?>(null) }
    LaunchedEffect(pickerOpen) {
        if (pickerOpen && pip != null) {
            candidates = null
            pickerIndex = 0
            candidates = runCatching { pip.candidates() }.getOrNull().orEmpty()
        }
    }
    BackHandler(enabled = pickerOpen) { pickerOpen = false }

    // A couple of seconds of slack over the target offset, so normal jitter still reads as live.
    // Shows the real delay as soon as it is a second over the target, so the button is offered
    // (and "En vivo" is only claimed) when it is actually true.
    val behindLiveSec = if (stats.liveOffsetMs > PlayerViewModel.TARGET_LIVE_OFFSET_MS + PlayerViewModel.SHOW_BEHIND_MS) {
        (stats.liveOffsetMs / 1000).toInt().coerceAtLeast(1)
    } else 0
    val qualityIndex = (qualities.indexOf(quality) + 1).coerceAtLeast(0)
    // The pin opens by itself when a new one arrives, then folds back so it never hogs the chat.
    var pinOpen by remember { mutableStateOf(false) }
    // D-pad focus on the pin card itself: Up from the control bar, OK folds/unfolds, Down goes back.
    var pinFocused by remember { mutableStateOf(false) }
    LaunchedEffect(showControls, pin == null) { if (!showControls || pin == null) pinFocused = false }
    var pinTouched by remember { mutableIntStateOf(0) }
    LaunchedEffect(pin?.preview, pinTouched, pinOpen) {
        if (pin != null && pinOpen) {
            delay(PIN_OPEN_MS)
            pinOpen = false
        }
    }
    LaunchedEffect(pin?.preview) { pinOpen = pin != null }
    val controls = listOf(
        Control(if (paused) Icons.Play else Icons.Pause, if (paused) "Reanudar" else "Pausar"),
        Control(Icons.Live, "Ir al vivo", enabled = behindLiveSec > 0),
        Control(Icons.Quality, "Calidad", quality?.label ?: "Auto", listOf("Automática") + qualities.map { it.label }, qualityIndex),
        Control(Icons.Chat, "Chat", chatSize.label, ChatSize.entries.map { it.label }, chatSize.ordinal),
        Control(Icons.TextSize, "Texto del chat", chatText.label, ChatText.entries.map { it.label }, chatText.ordinal),
        Control(Icons.Stats, "Estadísticas", on = showHud),
    ) + listOfNotNull(
        if (pip != null) Control(
            Icons.Pip, "Segundo canal", pip.channel,
            if (pip.channel != null) listOf("Intercambiar", "Cerrar") else emptyList(), selected = -1, on = pip.channel != null,
        ) else null,
    ) + listOfNotNull(
        if (onVideos != null) Control(Icons.Videos, VIDEOS_LABEL) else null,
    ) + listOfNotNull(if (pin != null) Control(Icons.Pin, "Mensaje fijado", on = pinOpen) else null)
    LaunchedEffect(controls.size) { if (focused > controls.lastIndex) focused = controls.lastIndex }
    fun choose(control: Int, choice: Int) = when (control) {
        2 -> player.setQuality(if (choice == 0) null else qualities[choice - 1])
        3 -> player.setChatSize(ChatSize.entries[choice])
        4 -> player.setChatText(ChatText.entries[choice])
        PIP_INDEX -> if (choice == 0) pip?.onSwap() else pip?.onClose()
        else -> Unit
    }
    fun activate(i: Int) {
        val c = controls[i]
        when {
            c.choices.isNotEmpty() -> menuIndex = c.selected.coerceAtLeast(0)
            i == 0 -> player.togglePause()
            i == 1 -> player.goLive()
            i == 5 -> showHud = !showHud
            c.label == VIDEOS_LABEL -> onVideos?.invoke()
            pip != null && i == PIP_INDEX -> pickerOpen = true
            else -> { pinOpen = !pinOpen; pinTouched++ }
        }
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
                if (e.key == Key.Menu || e.key == Key.Info) { showHud = !showHud; return@onKeyEvent true }
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                val isArrow = e.key == Key.DirectionUp || e.key == Key.DirectionDown ||
                    e.key == Key.DirectionLeft || e.key == Key.DirectionRight
                if (!isOk && !isArrow) return@onKeyEvent false
                poke++
                if (pickerOpen) {
                    val n = candidates?.size ?: 0
                    when (e.key) {
                        Key.DirectionUp -> pickerIndex = (pickerIndex - 1).coerceAtLeast(0)
                        Key.DirectionDown -> pickerIndex = (pickerIndex + 1).coerceAtMost((n - 1).coerceAtLeast(0))
                        Key.DirectionLeft, Key.DirectionRight -> pickerOpen = false
                        else -> {
                            candidates?.getOrNull(pickerIndex)?.let { pip?.onPick?.invoke(it.login) }
                            pickerOpen = false
                        }
                    }
                    return@onKeyEvent true
                }
                if (!showControls) {
                    showControls = true
                    if (e.key == Key.DirectionUp && pin != null) pinFocused = true
                    return@onKeyEvent true
                }
                if (pinFocused) {
                    when (e.key) {
                        Key.DirectionUp -> Unit
                        Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight -> pinFocused = false
                        else -> { pinOpen = !pinOpen; pinTouched++ }
                    }
                    return@onKeyEvent true
                }
                val menu = menuIndex
                if (menu != null) {
                    val n = controls[focused].choices.size
                    when (e.key) {
                        Key.DirectionUp -> menuIndex = (menu - 1).coerceAtLeast(0)
                        Key.DirectionDown -> menuIndex = (menu + 1).coerceAtMost(n - 1)
                        Key.DirectionLeft, Key.DirectionRight -> menuIndex = null
                        else -> { choose(focused, menu); menuIndex = null }
                    }
                    return@onKeyEvent true
                }
                when (e.key) {
                    Key.DirectionLeft -> focused = (focused - 1).coerceAtLeast(0)
                    Key.DirectionRight -> focused = (focused + 1).coerceAtMost(controls.lastIndex)
                    Key.DirectionDown -> showControls = false
                    Key.DirectionUp -> if (pin != null) pinFocused = true
                    else -> activate(focused)
                }
                true
            },
    ) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            VideoSurface(player.player)
            if (pip?.channel != null) PipWindow(
                pip.channel, pip.preview,
                Modifier.align(Alignment.TopEnd).padding(top = 27.dp, end = 32.dp).width(352.dp).height(198.dp), // overscan-safe
            )
            if (pickerOpen) PipPicker(candidates, pickerIndex, Modifier.align(Alignment.Center))
            if (showHud) Hud(player.channel, stats, perf, Modifier.align(Alignment.TopStart))
            if (stats.adBreak) {
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 27.dp) // overscan-safe
                        .background(Color(0xB3000000), RoundedCornerShape(20.dp))
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(7.dp).background(Muted, CircleShape))
                    Spacer(Modifier.width(9.dp))
                    Text("Anuncio omitido", color = Color.White, fontSize = 14.sp)
                }
            }
            if (chatSize == ChatSize.OVERLAY) {
                // Floats above the control bar so it never moves when the bar comes and goes. The
                // gradient is drawn, not masked: no offscreen layer over the video surface.
                ChatPanel(
                    messages,
                    chatBudget,
                    textScale = chatText.scale,
                    pin = pin,
                    pinExpanded = pinOpen,
                    pinFocused = pinFocused,
                    activity = activity,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 32.dp, bottom = 96.dp) // overscan-safe, clear of the bar
                        .width(chatSize.widthDp.dp)
                        .height(330.dp)
                        .background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color(0xB30A0910), 1f to Color(0xD90A0910)))
                        .padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 4.dp),
                )
            }
            // Plain fade on a graphics layer: cheap on low-end TVs, no layout work per frame.
            val alpha by animateFloatAsState(if (showControls) 1f else 0f, tween(200), label = "controls")
            if (alpha > 0f) {
                NowHeader(
                    displayName = now?.live?.displayName ?: player.channel,
                    info = now,
                    modifier = Modifier.align(Alignment.TopStart).graphicsLayer { this.alpha = alpha },
                )
                PlayerControls(
                    channel = null,
                    status = if (paused) "En pausa" else statusLabel(stats.status),
                    behindLiveSec = behindLiveSec,
                    controls = controls,
                    gapAfter = 2,
                    focused = focused,
                    menuIndex = menuIndex,
                    modifier = Modifier.align(Alignment.BottomStart).graphicsLayer { this.alpha = alpha },
                )
            }
        }
        if (chatSize.isSide) {
            ChatPanel(
                messages,
                chatBudget,
                textScale = chatText.scale,
                pin = pin,
                    pinExpanded = pinOpen,
                    pinFocused = pinFocused,
                activity = activity,
                modifier = Modifier
                    .width(chatSize.widthDp.dp)
                    .fillMaxHeight()
                    .background(ChatBg)
                    .padding(start = 8.dp, top = 27.dp, end = 32.dp, bottom = 27.dp), // overscan-safe
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun VideoSurface(exo: ExoPlayer) {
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
                player = exo
            }
        },
        onRelease = { it.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

/** Cropped, TextureView-backed video for the home previews (see preview_player_view.xml). */
@OptIn(UnstableApi::class)
@Composable
internal fun PreviewSurface(exo: ExoPlayer) {
    AndroidView(
        factory = { ctx ->
            (android.view.LayoutInflater.from(ctx).inflate(io.github.ttvclient.app.R.layout.preview_player_view, null) as PlayerView)
                .apply { player = exo }
        },
        onRelease = { it.player = null },
        modifier = Modifier.fillMaxSize(),
    )
}

private const val CONTROLS_IDLE_MS = 5_000L
/** Position of the second-channel button in the control bar (right after the stats button). */
private const val PIP_INDEX = 6
private const val VIDEOS_LABEL = "VODs"
/** How long a new pin stays unfolded before it collapses to one line. */
private const val PIN_OPEN_MS = 8_000L

/** Null while playing: the bar only speaks up when something needs explaining. */
private fun statusLabel(status: String): String? = when {
    status.startsWith("playing") -> null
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
            "%s · %s\ndropped %d · stalls %d · buffer %.1fs · live -%.1fs · ads %d/%d%s\nCPU %.0f%% (/%d) · PSS %.0f MB · heap %.0f · native %.0f · %d fps · jank %d".format(
                java.util.Locale.US,
                s.video, s.decoder, s.droppedFrames, s.rebuffers, s.bufferMs / 1000f, s.liveOffsetMs / 1000f,
                s.adSegmentsReplaced, s.adSegmentsRemoved, if (s.adBreak) " (now)" else "",
                perf.cpuPercent, perf.cores, perf.pssMb, perf.javaHeapMb, perf.nativeHeapMb, perf.fps, perf.jankFrames,
            ),
            color = Muted,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            lineHeight = 15.sp,
        )
    }
}
