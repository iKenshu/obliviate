package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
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
import kotlin.math.abs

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
    val mutedRanges by player.mutedRanges.collectAsStateWithLifecycle()
    val chapters by player.chapters.collectAsStateWithLifecycle()
    val chapterIndex = chapters.indexOfLast { it.startMs <= positionMs }.coerceAtLeast(0)
    val messages by chat.messages.collectAsStateWithLifecycle()
    val qualities by player.options.qualities.collectAsStateWithLifecycle()
    val quality by player.options.quality.collectAsStateWithLifecycle()
    val savedChat by player.options.chatSize.collectAsStateWithLifecycle()
    val chatSize = if (savedChat == ChatSize.OVERLAY) ChatSize.NORMAL else savedChat
    val vodChatSizes = ChatSize.entries.filter { it != ChatSize.OVERLAY }
    val chatText by player.options.chatText.collectAsStateWithLifecycle()
    val sleep by Sleep.timer.collectAsStateWithLifecycle()

    var showControls by remember { mutableStateOf(true) }
    var focused by remember { mutableIntStateOf(1) }
    var menuIndex by remember { mutableStateOf<Int?>(null) }
    var poke by remember { mutableIntStateOf(0) }
    var onTimeline by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(poke, showControls, menuIndex, paused) {
        if (showControls && menuIndex == null && !paused) {
            delay(CONTROLS_IDLE_MS)
            showControls = false
            onTimeline = false
        }
    }
    LaunchedEffect(scrubMs) {
        val target = scrubMs ?: return@LaunchedEffect
        delay(SCRUB_COMMIT_MS)
        player.seekTo(target)
        scrubMs = null
    }
    BackHandler(enabled = showControls) {
        when {
            menuIndex != null -> menuIndex = null
            scrubMs != null -> scrubMs = null
            else -> { showControls = false; onTimeline = false }
        }
    }

    val qualityIndex = (qualities.indexOf(quality) + 1).coerceAtLeast(0)
    val controls = listOf(
        Control(ControlKind.SeekBack, Icons.Replay10, t(R.string.rewind_10)),
        Control(ControlKind.PlayPause, if (paused) Icons.Play else Icons.Pause, if (paused) t(R.string.resume) else t(R.string.pause)),
        Control(ControlKind.SeekForward, Icons.Forward30, t(R.string.forward_30)),
        Control(ControlKind.Quality, Icons.Quality, t(R.string.quality), quality?.label ?: t(R.string.auto), listOf(t(R.string.automatic)) + qualities.map { it.label }, qualityIndex),
        Control(ControlKind.ChatSize, Icons.Chat, t(R.string.chat), chatSize.label, vodChatSizes.map { it.label }, vodChatSizes.indexOf(chatSize)),
        Control(ControlKind.ChatText, Icons.TextSize, t(R.string.chat_text), chatText.label, ChatText.entries.map { it.label }, chatText.ordinal),
        sleepControl(sleep),
    ) + listOfNotNull(
        if (chapters.size > 1) Control(ControlKind.Chapters, Icons.Chapters, t(R.string.chapters), chapters[chapterIndex].title, chapters.map { it.title }, chapterIndex, choiceImages = chapters.map { it.boxArtUrl }) else null,
    )
    fun choose(control: ControlKind, choice: Int) = when (control) {
        ControlKind.Quality -> player.options.setQuality(if (choice == 0) null else qualities[choice - 1])
        ControlKind.ChatSize -> player.options.setChatSize(vodChatSizes[choice])
        ControlKind.ChatText -> player.options.setChatText(ChatText.entries[choice])
        ControlKind.Sleep -> Sleep.choose(choice)
        ControlKind.Chapters -> player.seekTo(chapters[choice].startMs)
        else -> Unit
    }
    fun activate(i: Int) {
        val c = controls[i]
        when {
            c.choices.isNotEmpty() -> menuIndex = c.selected
            c.kind == ControlKind.SeekBack -> player.seekBy(-VodPlayerViewModel.SEEK_BACK_MS)
            c.kind == ControlKind.PlayPause -> player.togglePause()
            c.kind == ControlKind.SeekForward -> player.seekBy(VodPlayerViewModel.SEEK_FORWARD_MS)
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
                val horizontal = e.key == Key.DirectionLeft || e.key == Key.DirectionRight
                if (horizontal && menuIndex == null && (!showControls || onTimeline)) {
                    if (e.type == KeyEventType.KeyDown) {
                        val step = VodPlayerViewModel.scrubStepMs(e.nativeKeyEvent.repeatCount, durationMs)
                        val from = scrubMs ?: positionMs
                        val max = durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE
                        scrubMs = (from + if (e.key == Key.DirectionLeft) -step else step).coerceIn(0, max)
                        showControls = true
                        onTimeline = true
                        poke++
                    }
                    return@onKeyEvent true
                }
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                val isArrow = e.key == Key.DirectionUp || e.key == Key.DirectionDown || horizontal
                // Swallow the key down too, or Compose looks for focus off-screen and loses it.
                if (e.type == KeyEventType.KeyDown) return@onKeyEvent isOk || isArrow
                if (e.type != KeyEventType.KeyUp) return@onKeyEvent false
                when (e.key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { player.togglePause(); poke++; return@onKeyEvent true }
                    Key.MediaRewind -> { player.seekBy(-VodPlayerViewModel.SEEK_BACK_MS); showControls = true; poke++; return@onKeyEvent true }
                    Key.MediaFastForward -> { player.seekBy(VodPlayerViewModel.SEEK_FORWARD_MS); showControls = true; poke++; return@onKeyEvent true }
                }
                if (!isOk && !isArrow) return@onKeyEvent false
                poke++
                if (!showControls) {
                    showControls = true
                    return@onKeyEvent true
                }
                if (onTimeline) {
                    when (e.key) {
                        Key.DirectionDown -> { scrubMs?.let(player::seekTo); scrubMs = null; onTimeline = false }
                        Key.DirectionUp -> Unit
                        else -> {
                            val target = scrubMs
                            if (target != null) { player.seekTo(target); scrubMs = null } else player.togglePause()
                        }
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
                        else -> { choose(controls[focused].kind, menu); menuIndex = null }
                    }
                    return@onKeyEvent true
                }
                when (e.key) {
                    Key.DirectionLeft -> focused = (focused - 1).coerceAtLeast(0)
                    Key.DirectionRight -> focused = (focused + 1).coerceAtMost(controls.lastIndex)
                    Key.DirectionDown -> showControls = false
                    Key.DirectionUp -> onTimeline = true
                    else -> activate(focused)
                }
                true
            },
    ) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            VideoSurface(player.player)
            (status as? VodStatus.Unavailable)?.let { u ->
                Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Caps(if (u.subOnly) t(R.string.sub_only) else t(R.string.video_unavailable), Ink, 28.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (u.subOnly) t(R.string.sub_only_detail)
                        else t(R.string.unavailable_detail),
                        color = Muted, fontSize = 16.sp,
                    )
                }
            }
            val alpha by animateFloatAsState(if (showControls) 1f else 0f, tween(200), label = "controls")
            if (alpha > 0f) {
                PlayerControls(
                    channel = "$channelName · ${player.video.title}" + if (chapters.size > 1) " · ${chapters[chapterIndex].title}" else "",
                    status = if (paused && status == VodStatus.Playing) t(R.string.paused) else vodStatusLabel(status),
                    behindLiveSec = null,
                    controls = controls,
                    gapAfter = 3,
                    focused = if (onTimeline) -1 else focused,
                    menuIndex = menuIndex,
                    modifier = Modifier.align(Alignment.BottomStart).graphicsLayer { this.alpha = alpha },
                    above = { Timeline(positionMs, durationMs, scrubMs, mutedRanges, chapters.drop(1).map { it.startMs }, focused = onTimeline) },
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
                    .padding(start = 8.dp, top = 27.dp, end = 32.dp, bottom = 27.dp),
            )
        }
    }
}

@Composable
private fun Timeline(positionMs: Long, durationMs: Long, scrubMs: Long?, muted: List<LongRange>, chapterStarts: List<Long>, focused: Boolean) {
    fun fractionOf(ms: Long) = if (durationMs > 0) (ms.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val pointMs = scrubMs ?: positionMs
    val barHeight by animateDpAsState(if (focused) 8.dp else 4.dp, tween(120), label = "bar")
    val headSize by animateDpAsState(if (focused) 18.dp else 10.dp, tween(120), label = "head")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(duration((positionMs / 1000).toInt()), color = Ink, fontSize = 16.sp, fontFamily = Display)
        Spacer(Modifier.width(14.dp))
        BoxWithConstraints(Modifier.weight(1f).height(18.dp), contentAlignment = Alignment.CenterStart) {
            val width = maxWidth
            Box(Modifier.fillMaxWidth().height(barHeight).background(Color(0x40F2F2EE), RoundedCornerShape(4.dp))) {
                Box(Modifier.fillMaxWidth(fractionOf(positionMs)).fillMaxHeight().background(Ink, RoundedCornerShape(4.dp)))
                for (r in muted) {
                    val a = fractionOf(r.first)
                    Box(
                        Modifier.offset(x = width * a).width(maxOf(3.dp, width * (fractionOf(r.last) - a)))
                            .fillMaxHeight().background(MutedMark),
                    )
                }
                for (c in chapterStarts) Box(Modifier.offset(x = width * fractionOf(c)).width(2.dp).fillMaxHeight().background(Color.Black))
                if (scrubMs != null) {
                    val a = fractionOf(minOf(positionMs, scrubMs))
                    val b = fractionOf(maxOf(positionMs, scrubMs))
                    Box(
                        Modifier.offset(x = width * a).width(width * (b - a)).fillMaxHeight()
                            .background(Signal.copy(alpha = 0.6f)),
                    )
                }
            }
            val headX = width * fractionOf(pointMs)
            Box(
                Modifier.offset(x = headX - headSize / 2).size(headSize)
                    .background(if (scrubMs != null) Signal else Ink, CircleShape),
            )
            if (focused) {
                val label = buildString {
                    append(duration((pointMs / 1000).toInt()))
                    if (scrubMs != null) {
                        val d = ((scrubMs - positionMs) / 1000).toInt()
                        append("  ").append(if (d < 0) "−" else "+").append(duration(abs(d)))
                    }
                }
                TimeBubble(label, centerX = headX, trackWidth = width)
            }
        }
        Spacer(Modifier.width(14.dp))
        Text(duration((durationMs / 1000).toInt()), color = Muted, fontSize = 16.sp, fontFamily = Display)
    }
}

@Composable
private fun TimeBubble(text: String, centerX: Dp, trackWidth: Dp) {
    Text(
        text, color = Bg, fontSize = 16.sp, fontFamily = Display, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier
            .layout { m, constraints ->
                val p = m.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = Int.MAX_VALUE, maxHeight = Int.MAX_VALUE))
                val x = (centerX.roundToPx() - p.width / 2).coerceIn(0, (trackWidth.roundToPx() - p.width).coerceAtLeast(0))
                layout(0, 0) { p.place(x, -p.height - 14.dp.roundToPx()) }
            }
            .background(Ink, RoundedCornerShape(4.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

private const val CONTROLS_IDLE_MS = 5_000L
private const val SCRUB_COMMIT_MS = 900L

private fun vodStatusLabel(s: VodStatus): String? = when (s) {
    VodStatus.Playing -> null
    VodStatus.Loading -> t(R.string.connecting)
    VodStatus.Buffering -> t(R.string.loading)
    VodStatus.Ended -> t(R.string.video_ended)
    is VodStatus.Unavailable -> null
    is VodStatus.Error -> t(R.string.playback_error)
}

private val MutedMark = Color(0xFFD9822B)
