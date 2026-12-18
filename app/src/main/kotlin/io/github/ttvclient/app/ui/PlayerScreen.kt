package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import io.github.ttvclient.app.TtvApp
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
import androidx.compose.ui.text.font.FontWeight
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
import io.github.ttvclient.api.Raid
import io.github.ttvclient.app.ChatViewModel
import io.github.ttvclient.app.image.AnimationBudget
import io.github.ttvclient.app.image.EmoteClock
import io.github.ttvclient.app.perf.PerfSample
import io.github.ttvclient.app.player.ChatSize
import io.github.ttvclient.app.player.ChatText
import io.github.ttvclient.app.player.PlayerStats
import io.github.ttvclient.app.player.PlayerViewModel
import io.github.ttvclient.emotes.EmoteUse
import io.github.ttvclient.emotes.Pad
import io.github.ttvclient.emotes.QuickCross
import io.github.ttvclient.emotes.VoiceDraft
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(
    player: PlayerViewModel,
    chat: ChatViewModel,
    perf: PerfSample,
    chatBudget: AnimationBudget,
    now: NowInfo? = null,
    pip: PipHost? = null,
    onVideos: (() -> Unit)? = null,
    raid: Raid? = null,
    onStay: () -> Unit = {},
    onHome: () -> Unit = {},
) {
    val lowerThird = (LocalContext.current.applicationContext as TtvApp).settings.lowerThird
    val stats by player.stats.collectAsStateWithLifecycle()
    val messages by chat.messages.collectAsStateWithLifecycle()
    val channelPin by chat.pin.collectAsStateWithLifecycle()
    val activity by chat.activity.collectAsStateWithLifecycle()
    val sharedChat by chat.sharedChat.collectAsStateWithLifecycle()
    val qualities by player.qualities.collectAsStateWithLifecycle()
    val quality by player.quality.collectAsStateWithLifecycle()
    val audioOnly by player.audioOnly.collectAsStateWithLifecycle()
    val source by player.sourceQuality.collectAsStateWithLifecycle()
    val sleep by Sleep.timer.collectAsStateWithLifecycle()
    val chatSize by player.chatSize.collectAsStateWithLifecycle()
    val pinHidden by chat.pinHidden.collectAsStateWithLifecycle()
    val pin = channelPin.takeUnless { chatSize.isOverlay || pinHidden }
    val chatText by player.chatText.collectAsStateWithLifecycle()
    val paused by player.paused.collectAsStateWithLifecycle()
    val channelEmotes by chat.emoteMap.collectAsStateWithLifecycle()
    val sendStatus by chat.sendStatus.collectAsStateWithLifecycle()
    val recent by chat.recent.collectAsStateWithLifecycle()
    val pickable = remember(channelEmotes, recent) {
        val rest = channelEmotes.channel.values.filter { it.code.first().isLetter() }.sortedWith(compareBy({ it.provider }, { it.code.lowercase() }))
        recent.mapNotNull { channelEmotes.channel[it] } + rest.filter { it.code !in recent }
    }
    var emotesOpen by remember { mutableStateOf(false) }
    var emoteIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(emotesOpen, emoteIndex, recent) { if (emotesOpen) { delay(EMOTES_IDLE_MS); emotesOpen = false } }
    LaunchedEffect(sendStatus) { if (sendStatus != null) { delay(SEND_STATUS_MS); chat.clearSendStatus() } }
    BackHandler(enabled = emotesOpen) { emotesOpen = false }
    val voice = rememberVoiceInput()
    LaunchedEffect(voice.state) { if (voice.state is VoiceState.Error) { delay(SEND_STATUS_MS); voice.cancel() } }
    // Ranked when opened, not on every chat message: what you sent, then what this chat sends most.
    fun use() = EmoteUse(recent, EmoteUse.countIn(messages.map { it.segments }))
    val sendable = remember(pickable, channelEmotes) { (pickable + channelEmotes.all).distinct().filter { !it.zeroWidth } }
    var draft by remember(voice.state) { mutableStateOf((voice.state as? VoiceState.Confirm)?.let { VoiceDraft.of(it.text, sendable, use()) }) }
    BackHandler(enabled = voice.state != VoiceState.Idle) { draft?.back()?.let { draft = it } ?: voice.cancel() }
    var cross by remember { mutableStateOf<QuickCross?>(null) }
    fun openCross() { cross = use().top(sendable, QuickCross.SIZE).takeIf { it.isNotEmpty() }?.let(::QuickCross) }
    BackHandler(enabled = cross != null) { cross = null }
    val youTube by chat.youTube.collectAsStateWithLifecycle()
    var linkingYouTube by remember { mutableStateOf(false) }
    if (linkingYouTube) YouTubeLinkDialog(
        initial = youTube ?: "@${player.channel}",
        onDismiss = { linkingYouTube = false },
        onLink = { linkingYouTube = false; chat.linkYouTube(it) },
    )
    var showHud by rememberSaveable { mutableStateOf(false) }

    var showControls by remember { mutableStateOf(true) }
    var focused by remember { mutableIntStateOf(0) }
    var menuIndex by remember { mutableStateOf<Int?>(null) }
    var poke by remember { mutableIntStateOf(0) }
    LaunchedEffect(cross, poke) { if (cross != null) { delay(EMOTES_IDLE_MS); cross = null } }
    LaunchedEffect(poke, showControls, menuIndex, paused) {
        if (showControls && menuIndex == null && !paused) {
            delay(CONTROLS_IDLE_MS)
            showControls = false
        }
    }
    BackHandler(enabled = showControls) {
        if (menuIndex != null) menuIndex = null else showControls = false
    }
    var pickerOpen by remember { mutableStateOf(false) }
    var switching by remember { mutableStateOf(false) }
    var pickerIndex by remember { mutableIntStateOf(0) }
    var candidates by remember { mutableStateOf<List<io.github.ttvclient.api.LiveChannel>?>(null) }
    LaunchedEffect(pickerOpen) {
        if (pickerOpen && pip != null) {
            candidates = null
            pickerIndex = 0
            candidates = runCatching { if (switching) pip.followed() else pip.candidates() }.getOrNull().orEmpty()
        }
    }
    BackHandler(enabled = pickerOpen) { pickerOpen = false }
    // With no small window open, its player previews the highlighted channel once the cursor rests.
    if (pip != null && pip.channel == null) {
        val highlighted = if (pickerOpen && switching) candidates?.getOrNull(pickerIndex)?.login else null
        LaunchedEffect(highlighted) {
            pip.preview.stop()
            if (highlighted != null) {
                delay(PREVIEW_DELAY_MS)
                pip.preview.play(highlighted)
            }
        }
    }

    val panelOpen = pickerOpen && switching && pip != null
    DisposableEffect(panelOpen) {
        EmoteClock.paused = panelOpen
        onDispose { EmoteClock.paused = false }
    }
    // The preview takes over the sound only once it has a picture, so loading is never silent.
    val previewAudible = panelOpen && pip?.channel == null && pip?.preview?.showing == true
    DisposableEffect(previewAudible) {
        val preview = pip?.preview?.player?.takeIf { previewAudible }
        if (preview != null) {
            preview.volume = 1f
            player.player.volume = 0f
        }
        onDispose {
            if (preview != null) {
                preview.volume = 0f
                player.player.volume = 1f
            }
        }
    }

    val behindLiveSec = if (stats.liveOffsetMs > PlayerViewModel.TARGET_LIVE_OFFSET_MS + PlayerViewModel.SHOW_BEHIND_MS) {
        (stats.liveOffsetMs / 1000).toInt().coerceAtLeast(1)
    } else 0
    val qualityIndex = (qualities.indexOf(quality) + 1).coerceAtLeast(0)
    var pinOpen by remember { mutableStateOf(false) }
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
        Control(ControlKind.PlayPause, if (paused) Icons.Play else Icons.Pause, if (paused) t(R.string.resume) else t(R.string.pause)),
        Control(ControlKind.GoLive, Icons.Live, t(R.string.go_live), enabled = behindLiveSec > 0),
        Control(ControlKind.Quality, Icons.Quality, t(R.string.quality), quality?.label ?: t(R.string.auto), listOf(t(R.string.automatic)) + qualities.map { if (it == source) t(R.string.quality_source, it.label) else it.label }, qualityIndex),
        Control(ControlKind.ChatSize, Icons.Chat, t(R.string.chat), chatSize.label, ChatSize.entries.map { it.label }, chatSize.ordinal),
        Control(ControlKind.ChatText, Icons.TextSize, t(R.string.chat_text), chatText.label, ChatText.entries.map { it.label }, chatText.ordinal),
        Control(ControlKind.AudioOnly, Icons.Headphones, t(R.string.audio_only), on = audioOnly),
        Control(ControlKind.Stats, Icons.Stats, t(R.string.stats), on = showHud),
        sleepControl(sleep),
    ) + listOfNotNull(
        if (chat.canLinkYouTube) Control(
            ControlKind.YouTube, Icons.YouTube, t(R.string.youtube_chat), youTube,
            if (youTube != null) listOf(t(R.string.change_channel), t(R.string.remove)) else emptyList(), selected = -1, on = youTube != null,
        ) else null,
    ) + listOfNotNull(
        if (pip != null) Control(
            ControlKind.SecondChannel, Icons.Pip, t(R.string.second_channel), pip.channel,
            if (pip.channel != null) listOf(t(R.string.swap), t(R.string.close)) else emptyList(), selected = -1, on = pip.channel != null,
        ) else null,
    ) + listOfNotNull(
        if (onVideos != null) Control(ControlKind.Videos, Icons.Videos, t(R.string.vods)) else null,
    ) + listOfNotNull(
        if (chat.canSend) Control(ControlKind.Emotes, Icons.Emote, t(R.string.send_emote)) else null,
        if (chat.canSend) Control(ControlKind.Voice, Icons.Mic, t(R.string.dictate)) else null,
    ) + listOfNotNull(
        if (channelPin != null && !chatSize.isOverlay) Control(ControlKind.Pin, Icons.Pin, t(R.string.pinned_message), on = !pinHidden) else null,
    )
    LaunchedEffect(controls.size) { if (focused > controls.lastIndex) focused = controls.lastIndex }
    fun choose(control: ControlKind, choice: Int) = when (control) {
        ControlKind.Quality -> player.setQuality(if (choice == 0) null else qualities[choice - 1])
        ControlKind.ChatSize -> player.setChatSize(ChatSize.entries[choice])
        ControlKind.ChatText -> player.setChatText(ChatText.entries[choice])
        ControlKind.Sleep -> Sleep.choose(choice)
        ControlKind.YouTube -> if (choice == 0) linkingYouTube = true else chat.linkYouTube(null)
        ControlKind.SecondChannel -> if (choice == 0) pip?.onSwap() else pip?.onClose()
        else -> Unit
    }
    fun activate(i: Int) {
        val c = controls[i]
        when {
            c.choices.isNotEmpty() -> menuIndex = c.selected.coerceAtLeast(0)
            c.kind == ControlKind.PlayPause -> player.togglePause()
            c.kind == ControlKind.GoLive -> player.goLive()
            c.kind == ControlKind.AudioOnly -> player.toggleAudioOnly()
            c.kind == ControlKind.Stats -> showHud = !showHud
            c.kind == ControlKind.Videos -> onVideos?.invoke()
            c.kind == ControlKind.YouTube -> linkingYouTube = true
            c.kind == ControlKind.SecondChannel -> { switching = false; pickerOpen = true }
            c.kind == ControlKind.Voice -> { showControls = false; voice.start() }
            c.kind == ControlKind.Emotes -> { showControls = false; openCross() }
            c.kind == ControlKind.Pin -> chat.setPinHidden(!pinHidden)
        }
    }

    // The end screen replaces the video when the channel goes offline or raids someone.
    val ending = stats.offline || raid != null
    var liveNow by remember { mutableStateOf<List<io.github.ttvclient.api.LiveChannel>>(emptyList()) }
    var popular by remember { mutableStateOf(false) }
    var endIndex by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(RAID_SECONDS) }
    val endChannels = liveNow.filter { !it.login.equals(raid?.targetLogin, ignoreCase = true) }.take(3)
    val endActions = if (raid != null) listOf(
        t(R.string.go_now) to { pip?.onSwitch?.invoke(raid.targetLogin) ?: Unit },
        t(R.string.stay_here) to onStay,
    ) else listOfNotNull(
        t(R.string.back_home) to onHome,
        onVideos?.let { t(R.string.watch_videos) to it },
    )
    LaunchedEffect(ending, raid != null) {
        if (!ending) return@LaunchedEffect
        showControls = false
        menuIndex = null
        pickerOpen = false
        emotesOpen = false
        endIndex = -1
        // Nobody followed is live: fall back to the most watched, as the home screen does.
        val followed = runCatching { pip?.followed?.invoke() }.getOrNull().orEmpty()
        popular = followed.isEmpty()
        liveNow = followed.ifEmpty { pip?.candidates?.invoke().orEmpty() }
        // A raid starts on "go now"; otherwise on the first channel, or the first button.
        if (endIndex < 0) endIndex = if (raid != null) minOf(liveNow.count { !it.login.equals(raid.targetLogin, true) }, 3) else 0
    }
    LaunchedEffect(raid) {
        if (raid == null) return@LaunchedEffect
        for (s in RAID_SECONDS downTo 1) { countdown = s; delay(1_000) }
        pip?.onSwitch?.invoke(raid.targetLogin)
    }
    BackHandler(enabled = raid != null) { onStay() }
    LaunchedEffect(ending) { if (ending) { cross = null; voice.cancel() } }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    // Live video can't be resumed later: drop it when hidden, fetch a fresh token when shown.
    LifecycleStartEffect(player) {
        player.start()
        onStopOrDispose {
            player.stop()
            // Recomposition is paused while hidden: silence an audible preview here.
            pip?.preview?.takeIf { it.player.volume > 0f }?.stop()
            pickerOpen = false
        }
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
                if (ending) {
                    val cards = endChannels.size
                    val i = endIndex.coerceIn(0, cards + endActions.lastIndex)
                    endIndex = when (e.key) {
                        Key.DirectionLeft -> if (i == cards) i else (i - 1).coerceAtLeast(0)
                        Key.DirectionRight -> if (i == cards - 1) i else (i + 1).coerceAtMost(cards + endActions.lastIndex)
                        Key.DirectionUp -> if (i >= cards && cards > 0) 0 else i
                        Key.DirectionDown -> if (i < cards) cards else i
                        else -> i.also {
                            if (i < cards) pip?.onSwitch?.invoke(endChannels[i].login) else endActions[i - cards].second()
                        }
                    }
                    return@onKeyEvent true
                }
                when (val v = voice.state) {
                    is VoiceState.Confirm -> when (val d = draft) {
                        null -> {}
                        // OK sends from any word; only an open list takes it as "choose".
                        else -> if (isOk && d.alt == null) { chat.send(d.message); voice.cancel() } else draft = d.press(e.key.pad())
                    }
                    is VoiceState.Listening -> if (isOk) voice.stopListening()
                    is VoiceState.Error -> voice.cancel()
                    VoiceState.Idle -> {}
                }
                if (voice.state != VoiceState.Idle) return@onKeyEvent true
                cross?.let { c ->
                    when {
                        !isOk -> cross = c.press(e.key.pad())
                        c.chosen != null -> { chat.send(c.chosen!!.code); cross = null }
                        else -> { cross = null; emoteIndex = 0; emotesOpen = chatSize != ChatSize.HIDDEN }
                    }
                    return@onKeyEvent true
                }
                if (emotesOpen) {
                    when (e.key) {
                        Key.DirectionLeft -> emoteIndex = (emoteIndex - 1).coerceAtLeast(0)
                        Key.DirectionRight -> emoteIndex = (emoteIndex + 1).coerceAtMost(pickable.lastIndex.coerceAtLeast(0))
                        Key.DirectionUp -> emoteIndex = (emoteIndex - EMOTE_PAGE).coerceAtLeast(0)
                        Key.DirectionDown -> emoteIndex = (emoteIndex + EMOTE_PAGE).coerceAtMost(pickable.lastIndex.coerceAtLeast(0))
                        else -> pickable.getOrNull(emoteIndex)?.let { chat.send(it.code); emoteIndex = 0 }
                    }
                    return@onKeyEvent true
                }
                if (!showControls && !pickerOpen && e.key == Key.DirectionRight && chat.canSend && chatSize != ChatSize.HIDDEN) {
                    openCross()
                    return@onKeyEvent true
                }
                if (pickerOpen) {
                    val n = candidates?.size ?: 0
                    when (e.key) {
                        Key.DirectionUp -> pickerIndex = (pickerIndex - 1).coerceAtLeast(0)
                        Key.DirectionDown -> pickerIndex = (pickerIndex + 1).coerceAtMost((n - 1).coerceAtLeast(0))
                        Key.DirectionLeft, Key.DirectionRight -> pickerOpen = false
                        else -> {
                            candidates?.getOrNull(pickerIndex)?.let { (if (switching) pip?.onSwitch else pip?.onPick)?.invoke(it.login) }
                            pickerOpen = false
                        }
                    }
                    return@onKeyEvent true
                }
                if (!showControls && e.key == Key.DirectionLeft && pip != null) {
                    switching = true
                    pickerOpen = true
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
                        else -> { choose(controls[focused].kind, menu); menuIndex = null }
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
            if (audioOnly) Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(Icons.Headphones, null, Modifier.size(56.dp), alpha = 0.6f)
                    Spacer(Modifier.height(12.dp))
                    Text(t(R.string.audio_only), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(t(R.string.audio_only_hint), color = Muted, fontSize = 15.sp)
                }
            }
            if (pip?.channel != null) PipWindow(
                pip.channel, pip.preview,
                Modifier.align(Alignment.TopEnd).padding(top = 27.dp, end = 32.dp).width(352.dp).height(198.dp),
            )
            if (pickerOpen && !switching) PipPicker(candidates, pickerIndex, Modifier.align(Alignment.Center))
            sendStatus?.let {
                Text(
                    it, color = Color.White, fontSize = 14.sp, maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
            if (ending) EndScreen(
                name = now?.live?.displayName ?: player.channel,
                avatarUrl = now?.avatarUrl,
                startedAt = now?.live?.startedAt,
                raid = raid,
                countdown = countdown,
                channels = endChannels,
                popular = popular,
                actions = endActions.map { it.first },
                selected = endIndex,
                modifier = Modifier.padding(end = if (chatSize.isOverlay) chatSize.widthDp.dp else 0.dp),
            )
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
                    Text(t(R.string.ad_skipped), color = Color.White, fontSize = 14.sp)
                }
            }
            if (chatSize.isOverlay) {
                if (chatSize == ChatSize.OVERLAY) {
                    // Drawn, not masked: no offscreen layer over the video surface.
                    Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(380.dp).background(OverlayVeil))
                }
                // Stays below the second channel's window, and above the control bar while it shows.
                ChatPanel(
                    messages,
                    chatBudget,
                    textScale = (chatText.scale * if (chatSize == ChatSize.COMPACT) 0.8125f else 0.875f).coerceAtLeast(0.8125f),
                    overlay = chatSize,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(top = if (pip?.channel != null) 233.dp else 27.dp, end = 28.dp, bottom = if (showControls) (if (lowerThird) 190.dp else 96.dp) else 15.dp)
                        .width(chatSize.widthDp.dp)
                        .fillMaxHeight(),
                )
            }
            if (emotesOpen && chatSize.isOverlay) {
                EmoteStrip(pickable, emoteIndex, chatBudget, Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 24.dp).width(chatSize.widthDp.dp))
            }
            // Bottom right of the video, next to where the sent emote shows up in chat; clear of an overlay chat.
            cross?.takeIf { !ending }?.let {
                QuickCrossView(it, sendable.size, Modifier.align(Alignment.BottomEnd).padding(end = if (chatSize.isOverlay) chatSize.widthDp.dp + 56.dp else 48.dp, bottom = 48.dp))
            }
            if (voice.state != VoiceState.Idle && !chatSize.isSide) {
                val m = if (chatSize.isOverlay) Modifier.align(Alignment.BottomEnd).padding(end = 32.dp, bottom = 24.dp).width(chatSize.widthDp.dp)
                else Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp).width(360.dp)
                VoiceComposer(voice.state, draft, chatBudget, m)
            }
            val alpha by animateFloatAsState(if (showControls) 1f else 0f, tween(200), label = "controls")
            if (alpha > 0f) {
                val name = now?.live?.displayName ?: player.channel
                if (!lowerThird) NowHeader(
                    displayName = name,
                    info = now,
                    modifier = Modifier.align(Alignment.TopStart).graphicsLayer { this.alpha = alpha },
                )
                PlayerControls(
                    channel = null,
                    status = if (paused) t(R.string.paused) else statusLabel(stats.status),
                    behindLiveSec = behindLiveSec,
                    controls = controls,
                    gapAfter = 2,
                    focused = focused,
                    menuIndex = menuIndex,
                    modifier = Modifier.align(Alignment.BottomStart).graphicsLayer { this.alpha = alpha },
                    header = if (lowerThird) ({ NowLowerThird(name, now) }) else null,
                )
            }
        }
        if (chatSize.isSide) {
            Column(
                Modifier
                    .width(chatSize.widthDp.dp)
                    .fillMaxHeight()
                    .background(ChatBg)
                    .padding(start = 8.dp, top = 27.dp, end = 32.dp, bottom = 27.dp),
            ) {
                ChatPanel(
                    messages,
                    chatBudget,
                    textScale = chatText.scale,
                    pin = pin,
                    pinExpanded = pinOpen,
                    pinFocused = pinFocused,
                    activity = activity,
                    sharedChat = sharedChat,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                if (voice.state != VoiceState.Idle) {
                    Spacer(Modifier.height(8.dp))
                    VoiceComposer(voice.state, draft, chatBudget)
                } else if (emotesOpen) {
                    Spacer(Modifier.height(8.dp))
                    EmoteStrip(pickable, emoteIndex, chatBudget)
                }
            }
        }
    }
    if (panelOpen && pip != null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        ChannelPanel(
            candidates,
            pickerIndex,
            pip.preview.takeIf { pip.channel == null },
            (if (chatSize.isSide) chatSize else ChatSize.NORMAL).widthDp.dp,
        )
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

private val OverlayVeil = Brush.horizontalGradient(0f to Color.Transparent, 0.65f to ChatBg.copy(alpha = 0.69f), 1f to ChatBg.copy(alpha = 0.69f))
private const val RAID_SECONDS = 8
private const val CONTROLS_IDLE_MS = 5_000L
private const val PREVIEW_DELAY_MS = 500L
private const val PIN_OPEN_MS = 8_000L
private fun Key.pad(): Pad = when (this) {
    Key.DirectionUp -> Pad.UP
    Key.DirectionDown -> Pad.DOWN
    Key.DirectionLeft -> Pad.LEFT
    Key.DirectionRight -> Pad.RIGHT
    else -> Pad.OK
}

private const val SEND_STATUS_MS = 3_000L
private const val EMOTES_IDLE_MS = 8_000L
private const val EMOTE_PAGE = 8

private fun statusLabel(status: String): String? = when {
    status.startsWith("playing") -> null
    status.startsWith("buffering") -> t(R.string.loading)
    status.startsWith("error") -> t(R.string.playback_error)
    status.startsWith("ended") -> t(R.string.stream_ended)
    else -> t(R.string.connecting)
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
