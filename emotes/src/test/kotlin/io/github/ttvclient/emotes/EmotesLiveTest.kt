package io.github.ttvclient.emotes

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hits the real 7TV/BTTV/FFZ APIs. Run: ./gradlew :emotes:test -PliveTests */
class EmotesLiveTest {
    // caedrel; any Twitch user ID with emotes on all three providers works.
    private val twitchId = System.getProperty("twitchId") ?: "92038375"

    @Test fun loadsGlobalAndChannelFromAllProviders() = runBlocking {
        val repo = EmoteRepository(OkHttpClient())
        repo.loadGlobal()
        repo.loadChannel(twitchId)
        repo.results.value.sortedBy { it.provider }.forEach { println(it) }
        val map = repo.map.value
        println("global=${map.global.size} channel=${map.channel.size} zeroWidth=${map.all.count { it.zeroWidth }}")
        assertTrue(repo.results.value.all { it.error == null })
        assertTrue(map.global.size > 50)
        assertTrue(map.all.any { it.zeroWidth && it.provider == EmoteProvider.SEVENTV })
        val sample = map.all.first { it.animated }
        println("animated sample ${sample.code}: ${sample.urlFor(1f)} static=${sample.urlFor(1f, static = true)}")
    }
}
