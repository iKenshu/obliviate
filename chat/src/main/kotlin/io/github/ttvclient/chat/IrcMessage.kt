package io.github.ttvclient.chat

/**
 * One raw IRC line with IRCv3 tags, e.g.
 * `@badge-info=;color=#FF0000 :nick!nick@nick.tmi.twitch.tv PRIVMSG #chan :hello`
 */
data class IrcMessage(
    val tags: Map<String, String>,
    val prefix: String?,
    val command: String,
    val params: List<String>,
) {
    val trailing: String? get() = params.lastOrNull()

    /** Nick from `nick!user@host`. */
    val nick: String? get() = prefix?.substringBefore('!')?.takeIf { it.isNotEmpty() }

    companion object {
        fun parse(rawLine: String): IrcMessage? {
            val line = rawLine.trimEnd('\r', '\n')
            if (line.isEmpty()) return null
            var i = 0

            var tags = emptyMap<String, String>()
            if (line[i] == '@') {
                val end = line.indexOf(' ', i)
                if (end < 0) return null
                tags = parseTags(line, i + 1, end)
                i = skipSpaces(line, end)
            }

            var prefix: String? = null
            if (i < line.length && line[i] == ':') {
                val end = line.indexOf(' ', i)
                if (end < 0) return null
                prefix = line.substring(i + 1, end)
                i = skipSpaces(line, end)
            }

            val cmdEnd = line.indexOf(' ', i).let { if (it < 0) line.length else it }
            val command = line.substring(i, cmdEnd)
            if (command.isEmpty()) return null
            i = skipSpaces(line, cmdEnd)

            val params = ArrayList<String>(3)
            while (i < line.length) {
                if (line[i] == ':') {
                    params += line.substring(i + 1)
                    break
                }
                val end = line.indexOf(' ', i).let { if (it < 0) line.length else it }
                params += line.substring(i, end)
                i = skipSpaces(line, end)
            }
            return IrcMessage(tags, prefix, command, params)
        }

        private fun skipSpaces(s: String, from: Int): Int {
            var i = from
            while (i < s.length && s[i] == ' ') i++
            return i
        }

        private fun parseTags(s: String, start: Int, end: Int): Map<String, String> {
            val out = HashMap<String, String>(24)
            var i = start
            while (i < end) {
                val semi = s.indexOf(';', i).let { if (it < 0 || it > end) end else it }
                val eq = s.indexOf('=', i)
                if (eq in i until semi) {
                    out[s.substring(i, eq)] = unescapeTagValue(s, eq + 1, semi)
                } else {
                    out[s.substring(i, semi)] = ""
                }
                i = semi + 1
            }
            return out
        }

        /** IRCv3 tag escaping: `\:` → `;`, `\s` → space, `\\` → `\`, `\r`, `\n`. */
        private fun unescapeTagValue(s: String, start: Int, end: Int): String {
            if (s.indexOf('\\', start).let { it < 0 || it >= end }) return s.substring(start, end)
            val sb = StringBuilder(end - start)
            var i = start
            while (i < end) {
                val c = s[i]
                if (c == '\\' && i + 1 < end) {
                    when (s[i + 1]) {
                        ':' -> sb.append(';')
                        's' -> sb.append(' ')
                        '\\' -> sb.append('\\')
                        'r' -> sb.append('\r')
                        'n' -> sb.append('\n')
                        else -> sb.append(s[i + 1])
                    }
                    i += 2
                } else {
                    if (c != '\\') sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }
    }
}
