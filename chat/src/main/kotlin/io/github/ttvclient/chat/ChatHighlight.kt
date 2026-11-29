package io.github.ttvclient.chat

/**
 * Why a chat line stands out: a USERNOTICE event (subs, gifts, raids, announcements) or a
 * viewer's first message in the channel. Wording is left to the UI; [ChatMessage.systemText]
 * keeps Twitch's own English text for events not modeled here.
 */
sealed interface ChatHighlight {
    /** `sub` / `resub`. [plan] is `Prime`, `1000`, `2000` or `3000`; [months] is cumulative. */
    data class Sub(val plan: String, val months: Int, val resub: Boolean) : ChatHighlight {
        val isPrime: Boolean get() = plan.equals("Prime", ignoreCase = true)
    }

    /**
     * `subgift` to one viewer. [communityGiftId] is set when it belongs to a `submysterygift`;
     * Twitch then sends one of these per recipient right after the mystery gift line.
     */
    data class Gift(val recipient: String, val plan: String, val months: Int, val communityGiftId: String?) : ChatHighlight

    /**
     * `submysterygift`: [count] subs gifted to random viewers. [groupId] ties it to the [Gift] lines
     * that follow (their `communityGiftId`); [senderTotal] is how many subs the gifter has given in
     * this channel in all, or 0 when Twitch didn't say.
     */
    data class MysteryGift(val count: Int, val plan: String, val groupId: String? = null, val senderTotal: Int = 0) : ChatHighlight

    /** `giftpaidupgrade` / `anongiftpaidupgrade` / `primepaidupgrade`: a gifted or Prime sub turned paid. */
    data class Upgrade(val fromGifter: String?, val fromPrime: Boolean) : ChatHighlight

    data class Raid(val viewers: Int) : ChatHighlight

    /** Mod/broadcaster `/announce`. [color] is `PRIMARY`, `BLUE`, `GREEN`, `ORANGE` or `PURPLE`. */
    data class Announcement(val color: String) : ChatHighlight

    /** PRIVMSG with `first-msg=1`: the sender's first message in this channel. */
    data object FirstMessage : ChatHighlight

    /** `viewermilestone` watch streak: [streams] watched in a row. */
    data class WatchStreak(val streams: Int) : ChatHighlight

    /** `bitsbadgetier`: the viewer unlocked the badge for [bits] cheered. */
    data class BitsBadge(val bits: Int) : ChatHighlight

    /** Any other USERNOTICE (`msg-id` kept); the UI shows [ChatMessage.systemText]. */
    data class Other(val msgId: String) : ChatHighlight

    companion object {
        const val ANONYMOUS_LOGIN = "ananonymousgifter"

        internal fun fromUserNotice(tags: Map<String, String>): ChatHighlight {
            fun p(name: String) = tags["msg-param-$name"].orEmpty()
            fun int(name: String) = p(name).toIntOrNull() ?: 0
            // Shared Chat wraps another room's event; the real kind is in `source-msg-id`.
            val kind = tags["msg-id"].takeUnless { it == "sharedchatnotice" } ?: tags["source-msg-id"]
            return when (val id = kind.orEmpty()) {
                "sub", "resub" -> Sub(p("sub-plan"), int("cumulative-months").coerceAtLeast(1), resub = id == "resub")
                "subgift", "anonsubgift" -> Gift(
                    recipient = p("recipient-display-name").ifEmpty { p("recipient-user-name") },
                    plan = p("sub-plan"),
                    months = int("gift-months").coerceAtLeast(1),
                    communityGiftId = p("community-gift-id").ifEmpty { null },
                )
                "submysterygift", "anonsubmysterygift" -> MysteryGift(
                    count = int("mass-gift-count").coerceAtLeast(1),
                    plan = p("sub-plan"),
                    groupId = p("origin-id").ifEmpty { p("community-gift-id") }.ifEmpty { null },
                    senderTotal = int("sender-count"),
                )
                "giftpaidupgrade" -> Upgrade(p("sender-name").ifEmpty { p("sender-login") }.ifEmpty { null }, fromPrime = false)
                "anongiftpaidupgrade" -> Upgrade(null, fromPrime = false)
                "primepaidupgrade" -> Upgrade(null, fromPrime = true)
                "raid" -> Raid(int("viewerCount"))
                "announcement" -> Announcement(p("color").ifEmpty { "PRIMARY" })
                "viewermilestone" ->
                    if (p("category") == "watch-streak" && int("value") > 0) WatchStreak(int("value")) else Other(id)
                "bitsbadgetier" -> if (int("threshold") > 0) BitsBadge(int("threshold")) else Other(id)
                else -> Other(id)
            }
        }
    }
}
