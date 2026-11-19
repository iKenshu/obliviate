package io.github.ttvclient.emotes.providers

import io.github.ttvclient.emotes.EmoteChange
import io.github.ttvclient.emotes.EmoteProvider
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What a 7TV `emote_set.update` did to one emote of the set. */
internal sealed interface SevenTvChange {
    /** [emote] may lack its `data` (file list); the caller then fetches it by id. */
    data class Add(val emote: SevenTvClient.ActiveEmoteDto) : SevenTvChange
    data class Remove(val id: String) : SevenTvChange
}

/**
 * 7TV EventAPI v3 dispatch (`op` 0) of type `emote_set.update` for [setId]: emotes pushed (added),
 * pulled (removed) and updated (renamed, which is a remove plus an add). Anything else gives an empty list.
 */
internal fun parseSevenTvDispatch(text: String, setId: String): List<SevenTvChange> {
    val root = runCatching { EmoteJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return emptyList()
    if (root["op"]?.jsonPrimitive?.intOrNull != 0) return emptyList()
    val d = root["d"] as? JsonObject ?: return emptyList()
    if (d["type"]?.jsonPrimitive?.contentOrNull != "emote_set.update") return emptyList()
    val body = d["body"] as? JsonObject ?: return emptyList()
    if (body["id"]?.jsonPrimitive?.contentOrNull != setId) return emptyList()

    fun emotesKey(list: JsonElement?) = (list as? JsonArray).orEmpty()
        .mapNotNull { it as? JsonObject }
        .filter { it["key"]?.jsonPrimitive?.contentOrNull == "emotes" }
    fun active(e: JsonElement?) = (e as? JsonObject)?.let {
        runCatching { EmoteJson.decodeFromJsonElement(SevenTvClient.ActiveEmoteDto.serializer(), it) }.getOrNull()
    }

    val out = ArrayList<SevenTvChange>()
    for (p in emotesKey(body["pulled"])) active(p["old_value"])?.let { out += SevenTvChange.Remove(it.id) }
    for (u in emotesKey(body["updated"])) {
        active(u["old_value"])?.let { out += SevenTvChange.Remove(it.id) }
        active(u["value"])?.let { out += SevenTvChange.Add(it) }
    }
    for (p in emotesKey(body["pushed"])) active(p["value"])?.let { out += SevenTvChange.Add(it) }
    return out
}

/** BetterTTV socket message for [channelKey] (`twitch:<id>`): `emote_create`, `emote_update`, `emote_delete`. */
internal fun parseBttvEvent(text: String, channelKey: String, bttv: BttvClient): EmoteChange? {
    val root = runCatching { EmoteJson.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
    val data = root["data"] as? JsonObject ?: return null
    if (data["channel"]?.jsonPrimitive?.contentOrNull != channelKey) return null
    return when (root["name"]?.jsonPrimitive?.contentOrNull) {
        "emote_create", "emote_update" -> {
            val e = data["emote"] as? JsonObject ?: return null
            val id = e["id"]?.jsonPrimitive?.contentOrNull ?: return null
            val code = e["code"]?.jsonPrimitive?.contentOrNull ?: return null
            val animated = e["imageType"]?.jsonPrimitive?.contentOrNull == "gif" ||
                e["animated"]?.jsonPrimitive?.contentOrNull == "true"
            EmoteChange.Added(bttv.channelEmote(id, code, animated))
        }
        "emote_delete" -> data["emoteId"]?.jsonPrimitive?.contentOrNull?.let { EmoteChange.Removed(EmoteProvider.BTTV, it) }
        else -> null
    }
}

/** The server's first message on a 7TV EventAPI connection (`op` 1). */
internal fun isSevenTvHello(text: String): Boolean =
    runCatching { EmoteJson.parseToJsonElement(text).jsonObject["op"]?.jsonPrimitive?.intOrNull == 1 }.getOrDefault(false)
