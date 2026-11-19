package io.github.ttvclient.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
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
import io.github.ttvclient.app.search.SearchViewModel

private sealed interface Dest {
    /** Where Back goes; null = Back leaves the app. */
    val back: Dest? get() = null

    data object Login : Dest
    data object Following : Dest
    data object Search : Dest { override val back: Dest get() = Following }
    data class Player(val channel: String, val chatOnly: Boolean = false, override val back: Dest? = null) : Dest
    data class Channel(val ref: ChannelRef, override val back: Dest = Following) : Dest
    data class Vod(val video: Video, val channel: Channel) : Dest {
        override val back: Dest get() = channel
    }
}

class MainActivity : ComponentActivity() {

    // Separate budgets so a screen full of grid emotes can't starve the chat (and vice versa).
    private val chatBudget = AnimationBudget(max = 12)
    private val gridBudget = AnimationBudget(max = 8)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val app = application as TtvApp
        // adb shell am start -n io.github.ttvclient/io.github.ttvclient.app.MainActivity --es channel <login>
        // opens that channel's player directly (what scripts/perf.sh uses); without it the app
        // opens the followed list, or the sign-in screen when there's no account.
        val channel = intent.getStringExtra("channel")?.takeIf { it.isNotBlank() }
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

            MaterialTheme(colorScheme = darkColorScheme()) {
                when (val d = dest) {
                    Dest.Login -> ScopedViewModels(d) {
                        LoginScreen(viewModel { LoginViewModel(app.twitchId, app.session) })
                    }
                    Dest.Following -> {
                        // Activity scope: the list, scroll and focus survive a trip to the player.
                        val vm = viewModel { FollowingViewModel(app.helix, app.session) }
                        val preview = remember { FocusPreview(app, app.http) }
                        DisposableEffect(preview) { onDispose { preview.release() } }
                        FollowingScreen(
                            vm,
                            preview,
                            account?.login.orEmpty(),
                            onOpen = { dest = Dest.Player(it, back = Dest.Following) },
                            onChannel = { dest = Dest.Channel(it) },
                            onSearch = { dest = Dest.Search },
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
                    is Dest.Player -> ScopedViewModels(d) { PlayerDestination(app, d, maxHeight) }
                }
            }
        }
    }

    @Composable
    private fun VodDestination(app: TtvApp, d: Dest.Vod) {
        val ref = d.channel.ref
        val player = viewModel { VodPlayerViewModel(app, app.http, d.video) }
        val chat = viewModel {
            val replay = VodChatReplay(ref.login, ref.userId, fetch = { offset ->
                app.vodChat.page(d.video.id, offset, ref.login, ref.userId)
            })
            ChatViewModel(ref.login, replay.events(player.positionMs), app.emoteRepository, app.badgeRepository)
        }
        VodPlayerScreen(player, chat, ref.displayName, chatBudget)
    }

    @Composable
    private fun PlayerDestination(app: TtvApp, d: Dest.Player, maxHeight: Int) {
        val vm = viewModel { ChatViewModel(d.channel, app.chatClient.connect(d.channel), app.emoteRepository, app.badgeRepository) }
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
        if (player != null) PlayerScreen(player, vm, perf, chatBudget, now)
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
