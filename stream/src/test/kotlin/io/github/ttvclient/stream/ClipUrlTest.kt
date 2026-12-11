package io.github.ttvclient.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipUrlTest {
    @Test fun signsTheHighestQuality() {
        val url = TwitchStreamClient.parseClipUrl(
            """{"data":{"clip":{"playbackAccessToken":{"signature":"s","value":"{\"a\":1}"},
               "videoQualities":[{"quality":"360","sourceURL":"https://c.example/360.mp4"},{"quality":"1080","sourceURL":"https://c.example/1080.mp4"}]}}}""",
        )
        assertEquals("https://c.example/1080.mp4?sig=s&token=%7B%22a%22%3A1%7D", url)
    }

    @Test fun missingClipIsNull() = assertNull(TwitchStreamClient.parseClipUrl("""{"data":{"clip":null}}"""))
}
