package io.github.ttvclient.stream

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hits gql.twitch.tv and usher. Run: ./gradlew :stream:test -PliveTests -Pchannel=<live login> */
class StreamLiveTest {
    private val channel = System.getProperty("channel") ?: "ohnepixel"

    @Test fun resolvesLiveMasterAndMediaPlaylist() = runBlocking {
        val http = OkHttpClient()
        val stream = try {
            TwitchStreamClient(http).resolve(channel)
        } catch (e: StreamOfflineException) {
            println("SKIP: $channel is offline; pass -Pchannel=<live login>")
            return@runBlocking
        }
        stream.variants.forEach { println(it.copy(url = it.url.take(60))) }
        assertTrue(stream.variants.any { !it.isAudioOnly })
        val media = http.newCall(Request.Builder().url(stream.variants.first().url).build()).execute().use { it.body!!.string() }
        println(media.lineSequence().take(12).joinToString("\n"))
        assertTrue(media.startsWith("#EXTM3U"))
    }
}
