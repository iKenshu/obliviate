package io.github.ttvclient.app.image

import android.util.Log
import android.util.LruCache
import io.github.ttvclient.chat.ChatLinks
import io.github.ttvclient.chat.LinkMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Resolves chat links into a [LinkMeta] for a small preview card. Results (including failures)
 * are cached so a link spammed in chat is fetched once. Only the first [MAX_HTML_BYTES] of a
 * page are read: Open Graph tags live in the head.
 */
class LinkPreviews(http: OkHttpClient) {
    private val client = http.newBuilder()
        .callTimeout(6, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
    private val cache = LruCache<String, LinkMeta>(200)
    private val locks = LruCache<String, Mutex>(64)

    fun cached(url: String): LinkMeta? = cache.get(url)

    suspend fun resolve(url: String): LinkMeta {
        cache.get(url)?.let { return it }
        val lock = synchronized(locks) { locks.get(url) ?: Mutex().also { locks.put(url, it) } }
        return lock.withLock {
            cache.get(url) ?: withContext(Dispatchers.IO) {
                runCatching { fetch(url) }
                    .onFailure { Log.d(TAG, "$url failed: $it") }
                    .getOrNull() ?: LinkMeta(url, ChatLinks.host(url))
            }.also {
                Log.d(TAG, "$url -> title=${it.title != null} image=${it.imageUrl != null}")
                cache.put(url, it)
            }
        }
    }

    private fun fetch(url: String): LinkMeta {
        val host = ChatLinks.host(url)
        if (ChatLinks.isDirectImage(url)) return LinkMeta(url, host, imageUrl = url)
        if (ChatLinks.isGyazoPage(url)) {
            val oembed = "https://api.gyazo.com/api/oembed".toHttpUrl().newBuilder().addQueryParameter("url", url).build()
            val body = get(oembed.toString(), "application/json")?.second
            val image = body?.let { runCatching { JSONObject(it).optString("url") }.getOrNull() }
            return LinkMeta(url, host, imageUrl = image?.takeIf { it.startsWith("https://") })
        }
        val (type, body) = get(url, "text/html,application/xhtml+xml") ?: return LinkMeta(url, host)
        return when {
            type.startsWith("image/") -> LinkMeta(url, host, imageUrl = url)
            body != null -> ChatLinks.parseHtml(url, body)
            else -> LinkMeta(url, host)
        }
    }

    /** Returns content type and, for text, up to [MAX_HTML_BYTES] of the body. */
    private fun get(url: String, accept: String): Pair<String, String?>? {
        val req = Request.Builder().url(url)
            .header("Accept", accept)
            // Many sites only serve Open Graph tags to crawlers or browsers.
            .header("User-Agent", "Mozilla/5.0 (compatible; TtvClient link preview)")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val type = resp.header("Content-Type").orEmpty().lowercase()
            if (!type.startsWith("text/") && !type.contains("json") && !type.contains("html")) return type to null
            val source = resp.body?.source() ?: return type to null
            source.request(MAX_HTML_BYTES)
            val bytes = source.buffer.let { buf -> buf.readByteArray(minOf(buf.size, MAX_HTML_BYTES)) }
            return type to String(bytes, Charsets.UTF_8)
        }
    }

    private companion object {
        const val MAX_HTML_BYTES = 128L * 1024
        const val TAG = "LinkPreview"
    }
}
