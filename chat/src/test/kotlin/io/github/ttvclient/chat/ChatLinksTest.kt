package io.github.ttvclient.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLinksTest {

    @Test fun parsesGifTagWithQueryString() {
        val text = "[Y A Y Yes GIF by Djemilah Birnie]"
        val url = "https://media4.giphy.com/media/joSNxeswxuc74Juo8X/giphy.gif" +
            "?cid=095d7a5dzizsiwgabonagkmigggv8v1spfai91ac3x0dsiy0&ep=v1_gifs_trending&rid=giphy.gif&ct=g"
        val gifs = ChatMessage.parseGifs("0-33|joSNxeswxuc74Juo8X|$url", text)
        assertEquals(listOf(ChatGif("joSNxeswxuc74Juo8X", url, 0, 34)), gifs)
    }

    @Test fun parsesSeveralGifsAndCommasInUrl() {
        val text = "hi [A GIF] [B GIF]"
        val gifs = ChatMessage.parseGifs(
            "3-9|a1|https://media.giphy.com/a.gif?x=1,2,11-17|b2|https://media.giphy.com/b.gif",
            text,
        )
        assertEquals(2, gifs.size)
        assertEquals("https://media.giphy.com/a.gif?x=1,2", gifs[0].url)
        assertEquals("[A GIF]", text.substring(gifs[0].start, gifs[0].endExclusive))
        assertEquals("[B GIF]", text.substring(gifs[1].start, gifs[1].endExclusive))
    }

    @Test fun gifFromIrcLine() {
        val line = "@display-name=foo;gifs=0-6|abc|https://media.giphy.com/media/abc/giphy.gif;id=1 " +
            ":foo!foo@foo.tmi.twitch.tv PRIVMSG #chan :[A GIF]"
        val msg = ChatMessage.fromIrc(IrcMessage.parse(line)!!)!!
        assertEquals(listOf(ChatGif("abc", "https://media.giphy.com/media/abc/giphy.gif", 0, 7)), msg.gifs)
    }

    @Test fun findsLinks() {
        val found = ChatLinks.find("look https://gyazo.com/abc, and www.twitch.tv/foo. also clips.twitch.tv/Bar ok")
        assertEquals(
            listOf("https://gyazo.com/abc", "https://www.twitch.tv/foo", "https://clips.twitch.tv/Bar"),
            found.map { it.url },
        )
    }

    @Test fun ignoresNonLinks() {
        assertTrue(ChatLinks.find("lol.xd v1.2.3 KEKW foo.comedy mail@x.com").isEmpty())
    }

    @Test fun keepsBalancedParen() {
        val found = ChatLinks.find("(see https://en.wikipedia.org/wiki/Foo_(bar))")
        assertEquals("https://en.wikipedia.org/wiki/Foo_(bar)", found.single().url)
    }

    @Test fun classifiesImageLinks() {
        assertTrue(ChatLinks.isDirectImage("https://i.imgur.com/x.PNG?1"))
        assertTrue(ChatLinks.isDirectImage("https://i.gyazo.com/abc"))
        assertFalse(ChatLinks.isDirectImage("https://youtube.com/watch?v=x.png"))
        assertTrue(ChatLinks.isGyazoPage("https://gyazo.com/0123456789abcdef0123456789abcdef"))
        assertFalse(ChatLinks.isGyazoPage("https://gyazo.com/captures"))
    }

    @Test fun parsesOpenGraph() {
        val html = """<html><head><title>Fallback</title>
            <meta content="Some &amp; Title" property="og:title">
            <meta property='og:image' content='/img/thumb.jpg'/></head>"""
        val meta = ChatLinks.parseHtml("https://www.example.com/page", html)
        assertEquals("example.com", meta.host)
        assertEquals("Some & Title", meta.title)
        assertEquals("https://www.example.com/img/thumb.jpg", meta.imageUrl)
    }

    @Test fun fallsBackToTitleTag() {
        val meta = ChatLinks.parseHtml("https://x.org", "<head><title>\n  Hello  world </title></head>")
        assertEquals("Hello world", meta.title)
        assertNull(meta.imageUrl)
    }
}
