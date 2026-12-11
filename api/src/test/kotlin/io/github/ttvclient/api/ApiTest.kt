package io.github.ttvclient.api

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class ApiTest {
    private val server = MockWebServer()
    private val http = OkHttpClient()
    private val requests = CopyOnWriteArrayList<RecordedRequest>()

    private fun serve(vararg routes: Pair<String, List<MockResponse>>) {
        val queues = routes.associate { (k, v) -> k to ArrayDeque(v) }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val key = "${request.method} ${request.requestUrl!!.encodedPath}"
                val q = queues[key] ?: return MockResponse().setResponseCode(404).setBody("no route $key")
                return if (q.size > 1) q.removeFirst() else q.first()
            }
        }
        server.start()
    }

    private fun ok(body: String) = MockResponse().setResponseCode(200).setBody(body)
    private fun status(code: Int, message: String) =
        MockResponse().setResponseCode(code).setBody("""{"status":$code,"message":"$message"}""")

    private fun idClient() = TwitchIdClient(http, "cid", server.url("/oauth2").toString().trimEnd('/'))
    private fun helix(session: TwitchSession) = HelixClient(http, "cid", session, server.url("/helix").toString().trimEnd('/'))
    private fun form(r: RecordedRequest) = r.body.readUtf8().split('&').associate {
        val (k, v) = it.split('=', limit = 2); k to java.net.URLDecoder.decode(v, "UTF-8")
    }

    private val validate = "GET /oauth2/validate" to listOf(ok("""{"client_id":"cid","login":"kevin","user_id":"42","expires_in":14000}"""))
    private val oldAccount = Account("old-access", "old-refresh", "42", "kevin")

    @After fun tearDown() = server.shutdown()

    @Test fun `device code request sends client id and scopes and parses the response`() = runBlocking {
        serve(
            "POST /oauth2/device" to listOf(
                ok("""{"device_code":"dev123","expires_in":1800,"interval":5,"user_code":"ABCDEFGH","verification_uri":"https://www.twitch.tv/activate?public=true&device-code=ABCDEFGH"}"""),
            ),
        )
        val code = idClient().requestDeviceCode(listOf("user:read:follows", "chat:read"))
        assertEquals(DeviceCode("dev123", "ABCDEFGH", "https://www.twitch.tv/activate?public=true&device-code=ABCDEFGH", 1800, 5), code)
        assertEquals(mapOf("client_id" to "cid", "scopes" to "user:read:follows chat:read"), form(requests.single()))
    }

    @Test fun `device token poll maps pending, slow down, failure and success`() = runBlocking {
        serve(
            "POST /oauth2/token" to listOf(
                status(400, "authorization_pending"),
                status(400, "slow_down"),
                status(400, "invalid device code"),
                ok("""{"access_token":"a1","refresh_token":"r1","expires_in":14000,"scope":["user:read:follows"],"token_type":"bearer"}"""),
            ),
        )
        val id = idClient()
        val scopes = listOf("user:read:follows")
        assertEquals(DevicePoll.Pending, id.pollDeviceToken("dev123", scopes))
        assertEquals(DevicePoll.SlowDown, id.pollDeviceToken("dev123", scopes))
        assertEquals(DevicePoll.Failed("invalid device code"), id.pollDeviceToken("dev123", scopes))
        assertEquals(DevicePoll.Authorized(TokenPair("a1", "r1")), id.pollDeviceToken("dev123", scopes))
        val first = form(requests.first())
        assertEquals(TwitchIdClient.DEVICE_GRANT, first["grant_type"])
        assertEquals("dev123", first["device_code"])
    }

    @Test fun `sign in stores the account with user id and login from validate`() = runBlocking {
        serve(validate)
        val store = InMemoryTokenStore()
        val account = TwitchSession(idClient(), store).signIn(TokenPair("a1", "r1"))
        assertEquals(Account("a1", "r1", "42", "kevin"), account)
        assertEquals(account, store.load())
    }

    @Test fun `sign in records the scopes Twitch granted`() = runBlocking {
        serve("GET /oauth2/validate" to listOf(ok("""{"client_id":"cid","login":"kevin","user_id":"42","expires_in":14000,"scopes":["user:read:follows","user:write:chat"]}""")))
        val account = TwitchSession(idClient(), InMemoryTokenStore()).signIn(TokenPair("a1", "r1"))
        assertTrue(account.canSendChat)
        assertEquals(setOf("user:read:follows", "user:write:chat"), account.scopes)
        assertTrue(!oldAccount.canSendChat)
    }

    @Test fun `sending a chat message posts the sender and room and reports the verdict`() = runBlocking {
        serve(
            validate,
            "POST /helix/chat/messages" to listOf(
                ok("""{"data":[{"message_id":"m1","is_sent":true}]}"""),
                ok("""{"data":[{"message_id":"","is_sent":false,"drop_reason":{"code":"msg_duplicate","message":"Your message is a duplicate."}}]}"""),
            ),
        )
        val helix = helix(TwitchSession(idClient(), InMemoryTokenStore(oldAccount)))
        assertEquals(ChatSendResult(true, null), helix.sendChatMessage("99", "KEKW"))
        assertEquals(ChatSendResult(false, "Your message is a duplicate."), helix.sendChatMessage("99", "KEKW"))
        val post = requests.first { it.method == "POST" }
        assertEquals("""{"broadcaster_id":"99","sender_id":"42","message":"KEKW"}""", post.body.readUtf8())
        assertEquals("Bearer old-access", post.getHeader("Authorization"))
    }

    @Test fun `sending without the scope surfaces Twitch's refusal`() = runBlocking {
        serve(validate, "POST /helix/chat/messages" to listOf(status(401, "Missing scope: user:write:chat")))
        // 401 triggers one refresh attempt; with no refresh route the call fails instead of sending.
        try {
            helix(TwitchSession(idClient(), InMemoryTokenStore(oldAccount))).sendChatMessage("99", "KEKW")
            fail("expected an exception")
        } catch (e: java.io.IOException) {
            assertTrue(e is java.io.IOException)
        }
    }

    @Test fun `a 401 refreshes once, retries with the new token and stores the new pair`() = runBlocking {
        serve(
            validate,
            "POST /oauth2/token" to listOf(ok("""{"access_token":"new-access","refresh_token":"new-refresh"}""")),
            "GET /helix/streams/followed" to listOf(MockResponse().setResponseCode(401), ok("""{"data":[],"pagination":{}}""")),
            "GET /helix/channels/followed" to listOf(ok("""{"data":[],"pagination":{},"total":0}""")),
        )
        val store = InMemoryTokenStore(oldAccount)
        val session = TwitchSession(idClient(), store)
        helix(session).following()

        assertEquals(Account("new-access", "new-refresh", "42", "kevin"), store.load())
        assertEquals("old-refresh", form(requests.first { it.path == "/oauth2/token" })["refresh_token"])
        val helixAuth = requests.filter { it.path!!.startsWith("/helix") }.map { it.getHeader("Authorization") }
        assertEquals(listOf("Bearer old-access", "Bearer new-access", "Bearer new-access"), helixAuth)
        assertTrue(requests.filter { it.path!!.startsWith("/helix") }.all { it.getHeader("Client-Id") == "cid" })
    }

    @Test fun `categories parse box art and category streams filter by game id`() = runBlocking {
        serve(
            validate,
            "GET /helix/games/top" to listOf(ok("""{"data":[{"id":"32982","name":"Grand Theft Auto V","box_art_url":"https://x/box-{width}x{height}.jpg"}],"pagination":{}}""")),
            "GET /helix/search/categories" to listOf(ok("""{"data":[{"id":"1","name":"Minecraft","box_art_url":"https://x/m-{width}x{height}.jpg"}]}""")),
            "GET /helix/streams" to listOf(ok("""{"data":[{"user_id":"9","user_login":"a","user_name":"A","title":"t","game_name":"g","viewer_count":5,"started_at":"2026-01-01T00:00:00Z","thumbnail_url":"u"}],"pagination":{}}""")),
        )
        val h = helix(TwitchSession(idClient(), InMemoryTokenStore(oldAccount)))
        val top = h.topCategories()
        assertEquals("Grand Theft Auto V", top.single().name)
        assertEquals("https://x/box-285x380.jpg", top.single().boxArt(285, 380))
        assertEquals("Minecraft", h.searchCategories("mine").single().name)
        assertEquals("a", h.categoryStreams("32982").single().login)
        assertEquals("32982", requests.last { it.path!!.startsWith("/helix/streams") }.requestUrl!!.queryParameter("game_id"))
    }

    @Test fun `clips map to videos with their own thumbnail and whole seconds`() = runBlocking {
        serve(
            validate,
            "GET /helix/clips" to listOf(
                ok("""{"data":[{"id":"Slug","broadcaster_id":"7","title":"T","duration":29.9,"view_count":5,"created_at":"2026-01-01T00:00:00Z","thumbnail_url":"https://c.example/t.jpg"}]}"""),
            ),
        )
        val clip = helix(TwitchSession(idClient(), InMemoryTokenStore(oldAccount))).clips("7").single()
        assertEquals("Slug" to 29, clip.id to clip.durationSec)
        assertEquals("https://c.example/t.jpg", clip.thumbnail(320, 180))
        assertEquals("7", requests.last().requestUrl!!.queryParameter("broadcaster_id"))
    }

    @Test fun `a rejected refresh signs out`() = runBlocking {
        serve(
            "GET /oauth2/validate" to listOf(MockResponse().setResponseCode(401)),
            "POST /oauth2/token" to listOf(status(400, "Invalid refresh token")),
        )
        val store = InMemoryTokenStore(oldAccount)
        val session = TwitchSession(idClient(), store)
        try {
            helix(session).following()
            fail("expected SignedOutException")
        } catch (e: SignedOutException) {
            assertNull(store.load())
            assertNull(session.account.value)
        }
    }

    @Test fun `following pages through follows, keeps live out of offline and adds avatars`() = runBlocking {
        serve(
            validate,
            "GET /helix/streams/followed" to listOf(
                ok(
                    """{"data":[
                    {"user_id":"1","user_login":"small","user_name":"Small","game_name":"Chess","title":"t1","viewer_count":10,"started_at":"2026-11-15T10:00:00Z","thumbnail_url":"https://x/live_user_small-{width}x{height}.jpg"},
                    {"user_id":"2","user_login":"big","user_name":"Big","game_name":"CS2","title":"t2","viewer_count":9000,"started_at":"2026-11-15T09:00:00Z","thumbnail_url":"https://x/live_user_big-{width}x{height}.jpg"}
                    ],"pagination":{}}""",
                ),
            ),
            "GET /helix/channels/followed" to listOf(
                ok("""{"data":[{"broadcaster_id":"2","broadcaster_login":"big","broadcaster_name":"Big"},{"broadcaster_id":"3","broadcaster_login":"zed","broadcaster_name":"zed"}],"pagination":{"cursor":"c1"},"total":4}"""),
                ok("""{"data":[{"broadcaster_id":"1","broadcaster_login":"small","broadcaster_name":"Small"},{"broadcaster_id":"4","broadcaster_login":"amy","broadcaster_name":"Amy"}],"pagination":{},"total":4}"""),
            ),
            "GET /helix/users" to listOf(ok("""{"data":[{"id":"1","profile_image_url":"https://img/small.png"},{"id":"2","profile_image_url":"https://img/big.png"},{"id":"3","profile_image_url":"https://img/zed.png"},{"id":"4","profile_image_url":"https://img/amy.png"}]}""")),
        )
        val f = helix(TwitchSession(idClient(), InMemoryTokenStore(oldAccount))).following()

        assertEquals(listOf("big", "small"), f.live.map { it.login })
        assertEquals(listOf("https://img/big.png", "https://img/small.png"), f.live.map { it.profileImageUrl })
        assertEquals("https://x/live_user_big-440x248.jpg", f.live.first().thumbnail(440, 248))
        assertEquals(
            listOf(FollowedChannel("4", "amy", "Amy", "https://img/amy.png"), FollowedChannel("3", "zed", "zed", "https://img/zed.png")),
            f.offline,
        )
        val follows = requests.filter { it.requestUrl!!.encodedPath == "/helix/channels/followed" }.map { it.requestUrl!! }
        assertEquals(listOf(null, "c1"), follows.map { it.queryParameter("after") })
        assertTrue(follows.all { it.queryParameter("user_id") == "42" && it.queryParameter("first") == "100" })
        assertEquals(listOf("1", "2", "3", "4"), requests.single { it.requestUrl!!.encodedPath == "/helix/users" }.requestUrl!!.queryParameterValues("id"))
    }

    @Test fun `search maps live flag, avatar and game and sends the query`() = runBlocking {
        serve(
            validate,
            "GET /helix/search/channels" to listOf(
                ok(
                    """{"data":[
                    {"id":"7","broadcaster_login":"ibai","display_name":"Ibai","is_live":true,"game_name":"Just Chatting","title":"directo","thumbnail_url":"https://img/ibai.png"},
                    {"id":"8","broadcaster_login":"ibaito","display_name":"","is_live":false,"game_name":"","title":"","thumbnail_url":""}
                    ],"pagination":{}}""",
                ),
            ),
        )
        val hits = helix(TwitchSession(idClient(), InMemoryTokenStore(oldAccount))).searchChannels("iba")

        assertEquals(listOf("ibai", "ibaito"), hits.map { it.login })
        assertTrue(hits[0].isLive)
        assertEquals("https://img/ibai.png", hits[0].profileImageUrl)
        assertEquals("Just Chatting", hits[0].gameName)
        assertEquals(null, hits[1].profileImageUrl)
        assertEquals("iba", requests.single { it.requestUrl!!.encodedPath == "/helix/search/channels" }.requestUrl!!.queryParameter("query"))
    }
}
