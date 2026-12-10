package io.github.ttvclient.stream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import kotlin.random.Random

/** Signed token that usher requires to hand out a playlist. Valid for a limited time. */
data class PlaybackToken(val value: String, val signature: String)

data class LiveStream(val login: String, val masterUrl: String, val variants: List<Variant>)

class StreamOfflineException(login: String) : IOException("$login is offline")

/** usher refused the VOD: 403 for subscriber-only, 404 for deleted or not yet available. */
class VodUnavailableException(videoId: String, val code: Int) : IOException("VOD $videoId HTTP $code")

/**
 * Resolves a channel login to a playable HLS master playlist, anonymously:
 * 1. `PlaybackAccessToken` on gql.twitch.tv returns a signed token,
 * 2. usher.ttvnw.net returns the master playlist for that token (404 when the channel is offline).
 *
 * Uses the query text rather than the persisted-query hash, so a hash rotation on Twitch's side
 * doesn't break playback.
 */
class TwitchStreamClient(
    private val http: OkHttpClient,
    /** Twitch's public web client ID, which every anonymous third-party player uses. */
    private val clientId: String = WEB_CLIENT_ID,
    /** What usher may send. Above 1080p Twitch only serves HEVC/AV1, so ask for those just when the device decodes them. */
    private val codecs: String = "avc1",
) {

    /** Signed MP4 URL of a clip's best rendition. */
    suspend fun resolveClip(slug: String): String = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("query", "query(\$slug: ID!) { clip(slug: \$slug) { playbackAccessToken(params: {platform: \"web\", " +
                "playerBackend: \"mediaplayer\", playerType: \"site\"}) { signature value } videoQualities { quality sourceURL } } }")
            putJsonObject("variables") { put("slug", slug) }
        }.toString()
        http.newCall(Request.Builder().url(GQL_URL).header("Client-ID", clientId).post(body.toRequestBody(JSON)).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("GQL HTTP ${r.code}")
            parseClipUrl(r.body?.string().orEmpty()) ?: throw IOException("clip $slug is not available")
        }
    }

    /**
     * [playerType] and [platform] pick which player Twitch thinks is asking. "site"/"web" is the
     * normal player; other types (embed, autoplay/android, ...) get the same segments but often no
     * stitched ads, which [TwitchBackupPlaylist] uses to fill ad breaks.
     */
    suspend fun accessToken(login: String, playerType: String = "site", platform: String = "web"): PlaybackToken =
        token(live = true, id = login, playerType = playerType, platform = platform)

    /** Muted-audio stretches of a VOD, read from any rendition's media playlist; empty when it can't be fetched. */
    suspend fun vodMutedRanges(masterUrl: String): List<LongRange> = withContext(Dispatchers.IO) {
        fun get(url: String) = http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body?.string().orEmpty()
        }
        try {
            val media = MasterPlaylist.parse(get(masterUrl)).firstOrNull { !it.isAudioOnly }?.url ?: return@withContext emptyList()
            MutedSegments.parse(get(media))
        } catch (e: IOException) {
            emptyList()
        }
    }

    /** Game-change chapters of a VOD; empty when it has none or the lookup fails (they're a nicety). */
    suspend fun vodChapters(videoId: String): List<VodChapter> = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("query", "query(\$id: ID!) { video(id: \$id) { moments(momentRequestType: VIDEO_CHAPTER_MARKERS) { edges { node { " +
                "positionMilliseconds description details { ... on GameChangeMomentDetails { game { displayName boxArtURL(width: 90, height: 120) } } } } } } } }")
            putJsonObject("variables") { put("id", videoId) }
        }.toString()
        try {
            http.newCall(Request.Builder().url(GQL_URL).header("Client-ID", clientId).post(body.toRequestBody(JSON)).build()).execute().use { r ->
                if (!r.isSuccessful) emptyList() else parseVodChapters(r.body?.string().orEmpty())
            }
        } catch (e: IOException) {
            emptyList()
        } catch (e: kotlinx.serialization.SerializationException) {
            emptyList()
        }
    }

    /** Token for a past broadcast, highlight or upload. Anonymous, so sub-only VODs are refused by usher. */
    suspend fun vodAccessToken(videoId: String): PlaybackToken =
        token(live = false, id = videoId, playerType = "site", platform = "web")

    private suspend fun token(live: Boolean, id: String, playerType: String, platform: String): PlaybackToken = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("operationName", "PlaybackAccessToken_Template")
            put("query", TOKEN_QUERY)
            putJsonObject("variables") {
                put("isLive", live)
                put("login", if (live) id else "")
                put("isVod", !live)
                put("vodID", if (live) "" else id)
                put("playerType", playerType)
                put("platform", platform)
            }
        }.toString()
        val req = Request.Builder()
            .url(GQL_URL)
            .header("Client-ID", clientId)
            .post(body.toRequestBody(JSON))
            .build()
        val text = http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("GQL HTTP ${resp.code}")
            resp.body?.string() ?: throw IOException("GQL empty body")
        }
        val root = json.parseToJsonElement(text).jsonObject
        val key = if (live) "streamPlaybackAccessToken" else "videoPlaybackAccessToken"
        val tok = (root["data"] as? JsonObject)?.get(key) as? JsonObject
            ?: throw IOException("GQL returned no token: ${text.take(200)}")
        PlaybackToken(
            value = tok["value"]?.jsonPrimitive?.contentOrNull ?: throw IOException("token without value"),
            signature = tok["signature"]?.jsonPrimitive?.contentOrNull ?: throw IOException("token without signature"),
        )
    }

    /**
     * Master playlist URL for a VOD. Unlike live, the variants are plain fMP4/TS playlists with
     * every segment listed, so ExoPlayer can seek anywhere. Throws [VodUnavailableException] when
     * usher refuses it (sub-only, deleted, or still processing).
     */
    suspend fun resolveVod(videoId: String): String {
        val token = vodAccessToken(videoId)
        val url = "$USHER_VOD_URL/$videoId.m3u8".toHttpUrl().newBuilder()
            .addQueryParameter("sig", token.signature)
            .addQueryParameter("token", token.value)
            .addQueryParameter("allow_source", "true")
            .addQueryParameter("allow_audio_only", "true")
            .addQueryParameter("player_backend", "mediaplayer")
            .addQueryParameter("playlist_include_framerate", "true")
            .addQueryParameter("supported_codecs", codecs)
            .addQueryParameter("p", Random.nextInt(0, 1_000_000).toString())
            .build()
            .toString()
        withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (resp.code == 403 || resp.code == 404) throw VodUnavailableException(videoId, resp.code)
                if (!resp.isSuccessful) throw IOException("usher HTTP ${resp.code}")
            }
        }
        return url
    }

    fun masterPlaylistUrl(login: String, token: PlaybackToken, lowLatency: Boolean = true): String =
        "$USHER_URL/${login.lowercase()}.m3u8".toHttpUrl().newBuilder()
            .addQueryParameter("sig", token.signature)
            .addQueryParameter("token", token.value)
            .addQueryParameter("allow_source", "true")
            .addQueryParameter("allow_audio_only", "true")
            .addQueryParameter("fast_bread", lowLatency.toString())
            .addQueryParameter("player_backend", "mediaplayer")
            .addQueryParameter("playlist_include_framerate", "true")
            .addQueryParameter("supported_codecs", codecs)
            .addQueryParameter("p", Random.nextInt(0, 1_000_000).toString())
            .build()
            .toString()

    /** Token + master playlist. Throws [StreamOfflineException] when the channel isn't live. */
    suspend fun resolve(login: String, lowLatency: Boolean = true): LiveStream {
        val url = masterPlaylistUrl(login, accessToken(login), lowLatency)
        val playlist = withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                when {
                    resp.code == 404 -> throw StreamOfflineException(login)
                    !resp.isSuccessful -> throw IOException("usher HTTP ${resp.code}")
                    else -> resp.body?.string().orEmpty()
                }
            }
        }
        return LiveStream(login, url, MasterPlaylist.parse(playlist))
    }

    companion object {
        internal fun parseClipUrl(response: String): String? {
            val clip = ((json.parseToJsonElement(response) as? JsonObject)?.get("data") as? JsonObject)?.get("clip") as? JsonObject ?: return null
            val token = clip["playbackAccessToken"] as? JsonObject ?: return null
            val best = (clip["videoQualities"] as? kotlinx.serialization.json.JsonArray).orEmpty()
                .filterIsInstance<JsonObject>()
                .maxByOrNull { it["quality"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0 }
            val url = best?.get("sourceURL")?.jsonPrimitive?.contentOrNull?.toHttpUrlOrNull() ?: return null
            return url.newBuilder()
                .addQueryParameter("sig", token["signature"]?.jsonPrimitive?.contentOrNull ?: return null)
                .addQueryParameter("token", token["value"]?.jsonPrimitive?.contentOrNull ?: return null)
                .build()
                .toString()
        }

        const val WEB_CLIENT_ID = "kimne78kx3ncx6brgo4mv6wki5h1ko"
        private const val GQL_URL = "https://gql.twitch.tv/gql"
        private const val USHER_URL = "https://usher.ttvnw.net/api/channel/hls"
        private const val USHER_VOD_URL = "https://usher.ttvnw.net/vod"
        private val JSON = "application/json".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }
        private const val TOKEN_QUERY =
            "query PlaybackAccessToken_Template(\$login: String!, \$isLive: Boolean!, \$vodID: ID!, \$isVod: Boolean!, " +
                "\$playerType: String!, \$platform: String!) { " +
                "streamPlaybackAccessToken(channelName: \$login, params: {platform: \$platform, playerBackend: \"mediaplayer\", " +
                "playerType: \$playerType}) @include(if: \$isLive) { value signature __typename } " +
                "videoPlaybackAccessToken(id: \$vodID, params: {platform: \$platform, playerBackend: \"mediaplayer\", " +
                "playerType: \$playerType}) @include(if: \$isVod) { value signature __typename } }"
    }
}
