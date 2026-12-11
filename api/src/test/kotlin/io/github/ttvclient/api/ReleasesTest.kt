package io.github.ttvclient.api

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class ReleasesTest {
    private val server = MockWebServer()
    private fun client() = ReleaseClient(OkHttpClient(), "o/r", server.url("/").toString().trimEnd('/'))
    @After fun stop() = server.shutdown()

    @Test fun `reads the tag and the apk asset of the latest release`() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"tag_name":"v0.2.0","assets":[
            {"name":"notes.txt","browser_download_url":"https://x/notes.txt"},
            {"name":"ttv-client-v0.2.0.apk","browser_download_url":"https://x/a.apk"}]}"""))
        val r = client().latest()!!
        assertEquals("v0.2.0", r.tag)
        assertEquals("https://x/a.apk", r.apkUrl)
        assertEquals("/repos/o/r/releases/latest", server.takeRequest().path)
    }

    @Test fun `no release, no apk, or a private repository means nothing to install`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        assertNull(client().latest())
        server.enqueue(MockResponse().setBody("""{"tag_name":"v0.2.0","assets":[]}"""))
        assertNull(client().latest())
    }

    @Test fun `a server error is reported, not hidden as up to date`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403))
        try { client().latest(); fail() } catch (_: IOException) { }
    }

    @Test fun `versions compare by number`() {
        assertTrue(isNewer("v0.2.0", "0.1.0"))
        assertTrue(isNewer("v0.10.0", "0.9.5"))
        assertTrue(isNewer("v1.0", "0.9.9"))
        assertFalse(isNewer("v0.1.0", "0.1.0"))
        assertFalse(isNewer("v0.1.0", "0.1.0-5-gabc123"))
        assertFalse(isNewer("v0.1.0", "0.1.0-dev"))
        assertTrue(isNewer("v0.2.0", "0.1.0-5-gabc123"))
    }
}
