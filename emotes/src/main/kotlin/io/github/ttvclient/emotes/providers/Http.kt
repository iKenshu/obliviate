package io.github.ttvclient.emotes.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

internal val EmoteJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

class HttpStatusException(val code: Int, url: String) : IOException("HTTP $code for $url")

/** GET [url] and return the body, or null on 404 (channel has no emotes on that provider). */
internal suspend fun OkHttpClient.getStringOrNull(url: String): String? = withContext(Dispatchers.IO) {
    newCall(Request.Builder().url(url).build()).execute().use { resp ->
        when {
            resp.code == 404 -> null
            !resp.isSuccessful -> throw HttpStatusException(resp.code, url)
            else -> resp.body?.string()
        }
    }
}
