package io.github.ttvclient.chat

import org.junit.Test
import org.junit.Assert.assertEquals

class RecentMessagesTest {
    @Test
    fun `keeps chat lines in order and drops moderation lines`() {
        val body = """{"messages":[
          "@id=a;room-id=1;user-id=2;display-name=Ann;historical=1 :ann!ann@ann.tmi.twitch.tv PRIVMSG #chan :first",
          "@room-id=1;target-user-id=2 :tmi.twitch.tv CLEARCHAT #chan :ann",
          "@id=b;room-id=1;user-id=3;display-name=Bob;historical=1 :bob!bob@bob.tmi.twitch.tv PRIVMSG #chan :second"
        ],"error":null}"""
        assertEquals(listOf("first", "second"), RecentMessages.parse(body).map { it.text })
    }

    @Test
    fun `a body without messages gives an empty list`() {
        assertEquals(emptyList<ChatMessage>(), RecentMessages.parse("""{"error":"x"}"""))
    }
}
