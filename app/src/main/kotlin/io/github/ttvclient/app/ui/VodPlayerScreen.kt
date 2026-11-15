package io.github.ttvclient.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import io.github.ttvclient.app.ChatViewModel
import io.github.ttvclient.app.image.AnimationBudget
import io.github.ttvclient.app.player.ChatSize
import io.github.ttvclient.app.player.ChatText
import io.github.ttvclient.app.player.VodPlayerViewModel
import io.github.ttvclient.app.player.VodStatus
import kotlinx.coroutines.delay

/**
 * A past broadcast with its chat replayed beside it, in step with the picture. Same bar as live,
 * with a progress line and −10 s / +30 s buttons in place of the live pill. While the bar is hidden
 * ←/→ seek directly; the remote's rewind, fast-forward and play/pause keys work at any time.
 */
@Composable
fun VodPlayerScreen(
    player: VodPlayerViewModel,
    chat: ChatViewModel,
    channelName: String,
    chatBudget: AnimationBudget,
) {
    val status by player.status.collectAsStateWithLifecycle()
    val paused by player.paused.collectAsStateWithLifecycle()
    val positionMs by player.positionMs.collectAsStateWithLifecycle()
    val durationMs by player.durationMs.collectAsStateWithLifecycle()
    val messages by chat.messages.collectAsStateWithLifecycle()
    val qualities by player.options.qualities.collectAsStateWithLifecycle()
    val quality by player.options.quality.collectAsStateWithLifecycle()
    val chatSize by player.options.chatSize.collectAsStateWithLifecycle()
    val chatText by player.options.chatText.collectAsStateWithLifecycle()

    var showControls by remember { mutableStateOf(true) }
    var focused by remember { mutableIntStateOf(1) }
    var menuIndex by remember { mutableStateOf<Int?>(null) }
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

    val qualityIndex = (qualities.indexOf(quality) + 1).coerceAtLeast(0)
    val controls = listOf(
        Control(Icons.Replay10, "Retroceder 10 s"),
        Control(if (paused) Icons.Play else Icons.Pause, if (paused) "Reanudar" else "Pausar"),
        Control(Icons.Forward30, "Avanzar 30 s"),
        Control(Icons.Quality, "Calidad", quality?.label ?: "Auto", listOf("Automática") + qualities.map { it.label }, qualityIndex),
        Control(Icons.Chat, "Chat", chatSize.label, ChatSize.entries.map { it.label }, chatSize.ordinal),
        Control(Icons.TextSize, "Texto del chat", chatText.label, ChatText.entries.map { it.label }, chatText.ordinal),
    )
    fun choose(control: Int, choice: Int) = when (control) {
        3 -> player.options.setQuality(if (choice == 0) null else qualities[choice - 1])
        4 -> player.options.setChatSize(ChatSize.entries[choice])
        5 -> player.options.setChatText(ChatText.entries[choice])
        else -> Unit
    }
    fun activate(i: Int) {
        val c = controls[i]
        when {
            c.choices.isNotEmpty() -> menuIndex = c.selected
            i == 0 -> player.seekBy(-VodPlayerViewModel.SEEK_BACK_MS)
            i == 1 -> player.togglePause()
            i == 2 -> player.seekBy(VodPlayerViewModel.SEEK_FORWARD_MS)
        }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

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
                // Media keys act straight away, bar or not.
                when (e.key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { player.togglePause(); poke++; return@onKeyEvent true }
                    Key.MediaRewind -> { player.seekBy(-VodPlayerViewModel.SEEK_BACK_MS); showControls = true; poke++; return@onKeyEvent true }
                    Key.MediaFastForward -> { player.seekBy(VodPlayerViewModel.SEEK_FORWARD_MS); showControls = true; poke++; return@onKeyEvent true }
                }
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                val isArrow = e.key == Key.DirectionUp || e.key == Key.DirectionDown ||
                    e.key == Key.DirectionLeft || e.key == Key.DirectionRight
                if (!isOk && !isArrow) return@onKeyEvent false
                poke++
                if (!showControls) {
                    // Hidden bar: ←/→ seek and show where we landed; anything else just shows the bar.
                    when (e.key) {
                        Key.DirectionLeft -> player.seekBy(-VodPlayerViewModel.SEEK_BACK_MS)
                        Key.DirectionRight -> player.seekBy(VodPlayerViewModel.SEEK_BACK_MS)
                        else -> Unit
                    }
                    showControls = true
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
                    Key.DirectionUp -> Unit
                    else -> activate(focused)
                }
                true
            },
    ) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            VideoSurface(player.player)
            (status as? VodStatus.Unavailable)?.let { u ->
                Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Caps(if (u.subOnly) "Solo para suscriptores" else "Video no disponible", Ink, 28.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (u.subOnly) "Twitch solo deja ver este video a los suscriptores del canal."
                        else "Puede que se haya borrado o que aún se esté procesando.",
                        color = Muted, fontSize = 16.sp,
                    )
                }
            }
            val alpha by animateFloatAsState(if (showControls) 1f else 0f, tween(200), label = "controls")
            if (alpha > 0f) {
                PlayerControls(
                    channel = "$channelName · ${player.video.title}",
                    status = if (paused && status == VodStatus.Playing) "En pausa" else vodStatusLabel(status),
                    behindLiveSec = null,
                    controls = controls,
                    gapAfter = 3,
                    focused = focused,
                    menuIndex = menuIndex,
                    modifier = Modifier.align(Alignment.BottomStart).graphicsLayer { this.alpha = alpha },
                    above = { Progress(positionMs, durationMs) },
                )
            }
        }
        if (chatSize != ChatSize.HIDDEN) {
            ChatPanel(
                messages,
                chatBudget,
                textScale = chatText.scale,
                modifier = Modifier
                    .width(chatSize.widthDp.dp)
                    .fillMaxHeight()
                    .background(ChatBg)
                    .padding(start = 8.dp, top = 27.dp, end = 32.dp, bottom = 27.dp), // overscan-safe
            )
        }
    }
}

/** Elapsed · thin bar · total. The bar is two boxes: no canvas, nothing to lay out per frame. */
@Composable
private fun Progress(positionMs: Long, durationMs: Long) {
    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(duration((positionMs / 1000).toInt()), color = Ink, fontSize = 13.sp, fontFamily = Display)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(4.dp).background(Color(0x40F2F2EE), RoundedCornerShape(2.dp))) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Ink, RoundedCornerShape(2.dp)))
        }
        Spacer(Modifier.width(12.dp))
        Text(duration((durationMs / 1000).toInt()), color = Muted, fontSize = 13.sp, fontFamily = Display)
    }
}

private const val CONTROLS_IDLE_MS = 5_000L

private fun vodStatusLabel(s: VodStatus): String? = when (s) {
    VodStatus.Playing -> null
    VodStatus.Loading -> "Conectando…"
    VodStatus.Buffering -> "Cargando…"
    VodStatus.Ended -> "Fin del video"
    is VodStatus.Unavailable -> null
    is VodStatus.Error -> "Error de reproducción · reintentando"
}
