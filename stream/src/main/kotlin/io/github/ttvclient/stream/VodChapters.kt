package io.github.ttvclient.stream

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A stretch of a VOD where the streamer was on one game/category. */
data class VodChapter(val title: String, val startMs: Long, val boxArtUrl: String? = null)

/** Chapters from a `video.moments(VIDEO_CHAPTER_MARKERS)` GQL reply, in time order; empty when the VOD has none. */
fun parseVodChapters(body: String): List<VodChapter> {
    val edges = ((Json.parseToJsonElement(body).jsonObject["data"] as? JsonObject)?.get("video") as? JsonObject)
        ?.let { (it["moments"] as? JsonObject)?.get("edges") as? JsonArray }
        ?: return emptyList()
    return edges.mapNotNull { e ->
        val n = (e as? JsonObject)?.get("node") as? JsonObject ?: return@mapNotNull null
        val start = n["positionMilliseconds"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
        val game = (n["details"] as? JsonObject)?.get("game") as? JsonObject
        val title = game?.get("displayName")?.jsonPrimitive?.contentOrNull ?: n["description"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        VodChapter(title, start, game?.get("boxArtURL")?.jsonPrimitive?.contentOrNull)
    }.sortedBy { it.startMs }
}
