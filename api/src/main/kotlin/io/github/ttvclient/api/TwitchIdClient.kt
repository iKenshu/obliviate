package io.github.ttvclient.api

import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** What the TV shows: the user opens [verificationUri] elsewhere and types [userCode]. */
data class DeviceCode(
    val deviceCode: String,
    val userCode: String,
    /** Already carries the device code, so a QR of it skips typing the code. */
    val verificationUri: String,
    val expiresInSec: Int,
    val intervalSec: Int,
)

data class TokenPair(val accessToken: String, val refreshToken: String)

data class TokenInfo(val userId: String, val login: String, val expiresInSec: Int, val scopes: Set<String> = emptySet())

sealed interface DevicePoll {
    data class Authorized(val tokens: TokenPair) : DevicePoll
    /** The user hasn't approved yet. */
    data object Pending : DevicePoll
    /** Polling too fast: wait longer between polls. */
    data object SlowDown : DevicePoll
    /** Code expired or was denied; ask for a new one. */
    data class Failed(val reason: String) : DevicePoll
}

/** The refresh token is no longer valid (revoked, password changed, or unused for 30 days). */
class RefreshRejectedException(reason: String?) : IOException("refresh rejected: $reason")

/**
 * id.twitch.tv for a Public client: Device Code Grant, refresh, validate, revoke.
 * Public clients have no secret, which is what lets an app on a TV hold its own tokens.
 */
class TwitchIdClient(
    private val http: OkHttpClient,
    val clientId: String,
    private val baseUrl: String = "https://id.twitch.tv/oauth2",
) {

    suspend fun requestDeviceCode(scopes: List<String>): DeviceCode {
        val r = http.send(post("device", "client_id" to clientId, "scopes" to scopes.joinToString(" ")))
        if (r.code != 200) throw IOException("device code HTTP ${r.code}: ${errorMessage(r.body) ?: r.body.take(200)}")
        val o = parseObject(r.body)
        return DeviceCode(
            deviceCode = o.req("device_code"),
            userCode = o.req("user_code"),
            verificationUri = o.req("verification_uri"),
            expiresInSec = o.int("expires_in") ?: 1800,
            intervalSec = o.int("interval") ?: 5,
        )
    }

    suspend fun pollDeviceToken(deviceCode: String, scopes: List<String>): DevicePoll {
        val r = http.send(
            post(
                "token",
                "client_id" to clientId,
                "scopes" to scopes.joinToString(" "),
                "device_code" to deviceCode,
                "grant_type" to DEVICE_GRANT,
            ),
        )
        return when (r.code) {
            200 -> DevicePoll.Authorized(parseTokens(r.body))
            400, 401 -> when (val m = errorMessage(r.body)) {
                "authorization_pending" -> DevicePoll.Pending
                "slow_down" -> DevicePoll.SlowDown
                else -> DevicePoll.Failed(m ?: "HTTP ${r.code}")
            }
            else -> throw IOException("token HTTP ${r.code}")
        }
    }

    /** Public-client refresh tokens are single use: always store the new pair. */
    suspend fun refresh(refreshToken: String): TokenPair {
        val r = http.send(
            post("token", "client_id" to clientId, "grant_type" to "refresh_token", "refresh_token" to refreshToken),
        )
        return when (r.code) {
            200 -> parseTokens(r.body)
            400, 401 -> throw RefreshRejectedException(errorMessage(r.body))
            else -> throw IOException("refresh HTTP ${r.code}")
        }
    }

    /** Null when the token is invalid or expired. */
    suspend fun validate(accessToken: String): TokenInfo? {
        val r = http.send(
            Request.Builder().url("$baseUrl/validate").header("Authorization", "OAuth $accessToken").build(),
        )
        return when (r.code) {
            200 -> parseObject(r.body).let {
                val scopes = (it["scopes"] as? kotlinx.serialization.json.JsonArray)
                    ?.mapNotNull { s -> (s as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }?.toSet().orEmpty()
                TokenInfo(it.req("user_id"), it.req("login"), it.int("expires_in") ?: 0, scopes)
            }
            401 -> null
            else -> throw IOException("validate HTTP ${r.code}")
        }
    }

    suspend fun revoke(accessToken: String) {
        http.send(post("revoke", "client_id" to clientId, "token" to accessToken))
    }

    private fun parseTokens(body: String): TokenPair =
        parseObject(body).let { TokenPair(it.req("access_token"), it.req("refresh_token")) }

    private fun post(path: String, vararg fields: Pair<String, String>): Request {
        val form = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        return Request.Builder().url("$baseUrl/$path").post(form).build()
    }

    companion object {
        const val DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
    }
}
