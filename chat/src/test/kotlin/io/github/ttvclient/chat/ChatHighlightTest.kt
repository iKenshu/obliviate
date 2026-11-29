package io.github.ttvclient.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHighlightTest {
    private fun parse(line: String) = ChatMessage.fromIrc(IrcMessage.parse(line)!!)!!

    private val common = "badge-info=;badges=;color=#8A2BE2;emotes=;flags=;mod=0;room-id=1234;subscriber=1;tmi-sent-ts=1700000000000;user-id=42"

    @Test fun primeSubWithMessage() {
        val m = parse(
            "@$common;display-name=Foo;id=n1;login=foo;msg-id=sub;msg-param-cumulative-months=1;" +
                "msg-param-sub-plan=Prime;msg-param-sub-plan-name=Channel\\sSubscription;" +
                "system-msg=Foo\\ssubscribed\\swith\\sPrime. :tmi.twitch.tv USERNOTICE #chan :hola a todos",
        )
        assertEquals("foo", m.login)
        assertEquals("Foo", m.displayName)
        assertEquals("hola a todos", m.text)
        assertEquals("Foo subscribed with Prime.", m.systemText)
        val h = m.highlight as ChatHighlight.Sub
        assertTrue(h.isPrime)
        assertEquals(1, h.months)
    }

    @Test fun resubWithEmoteInUserText() {
        val m = parse(
            "@badge-info=subscriber/14;badges=subscriber/12;color=;display-name=Bar;emotes=25:0-4;id=n2;login=bar;" +
                "mod=0;msg-id=resub;msg-param-cumulative-months=14;msg-param-streak-months=3;msg-param-sub-plan=1000;" +
                "room-id=1;system-msg=Bar\\ssubscribed\\sat\\sTier\\s1.\\sThey've\\ssubscribed\\sfor\\s14\\smonths!;" +
                "tmi-sent-ts=1;user-id=7 :tmi.twitch.tv USERNOTICE #chan :Kappa 14 meses",
        )
        assertEquals(ChatHighlight.Sub("1000", 14, resub = true), m.highlight)
        assertEquals(listOf(TwitchEmoteRange("25", 0, 5)), m.twitchEmotes)
    }

    @Test fun subGiftWithoutUserText() {
        val m = parse(
            "@$common;display-name=Gifter;id=n3;login=gifter;msg-id=subgift;msg-param-gift-months=1;" +
                "msg-param-months=3;msg-param-recipient-display-name=Lucky;msg-param-recipient-id=9;" +
                "msg-param-recipient-user-name=lucky;msg-param-sub-plan=1000;" +
                "system-msg=Gifter\\sgifted\\sa\\sTier\\s1\\ssub\\sto\\sLucky! :tmi.twitch.tv USERNOTICE #chan",
        )
        assertEquals("", m.text)
        assertEquals(ChatHighlight.Gift("Lucky", "1000", 1, communityGiftId = null), m.highlight)
    }

    @Test fun anonymousMysteryGiftAndItsGroupedGifts() {
        val mystery = parse(
            "@$common;display-name=AnAnonymousGifter;id=n4;login=ananonymousgifter;msg-id=submysterygift;" +
                "msg-param-mass-gift-count=20;msg-param-origin-id=abc;msg-param-sub-plan=1000;" +
                "system-msg=An\\sanonymous\\suser\\sis\\sgifting\\s20\\sTier\\s1\\sSubs! :tmi.twitch.tv USERNOTICE #chan",
        )
        assertEquals(ChatHighlight.MysteryGift(20, "1000", groupId = "abc"), mystery.highlight)
        assertEquals(ChatHighlight.ANONYMOUS_LOGIN, mystery.login)

        val part = parse(
            "@$common;display-name=AnAnonymousGifter;id=n5;login=ananonymousgifter;msg-id=subgift;" +
                "msg-param-community-gift-id=123456;msg-param-recipient-display-name=Someone;" +
                "msg-param-sub-plan=1000 :tmi.twitch.tv USERNOTICE #chan",
        )
        assertEquals("123456", (part.highlight as ChatHighlight.Gift).communityGiftId)
    }

    @Test fun mysteryGiftKeepsTheSendersChannelTotal() {
        val m = parse(
            "@$common;display-name=Gifter;id=n8;login=gifter;msg-id=submysterygift;msg-param-mass-gift-count=5;" +
                "msg-param-origin-id=xyz;msg-param-sender-count=135;msg-param-sub-plan=1000 :tmi.twitch.tv USERNOTICE #chan",
        )
        assertEquals(ChatHighlight.MysteryGift(5, "1000", groupId = "xyz", senderTotal = 135), m.highlight)
    }

    @Test fun raidAnnouncementAndUnknown() {
        val raid = parse(
            "@$common;display-name=Raider;id=n6;login=raider;msg-id=raid;msg-param-displayName=Raider;" +
                "msg-param-viewerCount=1234 :tmi.twitch.tv USERNOTICE #chan",
        )
        assertEquals(ChatHighlight.Raid(1234), raid.highlight)

        val ann = parse(
            "@$common;display-name=Mod;id=n7;login=mod;msg-id=announcement;msg-param-color=BLUE " +
                ":tmi.twitch.tv USERNOTICE #chan :Sorteo a las 9",
        )
        assertEquals(ChatHighlight.Announcement("BLUE"), ann.highlight)
        assertEquals("Sorteo a las 9", ann.text)

        val other = parse(
            "@$common;display-name=X;id=n8;login=x;msg-id=viewermilestone;" +
                "system-msg=X\\swatched\\s10\\sconsecutive\\sstreams :tmi.twitch.tv USERNOTICE #chan",
        )
        assertEquals(ChatHighlight.Other("viewermilestone"), other.highlight)
        assertEquals("X watched 10 consecutive streams", other.systemText)
    }

    @Test fun firstMessageAndOrdinaryPrivmsg() {
        val first = parse(
            "@$common;display-name=Newbie;first-msg=1;id=m1;returning-chatter=0 " +
                ":newbie!newbie@newbie.tmi.twitch.tv PRIVMSG #chan :hola!",
        )
        assertEquals(ChatHighlight.FirstMessage, first.highlight)
        assertNull(first.systemText)

        val plain = parse(
            "@$common;display-name=Reg;first-msg=0;id=m2 :reg!reg@reg.tmi.twitch.tv PRIVMSG #chan :hey",
        )
        assertNull(plain.highlight)
        assertEquals("reg", plain.login)
    }

    @Test fun sharedChatNoticesAndMilestonesAreModeled() {
        fun highlight(tags: String) =
            ChatMessage.fromIrc(IrcMessage.parse("@$tags :tmi.twitch.tv USERNOTICE #chan")!!)!!.highlight
        assertEquals(
            ChatHighlight.Sub("Prime", 1, resub = false),
            highlight("msg-id=sharedchatnotice;source-msg-id=sub;msg-param-sub-plan=Prime"),
        )
        assertEquals(
            ChatHighlight.WatchStreak(10),
            highlight("msg-id=viewermilestone;msg-param-category=watch-streak;msg-param-value=10"),
        )
        assertEquals(ChatHighlight.BitsBadge(1000), highlight("msg-id=bitsbadgetier;msg-param-threshold=1000"))
    }
}
