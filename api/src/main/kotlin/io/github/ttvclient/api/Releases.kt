package io.github.ttvclient.api

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

class Release(val tag: String, val apkUrl: String)

class ReleaseClient(
    private val http: OkHttpClient,
    private val repo: String,
    private val base: String = "https://api.github.com",
) {
    /** Null when there is no release with an APK yet, or the repository is private (GitHub answers 404). */
    suspend fun latest(): Release? {
        val res = http.send(Request.Builder().url("$base/repos/$repo/releases/latest").header("Accept", "application/vnd.github+json").build())
        if (res.code == 404) return null
        if (res.code !in 200..299) throw IOException("GitHub ${res.code}")
        val body = parseObject(res.body)
        val apk = body.objects("assets").firstOrNull { it.str("name")?.endsWith(".apk") == true } ?: return null
        return Release(body.req("tag_name"), apk.req("browser_download_url"))
    }
}

fun isNewer(latest: String, current: String): Boolean {
    fun releaseNumbers(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = releaseNumbers(latest)
    val b = releaseNumbers(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
        if (d != 0) return d > 0
    }
    return false
}
