package io.github.ttvclient.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterPlaylistTest {
    // Trimmed copy of a real usher response (URLs shortened).
    private val sample = """
        #EXTM3U
        #EXT-X-TWITCH-INFO:NODE="video-edge-c2a1b4.iad05",MANIFEST-NODE-TYPE="weaver_cluster",SERVING-ID="abc"
        #EXT-X-MEDIA:TYPE=VIDEO,GROUP-ID="chunked",NAME="1080p60 (source)",AUTOSELECT=YES,DEFAULT=YES
        #EXT-X-STREAM-INF:BANDWIDTH=8520342,RESOLUTION=1920x1080,CODECS="avc1.64002A,mp4a.40.2",VIDEO="chunked",FRAME-RATE=60.000
        https://video-weaver.example/v1/playlist/chunked.m3u8
        #EXT-X-MEDIA:TYPE=VIDEO,GROUP-ID="720p60",NAME="720p60",AUTOSELECT=YES,DEFAULT=YES
        #EXT-X-STREAM-INF:BANDWIDTH=3422999,RESOLUTION=1280x720,CODECS="avc1.4D401F,mp4a.40.2",VIDEO="720p60",FRAME-RATE=60.000
        https://video-weaver.example/v1/playlist/720p60.m3u8
        #EXT-X-MEDIA:TYPE=VIDEO,GROUP-ID="audio_only",NAME="audio_only",AUTOSELECT=NO,DEFAULT=NO
        #EXT-X-STREAM-INF:BANDWIDTH=160000,CODECS="mp4a.40.2",VIDEO="audio_only"
        https://video-weaver.example/v1/playlist/audio_only.m3u8
    """.trimIndent()

    @Test fun parsesVariantsWithTwitchNames() {
        val v = MasterPlaylist.parse(sample)
        assertEquals(listOf("1080p60 (source)", "720p60", "audio_only"), v.map { it.name })
        assertEquals(1080, v[0].height)
        assertEquals(60f, v[0].frameRate)
        assertEquals("avc1.64002A,mp4a.40.2", v[0].codecs)
        assertEquals("https://video-weaver.example/v1/playlist/720p60.m3u8", v[1].url)
        assertTrue(v[2].isAudioOnly)
        assertNull(v[2].frameRate)
    }

    @Test fun audioOnlyKeepsJustThatRendition() {
        val out = MasterPlaylist.audioOnly(sample)
        assertEquals(listOf("audio_only"), MasterPlaylist.parse(out).map { it.name })
        assertTrue("#EXT-X-TWITCH-INFO" in out)
        assertTrue("chunked" !in out && "720p60" !in out)
        val noAudio = sample.lines().filterNot { "audio_only" in it }.joinToString("\n")
        assertEquals(noAudio, MasterPlaylist.audioOnly(noAudio))
    }

    @Test fun usherUrlCarriesTokenAndChannel() {
        val url = TwitchStreamClient(okhttp3.OkHttpClient())
            .masterPlaylistUrl("Caedrel", PlaybackToken(value = """{"a":1}""", signature = "sig123"))
        assertTrue(url, url.startsWith("https://usher.ttvnw.net/api/channel/hls/caedrel.m3u8?sig=sig123&token="))
        assertTrue(url, "supported_codecs=avc1" in url)
    }
}
