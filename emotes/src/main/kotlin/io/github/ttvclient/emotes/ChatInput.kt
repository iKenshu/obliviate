package io.github.ttvclient.emotes

/** The remote's keys, as the chat input sees them. */
enum class Pad { UP, DOWN, LEFT, RIGHT, OK }

/**
 * "Most used" for a channel with hundreds of emotes: what you sent this session (newest first),
 * then what the visible chat sends most. Ties keep the incoming order.
 */
class EmoteUse(recent: List<String>, private val chat: Map<String, Int>) {
    private val recentRank = recent.withIndex().associate { (i, c) -> c to i }

    val order: Comparator<Emote> = compareBy({ recentRank[it.code] ?: Int.MAX_VALUE }, { -(chat[it.code] ?: 0) })

    fun top(emotes: List<Emote>, n: Int): List<Emote> = emotes.sortedWith(order).take(n)

    companion object {
        fun countIn(messages: List<List<Segment>>): Map<String, Int> =
            messages.flatMap { it.filterIsInstance<Segment.EmoteSegment>() }.groupingBy { it.emote.code }.eachCount()
    }
}

/** A dictated word; [alts] are the emotes it could become, [pick] the one shown (null: plain text). */
data class DraftWord(val text: String, val alts: List<Emote> = emptyList(), val pick: Int? = null) {
    val emote: Emote? get() = pick?.let(alts::getOrNull)
}

/**
 * Dictation with emotes inline. A word that names an emote exactly turns into it; a word that
 * merely matches some keeps its text and offers them. [focus] is a word, or `words.size` for Send.
 * [alt] is the cursor in the focused word's open list; `alts.size` there means "keep as text".
 */
data class VoiceDraft(val words: List<DraftWord>, val focus: Int = words.size, val alt: Int? = null) {
    val onSend: Boolean get() = focus == words.size && alt == null
    val message: String get() = words.joinToString(" ") { it.emote?.code ?: it.text }
    val focused: DraftWord? get() = words.getOrNull(focus)

    /** Back closes an open list; null means Back has nothing left to close here. */
    fun back(): VoiceDraft? = if (alt != null) copy(alt = null) else null

    fun press(k: Pad): VoiceDraft {
        val w = focused
        if (alt != null && w != null) {
            val n = w.alts.size
            return when (k) {
                Pad.RIGHT -> copy(alt = minOf(n, alt + 1))
                Pad.LEFT -> copy(alt = maxOf(0, alt - 1))
                Pad.DOWN -> copy(alt = if (alt < n) minOf(n, (alt / PAGE + 1) * PAGE) else n)
                Pad.UP -> copy(alt = if (alt == n) (n - 1) / PAGE * PAGE else maxOf(0, alt - PAGE))
                Pad.OK -> copy(words = words.toMutableList().also { it[focus] = w.copy(pick = alt.takeIf { a -> a < n }) }, alt = null)
            }
        }
        return when (k) {
            Pad.RIGHT -> copy(focus = minOf(words.size, focus + 1))
            Pad.LEFT -> copy(focus = maxOf(0, focus - 1))
            Pad.UP -> if (w != null && w.alts.isNotEmpty()) copy(alt = w.pick ?: 0) else this
            Pad.DOWN, Pad.OK -> this
        }
    }

    companion object {
        const val PAGE = 6

        /** [emotes] in [use] order; candidates start with the word first, then contain it. */
        fun of(text: String, emotes: List<Emote>, use: EmoteUse): VoiceDraft = VoiceDraft(
            text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.map { word ->
                val q = word.trim { !it.isLetterOrDigit() }
                if (q.length < 2) return@map DraftWord(word)
                val (starts, rest) = emotes.filter { it.code.contains(q, ignoreCase = true) }
                    .partition { it.code.startsWith(q, ignoreCase = true) }
                val alts = starts.sortedWith(use.order.thenBy { it.code.length }) + rest.sortedWith(use.order.thenBy { it.code.length })
                // Dictation comes lowercase, so case is ignored; but not under 3 letters, or "ok"/"no" turn into emotes.
                val exact = alts.indexOfFirst { it.code == word }.takeIf { it >= 0 }
                    ?: alts.indexOfFirst { q.length >= 3 && it.code.equals(q, ignoreCase = true) }.takeIf { it >= 0 }
                DraftWord(word, alts, exact)
            },
        )
    }
}

/** The most used emotes on the four arrows; the same arrow again shows the next four. */
data class QuickCross(val top: List<Emote>, val page: Int = 0, val dir: Pad? = null) {
    val pages: Int get() = (top.size + 3) / 4
    /** Up, right, down, left. */
    val slots: List<Emote?> get() = List(4) { top.getOrNull(page * 4 + it) }
    val chosen: Emote? get() = dir?.let { slots[ARROWS.indexOf(it)] }

    fun press(k: Pad): QuickCross = when {
        k == Pad.OK -> this
        k == dir -> copy(page = (page + 1) % pages.coerceAtLeast(1)).let { if (it.chosen == null) it.copy(page = 0) else it }
        else -> copy(dir = k)
    }

    companion object {
        val ARROWS = listOf(Pad.UP, Pad.RIGHT, Pad.DOWN, Pad.LEFT)
        const val SIZE = 24
    }
}
