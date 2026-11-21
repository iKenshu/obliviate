package io.github.ttvclient.app

import android.os.Bundle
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
    /** Where Back goes; null = Back leaves the app. */
    val back: Dest? get() = null

    data object Login : Dest
    data object Following : Dest
    data object Search : Dest { override val back: Dest get() = Following }
    data object Categories : Dest { override val back: Dest get() = Following }
    data object Settings : Dest { override val back: Dest get() = Following }
    data class CategoryDest(val category: io.github.ttvclient.api.Category) : Dest { override val back: Dest get() = Categories }
    data class Player(val channel: String, val chatOnly: Boolean = false, override val back: Dest? = null, val pip: String? = null) : Dest
    data class Channel(val ref: ChannelRef, override val back: Dest = Following) : Dest
    /** [back] is the channel page it was opened from, or Home when picked from "Continuar viendo". */
    data class Vod(val video: Video, val channel: Channel, override val back: Dest = channel) : Dest
}

class MainActivity : ComponentActivity() {

    private companion object {
        const val POLL_MS = 5 * 60_000L
        const val REFRESH_IDS_MS = 30 * 60_000L
        const val BANNER_MS = 7_000L
    }

    // Separate budgets so a screen full of grid emotes can't starve the chat (and vice versa).
    private val chatBudget = AnimationBudget(max = 12, recent = 10)
    private val gridBudget = AnimationBudget(max = 8)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = application as TtvApp
        // adb shell am start -n io.github.ttvclient/io.github.ttvclient.app.MainActivity --es channel <login>
        // opens that channel's player directly (what scripts/perf.sh uses); without it the app
        // opens the followed list, or the sign-in screen when there's no account.
        val channel = intent.getStringExtra("channel")?.takeIf { it.isNotBlank() }
        intent.getIntExtra("chatRecent", -1).takeIf { it >= 0 }?.let { chatBudget.recent = it }
        intent.getIntExtra("chatAnim", -1).takeIf { it >= 0 }?.let { chatBudget.max = it }
        intent.getIntExtra("gridAnim", -1).takeIf { it >= 0 }?.let { gridBudget.max = it }
        intent.getIntExtra("animFps", -1).takeIf { it > 0 }?.let { EmoteClock.fps = it }
        // --es screen chat: the step-1 emote/chat test screen instead of the player.
        val chatOnly = intent.getStringExtra("screen") == "chat"
        // --ei maxHeight 720: cap the rendition on TVs that can't decode 1080p60 smoothly.
        val maxHeight = intent.getIntExtra("maxHeight", 0)

        val start: Dest = when {
            channel != null || chatOnly -> Dest.Player(channel ?: BuildConfig.DEFAULT_CHANNEL, chatOnly)
            app.session.account.value != null -> Dest.Following
            else -> Dest.Login
        }

        setContent {
            LaunchedEffect(Unit) { EmoteClock.run() }
            var dest by remember { mutableStateOf(start) }
            val account by app.session.account.collectAsStateWithLifecycle()
            LaunchedEffect(account) {
                dest = when {
                    account != null && dest == Dest.Login -> Dest.Following
                    account == null && dest == Dest.Following -> Dest.Login
                    else -> dest
                }
            }
            BackHandler(enabled = dest.back != null) { dest.back?.let { dest = it } }

            // Followed channels that go live while the app is open. Pushed instantly over PubSub
            // (stream-up); a slow poll covers a dropped socket or a retired PubSub. Each alert shows
            // for a few seconds, never for the channel being watched right now.
            var banner by remember { mutableStateOf<io.github.ttvclient.api.LiveChannel?>(null) }
            val watching by rememberUpdatedState((dest as? Dest.Player)?.channel)
            LaunchedEffect(account != null) {
                if (account == null) return@LaunchedEffect
                val alerts = io.github.ttvclient.api.LiveAlerts()
                val queue = kotlinx.coroutines.channels.Channel<io.github.ttvclient.api.LiveChannel>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                launch {
                    for (c in queue) {
                        if (c.login.equals(watching, ignoreCase = true)) continue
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
                        // Re-read the follow list now and then so new follows are picked up.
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

            MaterialTheme(colorScheme = darkColorScheme()) {
              Box(
                Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                    // OK while the "en vivo" banner is up, in a player: jump to that channel.
                    val live = banner
                    val d = dest
                    val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                    if (live != null && ok && (d is Dest.Player || d is Dest.Vod)) {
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
                        // Activity scope: the list, scroll and focus survive a trip to the player.
                        val vm = viewModel { FollowingViewModel(app.helix, app.session) }
                        val preview = remember { FocusPreview(app, app.http) }
                        DisposableEffect(preview) { onDispose { preview.release() } }
                        // Read when Home (re)enters composition, so a VOD just watched shows up at once.
                        val resume = remember { if (app.settings.showResume) app.vodProgress.recent() else emptyList() }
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
                        )
                    }
                    Dest.Settings -> SettingsScreen(app.settings, app.vodProgress)
                    Dest.Categories -> {
                        // Activity scope: the query, list and focused tile survive a trip into a category.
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
                        // Activity scope: the query, results and focused row survive a trip to the player.
                        val vm = viewModel { SearchViewModel(app.helix) }
                        SearchScreen(
                            vm,
                            onWatch = { dest = Dest.Player(it.login, back = Dest.Search) },
                            onChannel = { dest = Dest.Channel(ChannelRef(it.userId, it.login, it.displayName, it.profileImageUrl), back = Dest.Search) },
                        )
                    }
                    is Dest.Channel -> {
                        // Activity scope: the video list and focus survive a trip into a VOD.
                        val vm = viewModel { ChannelViewModel(app.helix) }
                        ChannelScreen(
                            vm,
                            d.ref,
                            onWatchLive = { dest = Dest.Player(d.ref.login, back = d) },
                            onOpenVideo = { dest = Dest.Vod(it, d) },
                        )
                    }
                    is Dest.Vod -> ScopedViewModels(d) { VodDestination(app, d) }
                    is Dest.Player -> ScopedViewModels(d) {
                        PlayerDestination(app, d, maxHeight,
                            onSwap = { to -> dest = Dest.Player(to, back = d.back, pip = d.channel) },
                            onVideos = { ref -> dest = Dest.Channel(ref, back = d.back ?: Dest.Following) })
                    }
                }
                banner?.let { LiveBanner(it, dest is Dest.Player || dest is Dest.Vod, BANNER_MS, Modifier.align(Alignment.TopCenter).padding(top = 32.dp)) }
              }
            }
        }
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
    private fun PlayerDestination(app: TtvApp, d: Dest.Player, maxHeight: Int, onSwap: (String) -> Unit, onVideos: (ChannelRef) -> Unit) {
        val vm = viewModel { ChatViewModel(
            d.channel, app.chatClient.connect(d.channel), app.emoteRepository, app.badgeRepository,
            activityFeed = { roomId -> app.channelActivity.watch(roomId) },
            pins = { roomId -> app.pinnedMessages.watch(d.channel, roomId) },
            sourceChannel = { roomId -> app.helix.profile(roomId)?.let { SourceChannel(it.displayName, it.avatar) } },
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
        // Title, viewers and game for the player's header; refreshed once a minute, best effort.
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
        // Second channel in a corner window: muted, capped at 360p/30 fps, torn down with the screen.
        var pipChannel by remember { mutableStateOf(d.pip) }
        val pipPreview = remember { FocusPreview(app, app.http, maxHeight = 360, maxPlayMs = null) }
        DisposableEffect(pipPreview) { onDispose { pipPreview.release() } }
        LaunchedEffect(pipChannel) { pipChannel?.let { pipPreview.play(it) } ?: pipPreview.stop() }
        val pip = PipHost(
            channel = pipChannel,
            preview = pipPreview,
            candidates = {
                fun others(l: List<io.github.ttvclient.api.LiveChannel>) = l.filter { !it.login.equals(d.channel, ignoreCase = true) }
                others(runCatching { app.helix.followedLive() }.getOrDefault(emptyList()))
                    .ifEmpty { others(runCatching { app.helix.topStreams(12) }.getOrDefault(emptyList())) }
                    .sortedByDescending { it.viewerCount }
            },
            onPick = { pipChannel = it },
            onSwap = { pipChannel?.let(onSwap) },
            onClose = { pipChannel = null },
        )
        if (player != null) PlayerScreen(player, vm, perf, chatBudget, now, pip,
            onVideos = now?.live?.let { l -> { onVideos(ChannelRef(l.userId, l.login, l.displayName, now?.avatarUrl)) } })
        else ChatTestScreen(vm, perf, chatBudget, gridBudget)
    }
}

/**
 * ViewModels that live exactly as long as this destination is shown: leaving the player
 * releases ExoPlayer and closes the chat socket instead of keeping them in the activity.
 */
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
