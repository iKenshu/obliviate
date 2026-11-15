package io.github.ttvclient.emotes

import io.github.ttvclient.chat.TwitchEmoteRange

sealed interface Segment {
    data class Text(val text: String) : Segment

    /** [overlays] are zero-width emotes stacked on top of [emote], in order. */
    data class EmoteSegment(val emote: Emote, val overlays: List<Emote> = emptyList()) : Segment
}

/**
 * Splits a chat message into text and emote segments.
 *
 * - Native Twitch emotes come from the IRC `emotes` tag and take precedence.
 * - Other words are looked up in the [EmoteMap] (whole-word, case-sensitive).
 * - A zero-width emote that follows an emote (with only spaces between) becomes an overlay of
 *   that emote. Several can stack (`pepeD RainTime SoSnowy`). A zero-width emote with nothing
 *   to sit on is drawn as a normal emote.
 */
object MessageTokenizer {

    fun tokenize(text: String, twitchEmotes: List<TwitchEmoteRange>, map: EmoteMap): List<Segment> {
        val out = ArrayList<Segment>()
        val pendingText = StringBuilder()
        var pos = 0
        for (range in twitchEmotes) {
            if (range.start < pos || range.endExclusive > text.length) continue
            tokenizeWords(text, pos, range.start, map, out, pendingText)
            flushText(out, pendingText)
            out += Segment.EmoteSegment(Emote.twitch(range.id, text.substring(range.start, range.endExclusive)))
            pos = range.endExclusive
        }
        tokenizeWords(text, pos, text.length, map, out, pendingText)
        flushText(out, pendingText)
        return out
    }

    private fun tokenizeWords(
        text: String, from: Int, to: Int, map: EmoteMap,
        out: MutableList<Segment>, pendingText: StringBuilder,
    ) {
        var i = from
        while (i < to) {
            if (text[i] == ' ') {
                pendingText.append(' ')
                i++
                continue
            }
            var end = text.indexOf(' ', i)
            if (end < 0 || end > to) end = to
            val word = text.substring(i, end)
            val emote = map[word]
            if (emote == null) {
                pendingText.append(word)
            } else if (emote.zeroWidth && canOverlay(out, pendingText)) {
                pendingText.setLength(0) // drop the spaces between base and overlay
                val base = out.removeAt(out.lastIndex) as Segment.EmoteSegment
                out += base.copy(overlays = base.overlays + emote)
            } else {
                flushText(out, pendingText)
                out += Segment.EmoteSegment(emote)
            }
            i = end
        }
    }

    private fun canOverlay(out: List<Segment>, pendingText: CharSequence): Boolean =
        out.lastOrNull() is Segment.EmoteSegment && pendingText.isBlank()

    private fun flushText(out: MutableList<Segment>, pendingText: StringBuilder) {
        if (pendingText.isEmpty()) return
        out += Segment.Text(pendingText.toString())
        pendingText.setLength(0)
    }
}
