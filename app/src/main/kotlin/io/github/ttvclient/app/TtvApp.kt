package io.github.ttvclient.app

import android.app.Application
import android.os.Build
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.svg.SvgDecoder
import coil3.disk.DiskCache
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import io.github.ttvclient.api.HelixClient
import io.github.ttvclient.api.LiveEvents
import io.github.ttvclient.api.TwitchIdClient
import io.github.ttvclient.api.TwitchSession
import io.github.ttvclient.app.auth.PrefsTokenStore
import io.github.ttvclient.chat.ChannelActivityFeed
import io.github.ttvclient.chat.PinnedMessages
import io.github.ttvclient.chat.RecentMessages
import io.github.ttvclient.chat.TwitchChatClient
import io.github.ttvclient.chat.VodChatClient
import io.github.ttvclient.emotes.BadgeImage
import io.github.ttvclient.emotes.BadgeRepository
import io.github.ttvclient.emotes.EmoteRepository
import io.github.ttvclient.emotes.providers.UserBadgeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.Cache
import io.github.ttvclient.app.image.LinkPreviews
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import java.util.concurrent.TimeUnit

class TtvApp : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        AppText.init(this, settings.language)
        io.github.ttvclient.app.home.TvHomeJob.schedule(this)
    }

    /** For work that outlives the screen that started it. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // Caches emote API JSON (providers send Cache-Control). Images use Coil's disk cache.
            .cache(Cache(cacheDir.resolve("http"), 10L * 1024 * 1024))
            .pingInterval(0, TimeUnit.SECONDS) // Twitch IRC uses its own PING/PONG
            .build()
    }

    val updater: io.github.ttvclient.app.update.Updater by lazy { io.github.ttvclient.app.update.Updater(this, http) }

    val chatClient: TwitchChatClient by lazy { TwitchChatClient(http, history = RecentMessages(http)::fetch) }
    val pinnedMessages: PinnedMessages by lazy { PinnedMessages(http) }
    val youTubeChat: io.github.ttvclient.chat.YouTubeChat by lazy { io.github.ttvclient.chat.YouTubeChat(http) }
    val liveEvents: LiveEvents by lazy { LiveEvents(http) }
    val channelActivity: ChannelActivityFeed by lazy { ChannelActivityFeed(http) }
    val vodChat: VodChatClient by lazy { VodChatClient(http) }
    val emoteRepository: EmoteRepository by lazy { EmoteRepository(http) }
    val badgeRepository: BadgeRepository by lazy {
        BadgeRepository(UserBadgeClient(http)) { id ->
            helix.chatBadges(id).map { BadgeImage(it.key, it.title, it.urls) }
        }
    }
    val settings: AppSettings by lazy { AppSettings(this) }
    val vodProgress: io.github.ttvclient.app.player.VodProgress by lazy { io.github.ttvclient.app.player.VodProgress(this) }
    val linkPreviews: LinkPreviews by lazy { LinkPreviews(http) }

    val twitchId: TwitchIdClient by lazy { TwitchIdClient(http, BuildConfig.TWITCH_CLIENT_ID) }
    val session: TwitchSession by lazy { TwitchSession(twitchId, PrefsTokenStore(this)) }
    val helix: HelixClient by lazy { HelixClient(http, BuildConfig.TWITCH_CLIENT_ID, session) }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { http }))
                // Animated WebP/GIF via ImageDecoder on API 28+; older TVs get GIF only
                // (animated WebP falls back to its first frame there).
                if (Build.VERSION.SDK_INT >= 28) add(AnimatedImageDecoder.Factory()) else add(GifDecoder.Factory())
                add(SvgDecoder.Factory()) // BTTV badges are SVG only.
            }
            .memoryCache {
                MemoryCache.Builder().maxSizePercent(context, 0.15).build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("emotes").toOkioPath())
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            .build()
}
