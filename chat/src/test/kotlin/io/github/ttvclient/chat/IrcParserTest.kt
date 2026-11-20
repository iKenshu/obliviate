package io.github.ttvclient.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IrcParserTest {

    @Test fun parsesPrivmsgWithTags() {
        val line = "@badge-info=subscriber/8;badges=subscriber/6,premium/1;color=#1E90FF;display-name=Foo\\sBar;" +
            "emotes=25:0-4;id=abc-123;room-id=92038375;tmi-sent-ts=1700000000000;user-id=42 " +
            ":foo!foo@foo.tmi.twitch.tv PRIVMSG #caedrel :Kappa hello world"
        val irc = IrcMessage.parse(line)!!
        assertEquals("PRIVMSG", irc.command)
        assertEquals("foo", irc.nick)
        assertEquals("Foo Bar", irc.tags["display-name"])

        val msg = ChatMessage.fromIrc(irc)!!
        assertEquals("abc-123", msg.id)
        assertEquals("caedrel", msg.channel)
        assertEquals("92038375", msg.roomId)
        assertEquals("Kappa hello world", msg.text)
        assertEquals(listOf(TwitchEmoteRange("25", 0, 5)), msg.twitchEmotes)
        assertEquals(listOf(Badge("subscriber", "6"), Badge("premium", "1")), msg.badges)
        assertEquals("#1E90FF", msg.color)
    }

    @Test fun sharedChatMessageCarriesItsSourceChannel() {
        val line = "@badges=subscriber/1;source-badges=moderator/1;source-room-id=555;room-id=111;user-id=42 " +
            ":foo!foo@foo.tmi.twitch.tv PRIVMSG #host :hi"
        val msg = ChatMessage.fromIrc(IrcMessage.parse(line)!!)!!
        assertEquals("555", msg.sourceRoomId)
        assertEquals(listOf(Badge("moderator", "1")), msg.sourceBadges)
        assertEquals(listOf(Badge("subscriber", "1")), msg.badges)
    }

    @Test fun ownRoomMessageInSharedChatHasNoSource() {
        val line = "@source-badges=moderator/1;source-room-id=111;room-id=111 :foo!foo@foo.tmi.twitch.tv PRIVMSG #host :hi"
        val msg = ChatMessage.fromIrc(IrcMessage.parse(line)!!)!!
        assertNull(msg.sourceRoomId)
        assertTrue(msg.sourceBadges.isEmpty())
    }

    @Test fun parsesPingAndRoomstate() {
        assertEquals("tmi.twitch.tv", IrcMessage.parse("PING :tmi.twitch.tv")!!.trailing)
        val rs = IrcMessage.parse("@emote-only=0;room-id=12345;slow=0 :tmi.twitch.tv ROOMSTATE #chan")!!
        assertEquals("ROOMSTATE", rs.command)
        assertEquals("12345", rs.tags["room-id"])
        assertEquals(listOf("#chan"), rs.params)
    }

    @Test fun emptyTagValuesAndEscapes() {
        val irc = IrcMessage.parse("@a=;b=x\\:y\\\\z;c :p CMD")!!
        assertEquals("", irc.tags["a"])
        assertEquals("x;y\\z", irc.tags["b"])
        assertEquals("", irc.tags["c"])
        assertTrue(irc.params.isEmpty())
    }

    @Test fun emotePositionsAreCodePointsNotUtf16() {
        // "😀 Kappa": the emoji is 2 UTF-16 chars but 1 code point; Twitch says 2-6.
        val text = "😀 Kappa"
        val ranges = ChatMessage.parseEmotes("25:2-6", text)
        assertEquals(1, ranges.size)
        assertEquals("Kappa", text.substring(ranges[0].start, ranges[0].endExclusive))
    }

    @Test fun actionMessages() {
        val irc = IrcMessage.parse(":foo!foo@foo PRIVMSG #c :\u0001ACTION waves Kappa\u0001")!!
        val msg = ChatMessage.fromIrc(irc)!!
        assertTrue(msg.isAction)
        assertEquals("waves Kappa", msg.text)
    }

    @Test fun badInputDoesNotCrash() {
        assertNull(IrcMessage.parse(""))
        assertNull(IrcMessage.parse("@onlytags"))
        assertNotNull(IrcMessage.parse("CMD"))
        assertEquals(emptyList<TwitchEmoteRange>(), ChatMessage.parseEmotes("25:0-99", "short"))
        assertEquals(emptyList<TwitchEmoteRange>(), ChatMessage.parseEmotes("garbage", "short"))
    }
}
