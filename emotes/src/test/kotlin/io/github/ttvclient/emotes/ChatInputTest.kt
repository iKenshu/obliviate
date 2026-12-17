package io.github.ttvclient.emotes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatInputTest {
    private fun e(code: String) = Emote(code, "id-$code", EmoteProvider.SEVENTV, EmoteScope.CHANNEL, listOf("u"), null, false, false, 32, 32)

    private val pog = e("POG")
    private val pogU = e("PogU")
    private val poggers = e("POGGERS")
    private val catPog = e("catPog")
    private val kek = e("KEKW")
    private val all = listOf(catPog, poggers, kek, pogU, pog)
    private val none = EmoteUse(emptyList(), emptyMap())

    @Test fun exactWordBecomesTheEmoteOtherWordsStayText() {
        val d = VoiceDraft.of("eso fue pog", all, none)
        assertEquals("eso fue POG", d.message)
        assertEquals(listOf(null, null, pog), d.words.map { it.emote })
    }

    @Test fun candidatesStartWithTheWordFirstThenContainIt() {
        val alts = VoiceDraft.of("pog", all, none).words[0].alts
        assertEquals(listOf(pog, pogU, poggers, catPog), alts)
    }

    @Test fun useOrderBeatsLengthAmongCandidates() {
        val use = EmoteUse(recent = listOf("POGGERS"), chat = mapOf("PogU" to 5))
        assertEquals(listOf(poggers, pogU, pog, catPog), VoiceDraft.of("pog", all, use).words[0].alts)
    }

    @Test fun partialMatchKeepsTextUntilChosen() {
        var d = VoiceDraft.of("hola kek", all, none)
        assertEquals("hola kek", d.message)
        d = d.press(Pad.LEFT).press(Pad.UP)   // focus "kek", open its list
        assertEquals(0, d.alt)
        d = d.press(Pad.OK)
        assertEquals("hola KEKW", d.message)
        assertNull(d.alt)
    }

    @Test fun keepAsTextUndoesAPick() {
        var d = VoiceDraft.of("pog", all, none).press(Pad.LEFT).press(Pad.UP)
        assertEquals(0, d.alt)
        d = d.press(Pad.DOWN)                 // fewer than a page: jumps to "keep as text"
        assertEquals(4, d.alt)
        d = d.press(Pad.OK)
        assertEquals("pog", d.message)
    }

    @Test fun shortWordsNeverAutoPick() {
        val d = VoiceDraft.of("ok", listOf(e("OK")), none)
        assertEquals("ok", d.message)
        assertEquals(1, d.words[0].alts.size)
    }

    @Test fun listPagesBySixThenKeepAsText() {
        val many = (1..8).map { e("pog$it") }
        var d = VoiceDraft.of("pog", many, none).press(Pad.LEFT).press(Pad.UP)
        assertEquals(0, d.alt)
        d = d.press(Pad.DOWN); assertEquals(6, d.alt)   // second page
        d = d.press(Pad.DOWN); assertEquals(8, d.alt)   // keep as text
        d = d.press(Pad.UP); assertEquals(6, d.alt)     // back to the last page's start
        d = d.press(Pad.UP); assertEquals(0, d.alt)
        assertEquals(0, d.press(Pad.LEFT).alt)
    }

    @Test fun backClosesTheListThenLetsTheCallerCancel() {
        val open = VoiceDraft.of("pog", all, none).press(Pad.LEFT).press(Pad.UP)
        val closed = open.back()!!
        assertNull(closed.alt)
        assertNull(closed.back())
    }

    @Test fun focusStartsOnSendAndStaysInRange() {
        val d = VoiceDraft.of("a b", all, none)
        assertEquals(true, d.onSend)
        assertEquals(2, d.press(Pad.RIGHT).focus)
        assertEquals(0, d.press(Pad.LEFT).press(Pad.LEFT).press(Pad.LEFT).focus)
    }

    @Test fun crossRepeatsAnArrowToPage() {
        val top = (1..6).map { e("e$it") }
        var c = QuickCross(top)
        assertNull(c.chosen)
        c = c.press(Pad.UP)
        assertEquals("e1", c.chosen?.code)
        c = c.press(Pad.RIGHT)
        assertEquals("e2", c.chosen?.code)
        c = c.press(Pad.RIGHT)                // second page: e5 e6 _ _
        assertEquals("e6", c.chosen?.code)
        c = c.press(Pad.DOWN)                 // empty slot on this page
        assertNull(c.chosen)
        c = c.press(Pad.DOWN)                 // wraps to page one
        assertEquals("e3", c.chosen?.code)
    }

    @Test fun mostUsedCountsChatEmotes() {
        val counts = EmoteUse.countIn(listOf(listOf(Segment.EmoteSegment(kek), Segment.Text(" "), Segment.EmoteSegment(kek)), listOf(Segment.EmoteSegment(pog))))
        assertEquals(listOf(kek, pog), EmoteUse(emptyList(), counts).top(listOf(pog, kek, catPog), 2))
    }
}
