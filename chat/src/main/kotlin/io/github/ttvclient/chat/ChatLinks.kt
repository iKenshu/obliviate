package io.github.ttvclient.chat

/** A link found in chat text. [url] always has a scheme; [start]/[endExclusive] cover the raw text. */
data class LinkRange(val url: String, val start: Int, val endExclusive: Int)

/** What a link preview shows. Any field but [url] and [host] may be missing. */
data class LinkMeta(val url: String, val host: String, val title: String? = null, val imageUrl: String? = null)

object ChatLinks {

    // Scheme links, `www.` links, and bare `domain.tld/...` for a few TLDs chat actually uses.
    // Bare domains need a path or a known TLD so "lol.xd" or "v1.2" don't turn blue.
    private val LINK = Regex(
        """(?:https?://|www\.)[^\s<>"]+""" +
            """|\b(?:[a-z0-9-]+\.)+(?:com|tv|gg|io|net|org|be|ly|co|me|app|dev|gl|link|xyz)(?![a-z0-9.-]*[a-z0-9])(?:/[^\s<>"]*)?""",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING = ".,;:!?)]}'\"".toSet()

    fun find(text: String): List<LinkRange> = LINK.findAll(text).mapNotNull { m ->
        var end = m.range.last + 1
        // Sentence punctuation after a link isn't part of it; keep `)` if the link opened one.
        while (end > m.range.first && text[end - 1] in TRAILING) {
            if (text[end - 1] == ')' && text.substring(m.range.first, end).count { it == '(' } >
                text.substring(m.range.first, end - 1).count { it == ')' }
            ) break
            end--
        }
        val raw = text.substring(m.range.first, end)
        // Skip emails and things glued to a word before them ("foo@bar.com", "x.com" inside "abc.x.com" is fine).
        if (m.range.first > 0 && text[m.range.first - 1] == '@') return@mapNotNull null
        if (raw.length < 4) return@mapNotNull null
        val url = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw else "https://$raw"
        LinkRange(url, m.range.first, end)
    }.toList()

    fun host(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfter('@').substringBefore(':').removePrefix("www.").lowercase()

    private val IMAGE_EXT = Regex("""\.(png|jpe?g|gif|webp)(?:[?#].*)?$""", RegexOption.IGNORE_CASE)

    fun isDirectImage(url: String): Boolean =
        IMAGE_EXT.containsMatchIn(url.substringBefore('?').substringBefore('#')) ||
            host(url) == "i.gyazo.com"

    /** `gyazo.com/<32 hex>` page links; their image comes from Gyazo's oEmbed endpoint. */
    fun isGyazoPage(url: String): Boolean =
        host(url) == "gyazo.com" && Regex("""^/[0-9a-f]{32}/?$""").matches(path(url))

    private fun path(url: String): String =
        "/" + url.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')

    /**
     * Pulls the title and preview image out of an HTML head: Open Graph first, then Twitter cards,
     * then `<title>`. Relative image URLs are resolved against [url].
     */
    fun parseHtml(url: String, html: String): LinkMeta {
        val metas = META.findAll(html).map { tag ->
            val attrs = ATTR.findAll(tag.value).associate { it.groupValues[1].lowercase() to decode(it.groupValues[3]) }
            (attrs["property"] ?: attrs["name"])?.lowercase() to attrs["content"]
        }.filter { it.first != null && !it.second.isNullOrBlank() }.toList()
        fun meta(vararg keys: String) = keys.firstNotNullOfOrNull { k -> metas.firstOrNull { it.first == k }?.second }
        val title = meta("og:title", "twitter:title")
            ?: TITLE.find(html)?.groupValues?.get(1)?.let(::decode)
        val image = meta("og:image", "og:image:url", "og:image:secure_url", "twitter:image", "twitter:image:src")
        return LinkMeta(
            url = url,
            host = host(url),
            title = title?.replace(Regex("""\s+"""), " ")?.trim()?.takeIf { it.isNotEmpty() }?.take(200),
            imageUrl = image?.let { resolve(url, it.trim()) }?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
        )
    }

    private val META = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val ATTR = Regex("""([a-zA-Z:-]+)\s*=\s*(["'])(.*?)\2""", RegexOption.DOT_MATCHES_ALL)
    private val TITLE = Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    private fun resolve(base: String, ref: String): String = when {
        ref.startsWith("http://") || ref.startsWith("https://") -> ref
        ref.startsWith("//") -> "https:$ref"
        ref.startsWith("/") -> base.substringBefore("://") + "://" + base.substringAfter("://").substringBefore('/') + ref
        else -> base.substringBeforeLast('/') + "/" + ref
    }

    private fun decode(s: String): String = s
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace(Regex("""&#(\d+);""")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
}
