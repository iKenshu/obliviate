package io.github.ttvclient.emotes

import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class BadgeRepositoryTest {
    private fun badge(key: String, title: String) = BadgeImage(key, title, listOf("$key/1", "$key/2", "$key/4"))

    private val repo = BadgeRepository { id ->
        if (id == null) listOf(badge("moderator/1", "Moderator"), badge("subscriber/0", "Subscriber"))
        else listOf(badge("subscriber/0", "Sub 4 months"), badge("subscriber/3", "3 months"))
    }

    @Test fun channelBadgesOverrideGlobalOnes() = runBlocking {
        repo.loadGlobal()
        repo.loadChannel("123")
        val map = repo.map.value
        assertEquals("Sub 4 months", map["subscriber/0"]?.title)
        assertEquals("Moderator", map["moderator/1"]?.title)
    }

    @Test fun sourceChannelBadgesLoadOnDemand() = runBlocking {
        repo.loadGlobal()
        repo.loadChannel("123")
        assertNull(repo.sourceMap("999"))
        repo.loadSource("999")
        assertEquals("3 months", repo.sourceMap("999")!!["subscriber/3"]?.title)
        assertEquals("Moderator", repo.sourceMap("999")!!["moderator/1"]?.title)
    }

    @Test fun resolveKeepsOrderAndSkipsUnknown() = runBlocking {
        repo.loadGlobal()
        val titles = repo.map.value.resolve(listOf("subscriber/0", "nope/1", "moderator/1")).map { it.title }
        assertEquals(listOf("Subscriber", "Moderator"), titles)
    }

    @Test fun failedFetchLeavesNoBadgesAndCanRetry() = runBlocking {
        var fail = true
        val flaky = BadgeRepository { if (fail) error("offline") else listOf(badge("vip/1", "VIP")) }
        flaky.loadGlobal()
        assertNull(flaky.map.value["vip/1"])
        fail = false
        flaky.loadGlobal()
        assertEquals("VIP", flaky.map.value["vip/1"]?.title)
    }
}
