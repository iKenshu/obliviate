package io.github.ttvclient.emotes.providers

import io.github.ttvclient.emotes.Emote
import io.github.ttvclient.emotes.EmoteChange
import io.github.ttvclient.emotes.EmoteProvider
import io.github.ttvclient.emotes.EmoteRepository
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveEventParsersTest {
    private fun dispatch(body: String) = """{"op":0,"d":{"type":"emote_set.update","body":{"id":"SET",$body}}}"""

    @Test fun `7tv pushed emote is an add`() {
        val msg = dispatch(
            """"pushed":[{"key":"emotes","index":3,"value":{"id":"E1","name":"Pog","flags":0,"data":{"flags":0,"animated":true,"host":{"url":"//cdn.7tv.app/emote/E1","files":[{"name":"1x.webp","static_name":"1x_static.webp","width":32,"height":32,"format":"WEBP"}]}}}}]""",
        )
        val changes = parseSevenTvDispatch(msg, "SET")
        assertEquals(1, changes.size)
        val add = changes[0] as SevenTvChange.Add
        assertEquals("Pog", add.emote.name)
        assertNotNull(add.emote.data)
    }

    @Test fun `7tv pulled is a remove and rename is remove plus add`() {
        val msg = dispatch(
            """"pulled":[{"key":"emotes","old_value":{"id":"E2","name":"Old"}}],""" +
                """"updated":[{"key":"emotes","old_value":{"id":"E3","name":"A"},"value":{"id":"E3","name":"B"}}]""",
        )
        val changes = parseSevenTvDispatch(msg, "SET")
        assertEquals(listOf("E2", "E3"), changes.filterIsInstance<SevenTvChange.Remove>().map { it.id })
        assertEquals("B", (changes.last() as SevenTvChange.Add).emote.name)
    }

    @Test fun `7tv ignores other sets other keys and other ops`() {
        val msg = dispatch(""""pushed":[{"key":"emotes","value":{"id":"E1","name":"X"}}]""")
        assertTrue(parseSevenTvDispatch(msg, "OTHER").isEmpty())
        assertTrue(parseSevenTvDispatch(dispatch(""""pushed":[{"key":"name","value":{"id":"E1","name":"X"}}]"""), "SET").isEmpty())
        assertTrue(parseSevenTvDispatch("""{"op":2,"d":{}}""", "SET").isEmpty())
        assertTrue(parseSevenTvDispatch("not json", "SET").isEmpty())
    }

    @Test fun `7tv hello is recognised`() {
        assertTrue(isSevenTvHello("""{"d":{"heartbeat_interval":47982},"op":1,"t":1}"""))
        assertTrue(!isSevenTvHello("""{"d":{"count":0},"op":2}"""))
    }

    @Test fun `bttv create and delete for the right channel`() {
        val bttv = BttvClient(OkHttpClient())
        val create = """{"name":"emote_create","data":{"channel":"twitch:42","emote":{"id":"B1","code":"KEKW","imageType":"gif"}}}"""
        val added = parseBttvEvent(create, "twitch:42", bttv) as EmoteChange.Added
        assertEquals("KEKW", added.emote.code)
        assertTrue(added.emote.animated)
        assertNull(parseBttvEvent(create, "twitch:99", bttv))
        val delete = """{"name":"emote_delete","data":{"channel":"twitch:42","emoteId":"B1"}}"""
        assertEquals(EmoteChange.Removed(EmoteProvider.BTTV, "B1"), parseBttvEvent(delete, "twitch:42", bttv))
    }

    @Test fun `repository applies live changes with 7tv over bttv priority`() {
        val repo = EmoteRepository(OkHttpClient())
        fun emote(p: EmoteProvider, id: String) = Emote("Same", id, p, io.github.ttvclient.emotes.EmoteScope.CHANNEL, listOf("u"), null, false, false, 28, 28)
        repo.apply(EmoteChange.Added(emote(EmoteProvider.BTTV, "b")))
        assertEquals(EmoteProvider.BTTV, repo.map.value["Same"]?.provider)
        repo.apply(EmoteChange.Added(emote(EmoteProvider.SEVENTV, "s")))
        assertEquals(EmoteProvider.SEVENTV, repo.map.value["Same"]?.provider)
        repo.apply(EmoteChange.Removed(EmoteProvider.SEVENTV, "s"))
        assertEquals(EmoteProvider.BTTV, repo.map.value["Same"]?.provider)
    }
}
