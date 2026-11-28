package io.github.ttvclient.stream

import org.junit.Test
import org.junit.Assert.assertEquals

class VodChaptersTest {
    @Test fun parsesChaptersInOrder() {
        val body = """{"data":{"video":{"moments":{"edges":[
            {"node":{"positionMilliseconds":15153000,"description":"x","details":{"game":{"displayName":"Just Chatting","boxArtURL":"u"}}}},
            {"node":{"positionMilliseconds":0,"description":"World of Warcraft"}}]}}}}"""
        assertEquals(listOf(VodChapter("World of Warcraft", 0), VodChapter("Just Chatting", 15153000, "u")), parseVodChapters(body))
    }

    @Test fun emptyWhenNoVideoOrMoments() {
        assertEquals(emptyList<VodChapter>(), parseVodChapters("""{"data":{"video":null}}"""))
        assertEquals(emptyList<VodChapter>(), parseVodChapters("""{"data":{"video":{"moments":{"edges":[]}}}}"""))
    }
}
