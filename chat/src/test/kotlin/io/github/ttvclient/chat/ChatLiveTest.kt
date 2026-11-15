package io.github.ttvclient.chat

import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hits real Twitch IRC. Run: ./gradlew :chat:test -PliveTests -Pchannel=<login> */
class ChatLiveTest {
    private val channel = System.getProperty("channel") ?: "caedrel"

    @Test fun joinsAnonymouslyAndReceivesMessages() = runBlocking {
        val client = TwitchChatClient(OkHttpClient())
        withTimeout(60_000) {
            val flow = client.connect(channel)
            val room = flow.filterIsInstance<ChatEvent.RoomState>().first()
            println("ROOMSTATE ${room.channel} room-id=${room.roomId}")
            val msgs = flow.filterIsInstance<ChatEvent.Message>().take(5).toList()
            msgs.forEach { println("${it.message.displayName}: ${it.message.text} emotes=${it.message.twitchEmotes}") }
            assertTrue(room.roomId.isNotEmpty())
            assertTrue(msgs.size == 5)
        }
    }
}
