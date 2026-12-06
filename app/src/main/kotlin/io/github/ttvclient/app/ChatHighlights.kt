package io.github.ttvclient.app

import androidx.compose.runtime.Immutable
import io.github.ttvclient.chat.ChatHighlight
import io.github.ttvclient.chat.ChatMessage
import java.text.NumberFormat
import java.util.Locale

@Immutable
data class UiHighlight(val label: String, val accent: Int)

internal object ChatHighlights {
    private const val PURPLE = 0xFF9147FF.toInt()
    private const val ORANGE = 0xFFFF8A3D.toInt()
    private const val TEAL = 0xFF3EC9A7.toInt()
    private const val BLUE = 0xFF4D8DFF.toInt()
    private const val GREEN = 0xFF3ECF8E.toInt()
    private const val GREY = 0xFF9A9CA6.toInt()

    private fun number(n: Number): String = NumberFormat.getIntegerInstance(AppText.locale).format(n)

    fun describe(m: ChatMessage): UiHighlight? {
        val name = if (m.login == ChatHighlight.ANONYMOUS_LOGIN) t(R.string.hl_anonymous) else m.displayName
        return when (val h = m.highlight) {
            null -> null
            is ChatHighlight.Sub -> UiHighlight(
                buildString {
                    if (h.isPrime) append(t(R.string.hl_sub_prime, name))
                    else {
                        append(t(R.string.hl_sub, name))
                        tier(h.plan)?.let { append(" · ").append(t(R.string.hl_tier, it)) }
                    }
                    if (h.months > 1) append(" · ").append(tp(R.plurals.months_count, h.months))
                },
                PURPLE,
            )
            is ChatHighlight.Gift -> UiHighlight(
                (tier(h.plan)?.let { t(R.string.hl_gift_tier, name, h.recipient, it) } ?: t(R.string.hl_gift, name, h.recipient)) +
                    if (h.months > 1) " (${tp(R.plurals.months_count, h.months)})" else "",
                PURPLE,
            )
            is ChatHighlight.MysteryGift -> UiHighlight(
                (if (h.count == 1) t(R.string.hl_mystery_one, name) else t(R.string.hl_mystery_many, name, h.count)) +
                    if (h.senderTotal > h.count) " · " + t(R.string.hl_gift_total, number(h.senderTotal)) else "",
                PURPLE,
            )
            is ChatHighlight.Upgrade -> UiHighlight(
                when {
                    h.fromPrime -> t(R.string.hl_upgrade_prime, name)
                    h.fromGifter != null -> t(R.string.hl_upgrade_gifter, name, h.fromGifter.orEmpty())
                    else -> t(R.string.hl_upgrade_gift, name)
                },
                PURPLE,
            )
            is ChatHighlight.Raid -> UiHighlight(
                t(R.string.hl_raid, name, number(h.viewers)),
                ORANGE,
            )
            is ChatHighlight.Announcement -> UiHighlight(
                t(R.string.hl_announcement),
                when (h.color.uppercase()) {
                    "BLUE" -> BLUE
                    "GREEN" -> GREEN
                    "ORANGE" -> ORANGE
                    else -> PURPLE
                },
            )
            ChatHighlight.FirstMessage -> UiHighlight(t(R.string.hl_first_message), TEAL)
            is ChatHighlight.WatchStreak -> UiHighlight(
                t(R.string.hl_watch_streak, name, h.streams),
                TEAL,
            )
            is ChatHighlight.BitsBadge -> UiHighlight(
                t(R.string.hl_bits, name, number(h.bits)),
                PURPLE,
            )
            is ChatHighlight.Other -> m.systemText?.let { UiHighlight(it, GREY) }
        }
    }

    private fun tier(plan: String): Int? = when (plan) {
        "1000" -> 1
        "2000" -> 2
        "3000" -> 3
        else -> null
    }
}
