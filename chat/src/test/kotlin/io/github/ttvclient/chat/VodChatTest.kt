package io.github.ttvclient.chat

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VodChatTest {

    @Test
    fun parsesFragmentsIntoTextAndEmoteRanges() {
        val body = """
            {"data":{"video":{"comments":{"edges":[
              {"node":{"id":"b","contentOffsetSeconds":12,"commenter":{"id":"2","login":"bob","displayName":"Bob"},
                "message":{"userColor":"","userBadges":[{"setID":"subscriber","version":"12"}],
                  "fragments":[{"text":"hi ","emote":null},{"text":"Kappa","emote":{"emoteID":"25"}},{"text":" ok","emote":null}]}}},
              {"node":{"id":"a","contentOffsetSeconds":10,"commenter":{"id":"1","login":"amy","displayName":"Amy"},
                "message":{"userColor":"#FF0000","userBadges":[],"fragments":[{"text":"first","emote":null}]}}},
              {"node":{"id":"gone","contentOffsetSeconds":11,"commenter":null,
                "message":{"userColor":null,"userBadges":[],"fragments":[{"text":"x","emote":null}]}}}
            ]}}}}
        """.trimIndent()
        val out = VodChatClient.parse(body, "chan", "99")
        assertEquals(listOf("a", "b"), out.map { it.message.id })
        assertEquals(10_000L, out[0].offsetMs)
        val bob = out[1].message
        assertEquals("hi Kappa ok", bob.text)
        assertEquals(listOf(TwitchEmoteRange("25", 3, 8)), bob.twitchEmotes)
        assertEquals(null, bob.color)
        assertEquals(listOf(Badge("subscriber", "12")), bob.badges)
        assertEquals("99", bob.roomId)
    }

    @Test
    fun actionWrapperIsStrippedAndEmotesShifted() {
        val body = """{"data":{"video":{"comments":{"edges":[{"node":{"id":"m","contentOffsetSeconds":1,
            "commenter":{"id":"1","login":"amy","displayName":"Amy"},
            "message":{"userColor":"#00FF00","userBadges":[],"fragments":[{"text":"\u0001ACTION waves ","emote":null},
            {"text":"Kappa","emote":{"emoteID":"25"}},{"text":"\u0001","emote":null}]}}}]}}}}"""
        val m = VodChatClient.parse(body, "c", null).single().message
        assertTrue(m.isAction)
        assertEquals("waves Kappa", m.text)
        assertEquals(listOf(TwitchEmoteRange("25", 6, 11)), m.twitchEmotes)
    }

    /** Fake chat: one message every second from 0 to [end]; pages hold 5 and start at the asked second. */
    private fun fakeChat(end: Int, calls: MutableList<Int>): suspend (Int) -> List<ReplayComment> = { from ->
        calls += from
        (from..minOf(from + 4, end)).map { s ->
            ReplayComment(s * 1000L, ChatMessage("m$s", "c", "1", "u", "u", "U", null, "msg $s", false, emptyList(), emptyList(), 0))
        }
    }

    @Test
    fun emitsMessagesAsThePlayheadPassesThem() = runTest {
        val pos = MutableStateFlow(30_000L)
        val calls = mutableListOf<Int>()
        val got = mutableListOf<String>()
        val job = launch {
            VodChatReplay("c", "1", fakeChat(100, calls), tickMs = 250).events(pos)
                .filterIsInstance<ChatEvent.Message>().collect { got += it.message.id }
        }
        advanceTimeBy(100)
        // Backlog: the 10 s before the playhead, already due.
        assertEquals((20..30).map { "m$it" }, got)
        got.clear()
        pos.value = 33_500L
        advanceTimeBy(300)
        assertEquals(listOf("m31", "m32", "m33"), got)
        assertEquals(20, calls.first())
        job.cancel()
    }

    @Test
    fun seekClearsAndRefillsFromTheNewPosition() = runTest {
        val pos = MutableStateFlow(10_000L)
        val events = mutableListOf<ChatEvent>()
        val job = launch { VodChatReplay("c", "1", fakeChat(500, mutableListOf())).events(pos).collect { events += it } }
        advanceTimeBy(100)
        events.clear()
        pos.value = 300_000L
        advanceTimeBy(300)
        assertTrue(events.first() is ChatEvent.ClearChat)
        val ids = events.filterIsInstance<ChatEvent.Message>().map { it.message.id }
        assertEquals((290..300).map { "m$it" }, ids)
        job.cancel()
    }

    @Test
    fun stopsAskingPastTheEndOfTheChat() = runTest {
        val pos = MutableStateFlow(0L)
        val calls = mutableListOf<Int>()
        val job = launch { VodChatReplay("c", "1", fakeChat(3, calls)).events(pos).collect { } }
        pos.value = 60_000L - 1 // not a seek: step forward in small increments
        repeat(60) { advanceTimeBy(250) }
        val before = calls.size
        repeat(40) { advanceTimeBy(250) }
        assertEquals(before, calls.size)
        job.cancel()
    }
}
