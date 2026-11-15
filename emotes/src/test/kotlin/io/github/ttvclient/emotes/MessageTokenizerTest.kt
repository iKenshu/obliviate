package io.github.ttvclient.emotes

import io.github.ttvclient.chat.TwitchEmoteRange
import io.github.ttvclient.emotes.Segment.EmoteSegment
import io.github.ttvclient.emotes.Segment.Text
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageTokenizerTest {
    private fun e(code: String, p: EmoteProvider = EmoteProvider.SEVENTV, zw: Boolean = false, scope: EmoteScope = EmoteScope.GLOBAL) =
        Emote(code, "id-$code", p, scope, listOf("u"), null, false, zw, 32, 32)

    private val pepeD = e("pepeD")
    private val rain = e("RainTime", zw = true)
    private val snow = e("SoSnowy", EmoteProvider.BTTV, zw = true)
    private val map = EmoteMap(global = EmoteMap.merge(listOf(pepeD, rain, snow)))

    @Test fun plainText() {
        assertEquals(listOf(Text("hello world")), MessageTokenizer.tokenize("hello world", emptyList(), map))
    }

    @Test fun emoteBetweenText() {
        assertEquals(
            listOf(Text("hi "), EmoteSegment(pepeD), Text(" there")),
            MessageTokenizer.tokenize("hi pepeD there", emptyList(), map),
        )
    }

    @Test fun zeroWidthStacksOnPreviousEmote() {
        assertEquals(
            listOf(EmoteSegment(pepeD, listOf(rain, snow)), Text(" ok")),
            MessageTokenizer.tokenize("pepeD RainTime  SoSnowy ok", emptyList(), map),
        )
    }

    @Test fun zeroWidthWithoutBaseRendersAlone() {
        assertEquals(
            listOf(Text("lol "), EmoteSegment(rain)),
            MessageTokenizer.tokenize("lol RainTime", emptyList(), map),
        )
    }

    @Test fun twitchEmotesTakePrecedenceAndAcceptOverlays() {
        val segs = MessageTokenizer.tokenize("Kappa RainTime pepeD", listOf(TwitchEmoteRange("25", 0, 5)), map)
        val first = segs[0] as EmoteSegment
        assertEquals(EmoteProvider.TWITCH, first.emote.provider)
        assertEquals("Kappa", first.emote.code)
        assertEquals(listOf(rain), first.overlays)
        assertEquals(listOf(Text(" "), EmoteSegment(pepeD)), segs.drop(1))
    }

    @Test fun channelBeatsGlobalAndSevenTvBeatsBttv() {
        val bttvPog = e("Pog", EmoteProvider.BTTV)
        val stvPog = e("Pog", EmoteProvider.SEVENTV)
        val chanPog = e("Pog", EmoteProvider.FFZ, scope = EmoteScope.CHANNEL)
        val m = EmoteMap(global = EmoteMap.merge(listOf(bttvPog), listOf(stvPog)))
        assertEquals(EmoteProvider.SEVENTV, m["Pog"]!!.provider)
        val withChannel = EmoteMap(global = m.global, channel = EmoteMap.merge(listOf(chanPog)))
        assertEquals(EmoteProvider.FFZ, withChannel["Pog"]!!.provider)
    }

    @Test fun lookupIsCaseSensitive() {
        assertEquals(listOf(Text("peped")), MessageTokenizer.tokenize("peped", emptyList(), map))
    }
}
