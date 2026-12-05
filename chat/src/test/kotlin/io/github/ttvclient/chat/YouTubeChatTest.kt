package io.github.ttvclient.chat

import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeChatTest {
    @Test fun aReconnectDoesNotRepeatMessages() = runTest {
        fun message(id: String) = """{"addChatItemAction":{"item":{"liveChatTextMessageRenderer":{"id":"$id",
            "authorExternalChannelId":"UC1","authorName":{"simpleText":"@ana"},"message":{"runs":[{"text":"$id"}]}}}}}"""
        fun chat(vararg ids: String) = """{"continuationContents":{"liveChatContinuation":{
            "continuations":[{"timedContinuationData":{"continuation":"next"}}],"actions":[${ids.joinToString(",") { message(it) }}]}}}"""
        // The chat ends ("{}") after the first page; the next session sends m1 again.
        val polls = ArrayDeque(listOf(chat("m1"), "{}", chat("m1", "m2")))
        val http = OkHttpClient.Builder().addInterceptor { c ->
            val url = c.request().url.toString()
            val body = when {
                url.endsWith("/live") -> """<link rel="canonical" href="https://www.youtube.com/watch?v=2adCwqHWA3c">"""
                "get_live_chat" in url -> polls.removeFirst()
                else -> """"INNERTUBE_CLIENT_VERSION":"2.1" var ytInitialData = {"contents":{"liveChatRenderer":
                    {"continuations":[{"timedContinuationData":{"continuation":"start"}}]}}};</script>"""
            }
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()

        val ids = YouTubeChat(http).watch("@ana").filterIsInstance<YouTubeEvent.Message>().take(2).toList().map { it.id }

        assertEquals(listOf("m1", "m2"), ids)
    }

    @Test fun normalizesWhatTheViewerTypes() {
        assertEquals("@fuslie", YouTubeChat.handle(" fuslie "))
        assertEquals("@fuslie", YouTubeChat.handle("@fuslie"))
        assertEquals("@fuslie", YouTubeChat.handle("https://www.youtube.com/@fuslie/live"))
        assertNull(YouTubeChat.handle(""))
        assertNull(YouTubeChat.handle("two words"))
    }

    @Test fun onlyAWatchCanonicalMeansLive() {
        val live = """<link rel="canonical" href="https://www.youtube.com/watch?v=2adCwqHWA3c">"""
        assertEquals("2adCwqHWA3c", YouTubeChat.liveVideoId(live))
        assertNull(YouTubeChat.liveVideoId("""<link rel="canonical" href="https://www.youtube.com/channel/UC123">"""))
    }

    @Test fun sessionPicksTheUnfilteredChat() {
        val data = """{"contents":{"liveChatRenderer":{"header":{"liveChatHeaderRenderer":{"viewSelector":{"sortFilterSubMenuRenderer":{"subMenuItems":[
            {"continuation":{"reloadContinuationData":{"continuation":"top"}}},
            {"continuation":{"reloadContinuationData":{"continuation":"all"}}}]}}}}}}}"""
        val html = """"INNERTUBE_CLIENT_VERSION":"2.1"<script>window["ytInitialData"] = $data;</script>"""
        assertEquals(YouTubeChat.Session("all", "2.1"), YouTubeChat.session(html))
        assertNull(YouTubeChat.session("<html></html>"))
    }

    @Test fun parsesMessagesEmojiAndModeration() {
        val body = """{"continuationContents":{"liveChatContinuation":{
            "continuations":[{"invalidationContinuationData":{"timeoutMs":10000,"continuation":"next"}}],
            "actions":[
              {"addChatItemAction":{"item":{"liveChatTextMessageRenderer":{"id":"m1","authorExternalChannelId":"UC1",
                "authorName":{"simpleText":"@ana"},"message":{"runs":[{"text":"hi "},{"emoji":{"emojiId":"😀"}},
                {"emoji":{"emojiId":"UC9/x","isCustomEmoji":true,"shortcuts":[":_fusComfy:",":fusComfy:"]}}]}}}}},
              {"addChatItemAction":{"item":{"liveChatViewerEngagementMessageRenderer":{"id":"x"}}}},
              {"removeChatItemAction":{"targetItemId":"m1"}},
              {"removeChatItemByAuthorAction":{"externalChannelId":"UC1"}}
            ]}}}"""
        val page = YouTubeChat.page(body)!!
        assertEquals("next", page.continuation)
        assertEquals(
            listOf(
                YouTubeEvent.Message("m1", "UC1", "ana", "hi 😀:fusComfy:"),
                YouTubeEvent.Deleted("m1"),
                YouTubeEvent.AuthorRemoved("UC1"),
            ),
            page.events,
        )
        assertNull(YouTubeChat.page("{}"))
    }
}
