package io.github.ttvclient.app.player

import android.content.Context
import android.content.SharedPreferences
import io.github.ttvclient.api.Video
import io.github.ttvclient.app.channel.ChannelRef
import org.json.JSONObject

/** Where a VOD stopped, kept on this device only (Twitch exposes no public watch history). */
class VodProgress(context: Context) {
    data class Entry(val positionMs: Long, val durationMs: Long) {
        val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    }

    /** A VOD to pick up again: enough of the video and its channel to open it without another request. */
    data class Resume(val video: Video, val channel: ChannelRef, val entry: Entry)

    private val prefs = context.getSharedPreferences("vod_progress", Context.MODE_PRIVATE)

    fun get(videoId: String): Entry? = prefs.getString(videoId, null)?.let(::parse)?.let { Entry(it.getLong("p"), it.optLong("d")) }

    fun count(): Int = prefs.all.size

    fun clear() = prefs.edit().clear().apply()

    /** Unfinished VODs, the last one watched first. */
    fun recent(limit: Int = 12): List<Resume> = prefs.all.values.mapNotNull { (it as? String)?.let(::parse) }
        .filter { it.has("id") }
        .sortedByDescending { it.optLong("t") }
        .take(limit)
        .map {
            Resume(
                Video(
                    id = it.getString("id"), userId = it.getString("u"), title = it.optString("ti"), type = it.optString("ty"),
                    createdAt = it.optString("c"), durationSec = it.optInt("ds"), viewCount = it.optInt("v"), thumbnailTemplate = it.optString("th"),
                ),
                ChannelRef(it.getString("u"), it.getString("cl"), it.getString("cn"), it.optString("ca").ifEmpty { null }),
                Entry(it.getLong("p"), it.optLong("d")),
            )
        }

    /** Remembers [positionMs]; the start and the last stretch count as unwatched / finished and drop the entry. */
    fun save(video: Video, channel: ChannelRef, positionMs: Long, durationMs: Long) {
        val finished = durationMs > 0 && positionMs >= durationMs - FINISHED_MARGIN_MS
        prefs.edit().apply {
            if (finished || positionMs < MIN_MS) remove(video.id)
            else putString(
                video.id,
                JSONObject().put("id", video.id).put("p", positionMs).put("d", durationMs).put("t", System.currentTimeMillis())
                    .put("u", video.userId).put("ti", video.title).put("ty", video.type).put("c", video.createdAt)
                    .put("ds", video.durationSec).put("v", video.viewCount).put("th", video.thumbnailTemplate)
                    .put("cl", channel.login).put("cn", channel.displayName).put("ca", channel.profileImageUrl.orEmpty()).toString(),
            )
            prune(prefs)
        }.apply()
    }

    // Entries from the first version ("pos|dur|ts") still resume; they carry no metadata, so recent() skips them.
    private fun parse(raw: String): JSONObject? = runCatching {
        if (raw.startsWith("{")) JSONObject(raw)
        else raw.split('|').let { JSONObject().put("p", it[0].toLong()).put("d", it.getOrNull(1)?.toLongOrNull() ?: 0L).put("t", it.getOrNull(2)?.toLongOrNull() ?: 0L) }
    }.getOrNull()

    // Keep the newest MAX entries so a long-lived install doesn't grow without bound.
    private fun SharedPreferences.Editor.prune(p: SharedPreferences) {
        val stamped = p.all.mapNotNull { (k, v) -> (v as? String)?.let(::parse)?.let { k to it.optLong("t") } }
        if (stamped.size > MAX) stamped.sortedBy { it.second }.take(stamped.size - MAX).forEach { remove(it.first) }
    }

    private companion object {
        const val MIN_MS = 15_000L
        const val FINISHED_MARGIN_MS = 30_000L
        const val MAX = 300
    }
}
