package io.github.ttvclient.app

import androidx.compose.runtime.Immutable
import io.github.ttvclient.chat.ChatHighlight
import io.github.ttvclient.chat.ChatMessage
import java.text.NumberFormat
import java.util.Locale

/** How a highlighted chat line looks: a short system label above the text and an accent color (ARGB). */
@Immutable
data class UiHighlight(val label: String, val accent: Int, val detail: String? = null)

/** Spanish labels and accent colors for [ChatHighlight]s. */
internal object ChatHighlights {
    private const val PURPLE = 0xFF9147FF.toInt() // subs, gifts, Prime: Twitch's own purple
    private const val ORANGE = 0xFFFF8A3D.toInt()
    private const val TEAL = 0xFF3EC9A7.toInt() // first message
    private const val BLUE = 0xFF4D8DFF.toInt()
    private const val GREEN = 0xFF3ECF8E.toInt()
    private const val GREY = 0xFF9A9CA6.toInt()

    private val spanish = Locale("es")

    /** The per-recipient `subgift` lines that follow a mystery gift; they are folded into its line. */
    fun isGroupedGift(m: ChatMessage): Boolean = (m.highlight as? ChatHighlight.Gift)?.communityGiftId != null

    /** Who received a mystery gift so far: the first few names, then how many more, and the progress. */
    fun recipientsDetail(recipients: List<String>, total: Int): String {
        if (recipients.isEmpty()) return ""
        val shown = recipients.take(MAX_NAMES).joinToString(", ")
        val more = recipients.size - MAX_NAMES
        return buildString {
            append("Para: ").append(shown)
            if (more > 0) append(" y $more más")
            if (recipients.size < total) append(" (${recipients.size}/$total)")
        }
    }

    private const val MAX_NAMES = 10

    fun describe(m: ChatMessage): UiHighlight? {
        val name = if (m.login == ChatHighlight.ANONYMOUS_LOGIN) "Un anónimo" else m.displayName
        return when (val h = m.highlight) {
            null -> null
            is ChatHighlight.Sub -> UiHighlight(
                buildString {
                    append(name)
                    append(if (h.isPrime) " se suscribió con Prime" else " se suscribió" + tier(h.plan, " · "))
                    if (h.months > 1) append(" · ${h.months} meses")
                },
                PURPLE,
            )
            is ChatHighlight.Gift -> UiHighlight(
                "$name regaló una suscripción${tier(h.plan, " de ")} a ${h.recipient}" +
                    if (h.months > 1) " (${h.months} meses)" else "",
                PURPLE,
            )
            is ChatHighlight.MysteryGift -> UiHighlight(
                (if (h.count == 1) "$name regaló una suscripción a la comunidad"
                else "$name regaló ${h.count} suscripciones a la comunidad") +
                    if (h.senderTotal > h.count) " · ${NumberFormat.getIntegerInstance(spanish).format(h.senderTotal)} en total" else "",
                PURPLE,
            )
            is ChatHighlight.Upgrade -> UiHighlight(
                when {
                    h.fromPrime -> "$name pasó de Prime a una suscripción de pago"
                    h.fromGifter != null -> "$name continúa la suscripción que le regaló ${h.fromGifter}"
                    else -> "$name continúa la suscripción que le regalaron"
                },
                PURPLE,
            )
            is ChatHighlight.Raid -> UiHighlight(
                "$name llega en raid con ${NumberFormat.getIntegerInstance(spanish).format(h.viewers)} espectadores",
                ORANGE,
            )
            is ChatHighlight.Announcement -> UiHighlight(
                "Anuncio",
                when (h.color.uppercase()) {
                    "BLUE" -> BLUE
                    "GREEN" -> GREEN
                    "ORANGE" -> ORANGE
                    else -> PURPLE
                },
            )
            ChatHighlight.FirstMessage -> UiHighlight("Primer mensaje", TEAL)
            // Twitch's English text is better than nothing for events we don't model.
            is ChatHighlight.Other -> m.systemText?.let { UiHighlight(it, GREY) }
        }
    }

    private fun tier(plan: String, prefix: String): String = when (plan) {
        "1000" -> "${prefix}nivel 1"
        "2000" -> "${prefix}nivel 2"
        "3000" -> "${prefix}nivel 3"
        else -> ""
    }
}
