package io.github.ttvclient.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

internal val json = Json { ignoreUnknownKeys = true }

internal class HttpResult(val code: Int, val body: String)

internal suspend fun OkHttpClient.send(req: Request): HttpResult = withContext(Dispatchers.IO) {
    newCall(req).execute().use { HttpResult(it.code, it.body?.string().orEmpty()) }
}

internal fun parseObject(body: String): JsonObject =
    runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse { throw IOException("not JSON: ${body.take(200)}") }

internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
internal fun JsonObject.req(key: String): String = str(key) ?: throw IOException("missing \"$key\"")
internal fun JsonObject.objects(key: String): List<JsonObject> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

/** Twitch error bodies look like {"status":400,"message":"authorization_pending"}. */
internal fun errorMessage(body: String): String? =
    runCatching { json.parseToJsonElement(body).jsonObject.str("message") }.getOrNull()
