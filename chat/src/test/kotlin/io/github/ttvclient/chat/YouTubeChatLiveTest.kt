package io.github.ttvclient.chat

import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Test

/** Against youtube.com; run with `-PliveTests -Pchannel=<handle that is live>`. */
class YouTubeChatLiveTest {
    @Test fun readsALiveChat() = runBlocking {
        val handle = YouTubeChat.handle(System.getProperty("channel") ?: "@LofiGirl")!!
        val events = withTimeout(60_000) { YouTubeChat(OkHttpClient()).watch(handle).take(20).toList() }
        events.forEach(::println)
        check(events.first() == YouTubeEvent.Live) { "not live: ${events.first()}" }
    }
}
