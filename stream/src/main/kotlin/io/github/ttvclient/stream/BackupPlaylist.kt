package io.github.ttvclient.stream

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** Supplies a second media playlist of the same channel, used to fill ad breaks. Blocking. */
fun interface BackupPlaylistSource {
    /** The backup media playlist text, or null when none could be fetched. */
    fun mediaPlaylist(): String?
}

/**
 * Fetches the channel's media playlist as another player type would see it.
 *
 * Every player type gets the same live segments with the same `#EXT-X-PROGRAM-DATE-TIME` stamps
 * (sequence numbers differ: `site` numbers each session from 0), but Twitch stitches ads per
 * player type, and types like `embed` or `autoplay` often get none. So during an ad in the main
 * playlist, the backup segment with the ad's date is the live segment the ad replaced. Same approach as the TwitchAdSolutions `vaft` script.
 *
 * Tries [playerTypes] in order, keeps the first one whose playlist has no ad, and moves on to
 * the next when that one starts serving ads too. Picks the best rendition of at most [maxHeight]
 * lines, read each time a type is resolved. [log] gets the type that wins and those that don't.
 *
 * Call it from a background thread: it does network I/O. ExoPlayer's loader threads are fine.
 */
class TwitchBackupPlaylist(
    private val client: TwitchStreamClient,
    private val http: OkHttpClient,
    private val login: String,
    private val playerTypes: List<PlayerType> = DEFAULT_TYPES,
    private val maxHeight: () -> Int = { Int.MAX_VALUE },
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
) : BackupPlaylistSource {

    data class PlayerType(val playerType: String, val platform: String)

    private var index = 0
    private var mediaUrl: String? = null
    private var resolvedAt = 0L
    private var pickedName = ""

    private val failedAt = HashMap<Int, Long>()

    /** Player type and rendition of the last playlist returned, for diagnostics. */
    @Volatile var lastPick: String = ""
        private set

    private fun cooling(i: Int) = failedAt[i]?.let { clock() - it < COOLDOWN_MS } == true

    @Synchronized
    override fun mediaPlaylist(): String? {
        var fallback: String? = null
        val allCooling = playerTypes.indices.all(::cooling)
        repeat(playerTypes.size) {
            if (!allCooling && cooling(index)) {
                index = (index + 1) % playerTypes.size
                mediaUrl = null
                return@repeat
            }
            val text = try {
                fetch()
            } catch (e: IOException) {
                null
            }
            if (text != null && !hasAds(text)) {
                failedAt.remove(index)
                val won = "${playerTypes[index].playerType}/${playerTypes[index].platform} $pickedName"
                if (won != lastPick) log("backup from $won")
                lastPick = won
                return text
            }
            failedAt[index] = clock()
            log("backup ${playerTypes[index].playerType}/${playerTypes[index].platform} " + if (text == null) "failed" else "has ads")
            if (text != null && fallback == null) fallback = text
            index = (index + 1) % playerTypes.size
            mediaUrl = null
        }
        return fallback
    }

    private fun fetch(): String {
        val url = mediaUrl?.takeIf { clock() - resolvedAt < TOKEN_REFRESH_MS } ?: resolve()
        return http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                mediaUrl = null // expired token or rotated edge: resolve again next time
                throw IOException("backup playlist HTTP ${resp.code}")
            }
            resp.body?.string().orEmpty()
        }
    }

    private fun resolve(): String {
        val type = playerTypes[index]
        val token = runBlocking { client.accessToken(login, type.playerType, type.platform) }
        val master = http.newCall(Request.Builder().url(client.masterPlaylistUrl(login, token)).build()).execute()
            .use { resp ->
                if (!resp.isSuccessful) throw IOException("backup usher HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        val video = MasterPlaylist.parse(master).filterNot { it.isAudioOnly }
        val limit = maxHeight()
        val pick = video.filter { (it.height ?: 0) <= limit }.maxByOrNull { it.bandwidth }
            ?: video.minByOrNull { it.bandwidth }
            ?: throw IOException("backup master has no video rendition")
        mediaUrl = pick.url
        pickedName = pick.name
        resolvedAt = clock()
        return pick.url
    }

    companion object {
        val DEFAULT_TYPES = listOf(
            PlayerType("embed", "web"),
            PlayerType("autoplay", "android"),
            PlayerType("popout", "web"),
            PlayerType("picture-by-picture", "web"),
            PlayerType("mobile_web", "web"),
            PlayerType("site", "ios"),
            PlayerType("channel_home_live", "web"),
            PlayerType("dashboard", "web"),
            PlayerType("site", "web"),
        )

        /** A type that served ads or failed is skipped this long; ads often clear within seconds. */
        private const val COOLDOWN_MS = 5_000L

        /** Tokens last about 20 minutes; resolve before that. */
        private const val TOKEN_REFRESH_MS = 10 * 60_000L

        internal fun hasAds(media: String): Boolean =
            "stitched-ad" in media || media.lineSequence().any {
                it.startsWith("#EXTINF:") && !it.substringAfter(',', "").trim().startsWith("live")
            }
    }
}
