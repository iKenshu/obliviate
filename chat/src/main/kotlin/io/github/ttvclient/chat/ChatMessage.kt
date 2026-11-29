package io.github.ttvclient.chat

/** A native Twitch emote occurrence. [start]/[endExclusive] are UTF-16 indices into [ChatMessage.text]. */
data class TwitchEmoteRange(val id: String, val start: Int, val endExclusive: Int)

data class Badge(val setId: String, val version: String)

/**
 * A GIPHY GIF from the PRIVMSG `gifs` tag. [start]/[endExclusive] are UTF-16 indices of the
 * placeholder text Twitch puts in the message (e.g. `[Yes GIF by Foo]`). Twitch requires [url]
 * to be used exactly as given.
 */
data class ChatGif(val id: String, val url: String, val start: Int, val endExclusive: Int)

data class ChatMessage(
    val id: String,
    val channel: String,
    val roomId: String?,
    val userId: String?,
    val login: String,
    val displayName: String,
    /** `#RRGGBB` or null when the user never picked a color. */
    val color: String?,
    val text: String,
    val isAction: Boolean,
    val badges: List<Badge>,
    val twitchEmotes: List<TwitchEmoteRange>,
    val timestampMs: Long,
    val gifs: List<ChatGif> = emptyList(),
    /** Set for USERNOTICE events and first messages; null for ordinary chat. */
    val highlight: ChatHighlight? = null,
    /** Twitch's English `system-msg` for USERNOTICE events ("Foo subscribed with Prime."). */
    val systemText: String? = null,
    /**
     * Shared Chat: id of the channel this message was sent from, when it isn't the room it arrived in.
     * Null for ordinary chat and for the room's own messages.
     */
    val sourceRoomId: String? = null,
    /** Shared Chat: the sender's badges in [sourceRoomId]; [badges] are those of the receiving room. */
    val sourceBadges: List<Badge> = emptyList(),
    /** True while the room is in a Shared Chat session, for its own messages too. */
    val inSharedChat: Boolean = false,
) {
    companion object {
        private const val ACTION_PREFIX = "\u0001ACTION "

        /**
         * Builds a [ChatMessage] from a PRIVMSG or USERNOTICE. Returns null for other commands.
         * A USERNOTICE without a user message (most gifts, raids) gets empty [text].
         */
        fun fromIrc(msg: IrcMessage): ChatMessage? {
            val notice = msg.command == "USERNOTICE"
            if (notice) {
                if (msg.params.isEmpty()) return null
            } else if (msg.command != "PRIVMSG" || msg.params.size < 2) {
                return null
            }
            var text = msg.params.getOrNull(1).orEmpty()
            val isAction = text.startsWith(ACTION_PREFIX)
            // Twitch emote positions are relative to the text *without* the ACTION wrapper.
            if (isAction) text = text.removePrefix(ACTION_PREFIX).removeSuffix("\u0001")
            val tags = msg.tags
            val sourceRoom = tags["source-room-id"]?.takeIf { it.isNotEmpty() && it != tags["room-id"] }
            // USERNOTICE comes from tmi.twitch.tv; the user is in the `login` tag.
            val login = (if (notice) tags["login"] else msg.nick ?: tags["login"]).orEmpty()
            return ChatMessage(
                id = tags["id"] ?: "${login}-${tags["tmi-sent-ts"]}",
                channel = msg.params[0].removePrefix("#"),
                roomId = tags["room-id"],
                userId = tags["user-id"],
                login = login,
                displayName = tags["display-name"]?.takeIf { it.isNotEmpty() } ?: login,
                color = tags["color"]?.takeIf { it.isNotEmpty() },
                text = text,
                isAction = isAction,
                badges = parseBadges(tags["badges"]),
                twitchEmotes = parseEmotes(tags["emotes"], text),
                timestampMs = tags["tmi-sent-ts"]?.toLongOrNull() ?: System.currentTimeMillis(),
                gifs = parseGifs(tags["gifs"], text),
                highlight = when {
                    notice -> ChatHighlight.fromUserNotice(tags)
                    tags["first-msg"] == "1" -> ChatHighlight.FirstMessage
                    else -> null
                },
                systemText = if (notice) tags["system-msg"]?.takeIf { it.isNotBlank() } else null,
                sourceRoomId = sourceRoom,
                sourceBadges = if (sourceRoom != null) parseBadges(tags["source-badges"]) else emptyList(),
                inSharedChat = !tags["source-room-id"].isNullOrEmpty(),
            )
        }

        internal fun parseBadges(raw: String?): List<Badge> {
            if (raw.isNullOrEmpty()) return emptyList()
            return raw.split(',').mapNotNull {
                val slash = it.indexOf('/')
                if (slash <= 0) null else Badge(it.substring(0, slash), it.substring(slash + 1))
            }
        }

        /**
         * Parses `emotes=25:0-4,12-16/1902:6-10`. Twitch gives positions in Unicode code points
         * (inclusive end); we convert to UTF-16 indices so emoji before an emote don't shift it.
         */
        internal fun parseEmotes(raw: String?, text: String): List<TwitchEmoteRange> {
            if (raw.isNullOrEmpty()) return emptyList()
            val cpToUtf16 = codePointOffsets(text)
            val cpCount = cpToUtf16.size - 1
            val out = ArrayList<TwitchEmoteRange>()
            for (group in raw.split('/')) {
                val colon = group.indexOf(':')
                if (colon <= 0) continue
                val id = group.substring(0, colon)
                for (range in group.substring(colon + 1).split(',')) {
                    val dash = range.indexOf('-')
                    if (dash <= 0) continue
                    val s = range.substring(0, dash).toIntOrNull() ?: continue
                    val e = range.substring(dash + 1).toIntOrNull() ?: continue
                    if (s < 0 || e < s || e >= cpCount) continue
                    out += TwitchEmoteRange(id, cpToUtf16[s], cpToUtf16[e + 1])
                }
            }
            out.sortBy { it.start }
            return out
        }

        // `<start>-<end>|<gifID>|<gifURL>`, comma-separated. URLs may hold commas, so each entry
        // runs until the next `,<digits>-<digits>|` or the end.
        private val GIF_ENTRY = Regex("""(\d+)-(\d+)\|([^|]+)\|(https://\S+?)(?=,\d+-\d+\||$)""")

        /** Parses the `gifs` tag. Positions are code points with an inclusive end, like `emotes`. */
        internal fun parseGifs(raw: String?, text: String): List<ChatGif> {
            if (raw.isNullOrEmpty()) return emptyList()
            val cpToUtf16 = codePointOffsets(text)
            val cpCount = cpToUtf16.size - 1
            return GIF_ENTRY.findAll(raw).mapNotNull { m ->
                val (s, e, id, url) = m.destructured
                val start = s.toIntOrNull() ?: return@mapNotNull null
                val end = e.toIntOrNull() ?: return@mapNotNull null
                if (start < 0 || end < start || end >= cpCount) {
                    ChatGif(id, url, 0, 0)
                } else {
                    ChatGif(id, url, cpToUtf16[start], cpToUtf16[end + 1])
                }
            }.toList()
        }

        private fun codePointOffsets(text: String): IntArray {
            val n = text.codePointCount(0, text.length)
            val out = IntArray(n + 1)
            var idx = 0
            for (cp in 0 until n) {
                out[cp] = idx
                idx = text.offsetByCodePoints(idx, 1)
            }
            out[n] = text.length
            return out
        }
    }
}
