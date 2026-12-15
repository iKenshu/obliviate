package io.github.ttvclient.stream

data class Variant(
    /** Twitch's rendition name ("1080p60", "720p30", "audio_only"). */
    val name: String,
    val bandwidth: Long,
    val width: Int?,
    val height: Int?,
    val frameRate: Float?,
    val codecs: String?,
    val url: String,
) {
    val isAudioOnly: Boolean get() = height == null
}

object MasterPlaylist {
    private const val AUDIO_ONLY = "audio_only"

    /**
     * [text] with only the audio-only rendition, so the player fetches no video at all.
     * Unchanged when the playlist has none.
     */
    fun audioOnly(text: String): String {
        if (parse(text).none { it.isAudioOnly }) return text
        val lines = text.lines()
        val out = ArrayList<String>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            when {
                line.startsWith("#EXT-X-MEDIA:") -> if ("GROUP-ID=\"$AUDIO_ONLY\"" in line) out += lines[i]
                line.startsWith("#EXT-X-STREAM-INF:") -> {
                    if ("VIDEO=\"$AUDIO_ONLY\"" in line) { out += lines[i]; lines.getOrNull(i + 1)?.let { out += it } }
                    i++ // its URL
                }
                else -> out += lines[i]
            }
            i++
        }
        return out.joinToString("\n")
    }

    private val attr = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")

    private fun attrs(line: String): Map<String, String> =
        attr.findAll(line.substringAfter(':')).associate { it.groupValues[1] to it.groupValues[2].trim('"') }

    /**
     * Pairs each `#EXT-X-STREAM-INF` with its URL and with the `NAME` of the `#EXT-X-MEDIA` whose
     * `GROUP-ID` it references (Twitch puts the human-readable rendition name there).
     */
    fun parse(text: String): List<Variant> {
        val names = HashMap<String, String>()
        val out = ArrayList<Variant>()
        var pending: Map<String, String>? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-MEDIA:") -> attrs(line).let { a ->
                    val group = a["GROUP-ID"]; val name = a["NAME"]
                    if (group != null && name != null) names[group] = name
                }
                line.startsWith("#EXT-X-STREAM-INF:") -> pending = attrs(line)
                line.isNotEmpty() && !line.startsWith("#") && pending != null -> {
                    val a = pending!!
                    val res = a["RESOLUTION"]?.split('x')?.mapNotNull { it.toIntOrNull() }
                    val group = a["VIDEO"]
                    out += Variant(
                        name = group?.let { names[it] ?: it } ?: "unknown",
                        bandwidth = a["BANDWIDTH"]?.toLongOrNull() ?: 0,
                        width = res?.getOrNull(0),
                        height = res?.getOrNull(1),
                        frameRate = a["FRAME-RATE"]?.toFloatOrNull(),
                        codecs = a["CODECS"],
                        url = line,
                    )
                    pending = null
                }
            }
        }
        return out
    }
}
