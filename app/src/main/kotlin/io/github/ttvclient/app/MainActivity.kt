package io.github.ttvclient.app

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import io.github.ttvclient.api.Raid
import io.github.ttvclient.app.ui.ClipScreen
import androidx.compose.ui.graphics.SolidColor
import io.github.ttvclient.app.ui.Bg
import io.github.ttvclient.app.ui.Festive
import io.github.ttvclient.app.ui.FestiveBackground
import io.github.ttvclient.app.ui.Sleep
import io.github.ttvclient.stream.TwitchStreamClient
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ttvclient.app.ui.LiveBanner
import io.github.ttvclient.app.ui.UpdateToast
import io.github.ttvclient.app.ui.PipHost
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import io.github.ttvclient.api.Video
import io.github.ttvclient.app.auth.LoginViewModel
import io.github.ttvclient.app.channel.ChannelRef
import io.github.ttvclient.app.channel.ChannelViewModel
import io.github.ttvclient.app.player.VodPlayerViewModel
import io.github.ttvclient.app.ui.ChannelScreen
import io.github.ttvclient.app.ui.SettingsScreen
import io.github.ttvclient.app.ui.VodPlayerScreen
import io.github.ttvclient.chat.VodChatReplay
import io.github.ttvclient.app.following.FollowingViewModel
import io.github.ttvclient.app.image.AnimationBudget
import io.github.ttvclient.app.image.EmoteClock
import io.github.ttvclient.app.perf.PerfMonitor
import io.github.ttvclient.app.player.FocusPreview
import io.github.ttvclient.app.player.PlayerViewModel
import io.github.ttvclient.app.ui.ChatTestScreen
import io.github.ttvclient.app.ui.FollowingScreen
import io.github.ttvclient.app.ui.LoginScreen
import io.github.ttvclient.app.ui.NowInfo
import io.github.ttvclient.app.ui.PlayerScreen
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import io.github.ttvclient.app.ui.SearchScreen
import io.github.ttvclient.app.ui.CategoriesScreen
import io.github.ttvclient.app.ui.CategoryScreen
import io.github.ttvclient.app.categories.CategoriesViewModel
import io.github.ttvclient.app.categories.CategoryViewModel
import io.github.ttvclient.app.search.SearchViewModel
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

private sealed interface Dest {
    val back: Dest? get() = null

    data object Login : Dest
    data object Following : Dest
    data object Search : Dest { override val back: Dest get() = Following }
    data object Categories : Dest { override val back: Dest get() = Following }
    data object Settings : Dest { override val back: Dest get() = Following }
    data class CategoryDest(val category: io.github.ttvclient.api.Category) : Dest { override val back: Dest get() = Categories }
    data class Player(val channel: String, val chatOnly: Boolean = false, override val back: Dest? = null, val pip: String? = null) : Dest
    data class Channel(val ref: ChannelRef, override val back: Dest = Following) : Dest
    data class Vod(val video: Video, val channel: Channel, override val back: Dest = channel) : Dest
    data class Clip(val video: Video, override val back: Dest) : Dest
}

class MainActivity : ComponentActivity() {

    private companion object {
        const val POLL_MS = 5 * 60_000L
        const val REFRESH_IDS_MS = 30 * 60_000L
        const val BANNER_MS = 7_000L
        const val UPDATE_TOAST_MS = 8_000L
    }

    private val chatBudget = AnimationBudget(max = Int.MAX_VALUE)
    private val gridBudget = AnimationBudget(max = 8)

    private var requested by mutableStateOf<Dest?>(null)

    private fun linkedDest(intent: Intent): Dest? {
        val app = application as TtvApp
        val channel = intent.getStringExtra("channel")?.takeIf { it.isNotBlank() }
        val chatOnly = intent.getStringExtra("screen") == "chat"
        val resumed = intent.getStringExtra("vod")?.let { id -> app.vodProgress.recent(Int.MAX_VALUE).firstOrNull { it.video.id == id } }
        val home = Dest.Following.takeIf { app.session.account.value != null }
        return when {
            resumed != null -> Dest.Vod(resumed.video, Dest.Channel(resumed.channel), back = home ?: Dest.Channel(resumed.channel))
            channel != null || chatOnly -> Dest.Player(channel ?: BuildConfig.DEFAULT_CHANNEL, chatOnly, back = home)
            else -> null
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        linkedDest(intent)?.let { requested = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = application as TtvApp
        intent.getIntExtra("chatRecent", -1).takeIf { it >= 0 }?.let { chatBudget.recent = it }
        intent.getIntExtra("chatAnim", -1).takeIf { it >= 0 }?.let { chatBudget.max = it }
        intent.getIntExtra("gridAnim", -1).takeIf { it >= 0 }?.let { gridBudget.max = it }
        intent.getIntExtra("animFps", -1).takeIf { it > 0 }?.let { EmoteClock.fps = it }
        val maxHeight = intent.getIntExtra("maxHeight", 0).takeIf { it > 0 }

        val start: Dest = linkedDest(intent) ?: if (app.session.account.value != null) Dest.Following else Dest.Login

        setContent {
            LaunchedEffect(Unit) { EmoteClock.run() }
            var dest by remember { mutableStateOf(start) }
            LaunchedEffect(requested) {
                requested?.let { dest = it }
                requested = null
            }
            val account by app.session.account.collectAsStateWithLifecycle()
            LaunchedEffect(account) {
                dest = when {
                    account != null && dest == Dest.Login -> Dest.Following
                    account == null && dest == Dest.Following -> Dest.Login
                    else -> dest
                }
            }
            BackHandler(enabled = dest.back != null) { dest.back?.let { dest = it } }

            var newVersion by remember { mutableStateOf<String?>(null) }
            // A failed check stays silent here; Settings reports it.
            LaunchedEffect(Unit) { newVersion = runCatching { app.updater.check()?.tag }.getOrNull() }
            val browsing = dest == Dest.Following
            LaunchedEffect(newVersion, browsing) {
                if (newVersion != null && browsing) {
                    delay(UPDATE_TOAST_MS)
                    newVersion = null
                }
            }

            var banner by remember { mutableStateOf<io.github.ttvclient.api.LiveChannel?>(null) }
            val watching by rememberUpdatedState((dest as? Dest.Player)?.channel)
            LaunchedEffect(account != null) {
                if (account == null) return@LaunchedEffect
                // Each visit starts from a fresh baseline: whatever went live while the app was away is not news.
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    banner = null
                    val alerts = io.github.ttvclient.api.LiveAlerts()
                    val queue = kotlinx.coroutines.channels.Channel<io.github.ttvclient.api.LiveChannel>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                    launch {
                        for (c in queue) {
                            if (c.login.equals(watching, ignoreCase = true) || app.settings.isMuted(c.userId)) continue
                            banner = c
                            delay(BANNER_MS)
                            banner = null
                        }
                    }
                    launch {
                        while (true) {
                            runCatching { app.helix.followedLive() }.getOrNull()?.let { live ->
                                alerts.update(live).forEach { queue.trySend(it) }
                            }
                            delay(POLL_MS)
                        }
                    }
                    launch {
                        while (true) {
                            val ids = runCatching { app.helix.followedIds() }.getOrNull()
                            if (ids.isNullOrEmpty()) { delay(60_000); continue }
                            kotlinx.coroutines.withTimeoutOrNull(REFRESH_IDS_MS) {
                                app.liveEvents.watch(ids).collect { e ->
                                    if (!e.live) return@collect
                                    launch {
                                        // The API can lag the event by a few seconds.
                                        repeat(4) {
                                            val c = runCatching { app.helix.liveStream(e.channelId) }.getOrNull()
                                            if (c != null) {
                                                if (alerts.offer(c)) queue.trySend(c)
                                                return@launch
                                            }
                                            delay(3_000)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val sleep by Sleep.timer.collectAsStateWithLifecycle()
            LaunchedEffect(sleep) {
                val t = sleep ?: return@LaunchedEffect
                delay(t.endsAtMs - SystemClock.elapsedRealtime())
                Sleep.timer.value = null
                // Leaving the app stops playback and lets the TV go to its screensaver.
                moveTaskToBack(true)
            }

            MaterialTheme(colorScheme = darkColorScheme()) {
              Box(
                Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                    val live = banner
                    val d = dest
                    val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    if (live != null && ok && (d is Dest.Player || d is Dest.Vod || d is Dest.Clip)) {
                        if (e.type == KeyEventType.KeyDown) {
                            dest = Dest.Player(live.login, back = if (d is Dest.Player) d.back else d)
                            banner = null
                        }
                        true
                    } else false
                },
              ) {
                when (val d = dest) {
                    Dest.Login -> ScopedViewModels(d) {
                        LoginScreen(viewModel { LoginViewModel(app.twitchId, app.session) })
                    }
                    Dest.Following -> {
                        val vm = viewModel { FollowingViewModel(app.helix, app.session) }
                        val preview = remember { FocusPreview(app, app.http) }
                        DisposableEffect(preview) { onDispose { preview.release() } }
                        val resume = remember { if (app.settings.showResume) app.vodProgress.recent() else emptyList() }
                        val home: @Composable () -> Unit = {
                            FollowingScreen(
                                vm,
                                preview,
                                account?.login.orEmpty(),
                                resume = resume,
                                onResume = { r -> dest = Dest.Vod(r.video, Dest.Channel(r.channel), back = Dest.Following) },
                                onOpen = { dest = Dest.Player(it, back = Dest.Following) },
                                onChannel = { dest = Dest.Channel(it) },
                                onSearch = { dest = Dest.Search },
                                onCategories = { dest = Dest.Categories },
                                onSettings = { dest = Dest.Settings },
                                background = if (app.settings.festive) FestiveBackground else SolidColor(Bg),
                            )
                        }
                        if (app.settings.festive) Festive(home) else home()
                    }
                    Dest.Settings -> SettingsScreen(app.settings, app.vodProgress, app.updater)
                    Dest.Categories -> {
                        val vm = viewModel { CategoriesViewModel(app.helix) }
                        CategoriesScreen(vm, onOpen = { dest = Dest.CategoryDest(it) })
                    }
                    is Dest.CategoryDest -> {
                        val vm = viewModel(key = "category-${d.category.id}") { CategoryViewModel(app.helix, d.category) }
                        val preview = remember { FocusPreview(app, app.http) }
                        DisposableEffect(preview) { onDispose { preview.release() } }
                        CategoryScreen(
                            vm, d.category, preview,
                            onOpen = { dest = Dest.Player(it, back = d) },
                            onChannel = { dest = Dest.Channel(it, back = d) },
                        )
                    }
                    Dest.Search -> {
                        val vm = viewModel { SearchViewModel(app.helix) }
                        SearchScreen(
                            vm,
                            onWatch = { dest = Dest.Player(it.login, back = Dest.Search) },
                            onChannel = { dest = Dest.Channel(ChannelRef(it.userId, it.login, it.displayName, it.profileImageUrl), back = Dest.Search) },
                        )
                    }
                    is Dest.Channel -> {
                        val vm = viewModel { ChannelViewModel(app.helix) }
                        ChannelScreen(
                            vm,
                            d.ref,
                            onWatchLive = { dest = Dest.Player(d.ref.login, back = d) },
                            onOpenVideo = { dest = Dest.Vod(it, d) },
                            onOpenClip = { dest = Dest.Clip(it, d) },
                            settings = app.settings,
                        )
                    }
                    is Dest.Vod -> ScopedViewModels(d) { VodDestination(app, d) }
                    is Dest.Clip -> ClipScreen(d.video, TwitchStreamClient(app.http)::resolveClip)
                    is Dest.Player -> ScopedViewModels(d) {
                        PlayerDestination(app, d, maxHeight,
                            onSwap = { to -> dest = Dest.Player(to, back = d.back, pip = d.channel) },
                            onSwitch = { to, second -> dest = Dest.Player(to, back = d.back, pip = second) },
                            onVideos = { ref -> dest = Dest.Channel(ref, back = d.back ?: Dest.Following) },
                            onHome = { dest = Dest.Following })
                    }
                }
                newVersion?.takeIf { browsing }?.let {
                    UpdateToast(it, Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 27.dp))
                }
                banner?.let {
                    val playing = dest is Dest.Player || dest is Dest.Vod || dest is Dest.Clip
                    // Top-right, over the chat while playing (thumbnail-free there).
                    LiveBanner(it, playing, playing, BANNER_MS, Modifier.align(Alignment.TopEnd).padding(end = 48.dp, top = 27.dp))
                }
              }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        val app = application as TtvApp
        app.scope.launch { io.github.ttvclient.app.home.TvHome.refresh(app) }
    }

    @Composable
    private fun VodDestination(app: TtvApp, d: Dest.Vod) {
        val ref = d.channel.ref
        val player = viewModel { VodPlayerViewModel(app, app.http, d.video, d.channel.ref, app.vodProgress) }
        val chat = viewModel {
            val replay = VodChatReplay(ref.login, ref.userId, fetch = { offset ->
                app.vodChat.page(d.video.id, offset, ref.login, ref.userId)
            })
            ChatViewModel(ref.login, replay.events(player.positionMs), app.emoteRepository, app.badgeRepository)
        }
        VodPlayerScreen(player, chat, ref.displayName, chatBudget)
    }

    @Composable
    private fun PlayerDestination(app: TtvApp, d: Dest.Player, maxHeight: Int?, onSwap: (String) -> Unit, onSwitch: (String, String?) -> Unit, onVideos: (ChannelRef) -> Unit, onHome: () -> Unit) {
        val vm = viewModel { ChatViewModel(
            d.channel, app.chatClient.connect(d.channel), app.emoteRepository, app.badgeRepository,
            activityFeed = { roomId -> app.channelActivity.watch(roomId) },
            pins = { roomId -> app.pinnedMessages.watch(d.channel, roomId) },
            sourceChannel = { roomId -> app.helix.profile(roomId)?.let { SourceChannel(it.displayName, it.avatar) } },
            sender = if (app.session.account.value?.canSendChat == true) { roomId, text -> app.helix.sendChatMessage(roomId, text) } else null,
            youTubeFeed = { app.youTubeChat.watch(it) },
            linkedYouTube = AppSettings(app).youTube(d.channel),
            saveYouTube = { AppSettings(app).setYouTube(d.channel, it) },
        ) }
        val player = if (d.chatOnly) null else viewModel { PlayerViewModel(app, app.http, d.channel, maxHeight) }
        val monitor = remember {
            PerfMonitor {
                val p = player?.stats?.value
                "msgs_per_s=${vm.messagesPerSecond.value};anim=${chatBudget.active}+${gridBudget.active}" +
                    (p?.let { ";video=${it.video.replace(',', '+')};dropped=${it.droppedFrames};buffer_ms=${it.bufferMs};live_offset_ms=${it.liveOffsetMs};rebuffers=${it.rebuffers};ad_break=${it.adBreak};ad_on_backup=${it.adOnBackup};ad_segments_replaced=${it.adSegmentsReplaced};ad_segments_removed=${it.adSegmentsRemoved};tail_regress=${it.tailRegressions}" } ?: "")
            }
        }
        LaunchedEffect(monitor) { monitor.start(this) }
        val perf by monitor.sample.collectAsStateWithLifecycle()
        val now by produceState<NowInfo?>(null, d.channel) {
            while (true) {
                runCatching {
                    val live = app.helix.liveStreamByLogin(d.channel)
                    val avatar = value?.avatarUrl ?: live?.let { app.helix.avatar(it.userId) }
                    value = NowInfo(avatar, live ?: value?.live)
                }
                delay(60_000)
            }
        }
        var pipChannel by remember { mutableStateOf(d.pip) }
        val pipPreview = remember { FocusPreview(app, app.http, maxHeight = 360, maxPlayMs = null) }
        DisposableEffect(pipPreview) { onDispose { pipPreview.release() } }
        LaunchedEffect(pipChannel) { pipChannel?.let { pipPreview.play(it) } ?: pipPreview.stop() }
        fun others(l: List<io.github.ttvclient.api.LiveChannel>) =
            l.filter { !it.login.equals(d.channel, ignoreCase = true) }.sortedByDescending { it.viewerCount }
        val pip = PipHost(
            channel = pipChannel,
            preview = pipPreview,
            candidates = {
                others(runCatching { app.helix.followedLive() }.getOrDefault(emptyList()))
                    .ifEmpty { others(runCatching { app.helix.topStreams(12) }.getOrDefault(emptyList())) }
            },
            followed = { others(app.helix.followedLive()) },
            onPick = { pipChannel = it },
            onSwap = { pipChannel?.let(onSwap) },
            onClose = { pipChannel = null },
            // Switching to the channel in the small window swaps the two.
            onSwitch = { to -> onSwitch(to, if (to.equals(pipChannel, ignoreCase = true)) d.channel else pipChannel) },
        )
        val roomId by vm.roomId.collectAsStateWithLifecycle()
        var raid by remember { mutableStateOf<Raid?>(null) }
        LaunchedEffect(roomId) { roomId?.let { id -> app.liveEvents.raids(id).collect { raid = it } } }
        if (player != null) PlayerScreen(player, vm, perf, chatBudget, now, pip,
            raid = raid, onStay = { raid = null }, onHome = onHome,
            onVideos = now?.live?.let { l -> { onVideos(ChannelRef(l.userId, l.login, l.displayName, now?.avatarUrl)) } })
        else ChatTestScreen(vm, perf, chatBudget, gridBudget)
    }
}

@Composable
private fun ScopedViewModels(key: Any, content: @Composable () -> Unit) = key(key) {
    val owner = remember {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { content() }
}
