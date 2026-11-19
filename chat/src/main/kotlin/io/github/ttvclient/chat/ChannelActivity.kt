package io.github.ttvclient.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.time.Instant

data class PollChoice(val title: String, val votes: Long)

/** A channel poll. [endsAtMs] is when voting closes (epoch ms), or null when unknown. */
data class Poll(
    val id: String,
    val title: String,
    val choices: List<PollChoice>,
    val endsAtMs: Long?,
    val finished: Boolean,
) {
    val totalVotes: Long get() = choices.sumOf { it.votes }
}

enum class PredictionStatus { ACTIVE, LOCKED, RESOLVED, CANCELED }

/** [color] is Twitch's "BLUE" or "PINK" (or others for 3+ outcomes). */
data class PredictionOutcome(val id: String, val title: String, val color: String, val points: Long, val users: Long)

data class Prediction(
    val id: String,
    val title: String,
    val outcomes: List<PredictionOutcome>,
    val status: PredictionStatus,
    /** When betting closes (epoch ms) while [status] is ACTIVE. */
    val locksAtMs: Long?,
    val winningOutcomeId: String?,
) {
    val totalPoints: Long get() = outcomes.sumOf { it.points }
}

/** What a channel is running right now: at most one poll and one prediction. */
data class ChannelActivity(val poll: Poll? = null, val prediction: Prediction? = null) {
    val isEmpty: Boolean get() = poll == null && prediction == null
}

sealed interface ActivityUpdate {
    data class PollUpdate(val poll: Poll, val archived: Boolean) : ActivityUpdate
    data class PredictionUpdate(val prediction: Prediction) : ActivityUpdate
}

/** Applies [u] to the current state. A poll that was archived, or a canceled prediction, disappears. */
fun ChannelActivity.apply(u: ActivityUpdate): ChannelActivity = when (u) {
    is ActivityUpdate.PollUpdate -> copy(poll = if (u.archived) null else u.poll)
    is ActivityUpdate.PredictionUpdate ->
        copy(prediction = if (u.prediction.status == PredictionStatus.CANCELED) null else u.prediction)
}

/**
 * Polls and predictions of a channel, readable by any viewer, from Twitch's public PubSub topics
 * `polls.<room>` and `predictions-channel-v1.<room>`. The socket reconnects by itself.
 */
class ChannelActivityFeed(
    private val http: OkHttpClient,
    private val pubsubUrl: String = PinnedMessages.PUBSUB_URL,
    private val reconnectMs: Long = 5_000L,
    private val pingMs: Long = 240_000L,
) {
    fun watch(roomId: String): Flow<ActivityUpdate> = channelFlow {
        while (true) {
            try {
                socket(roomId).collect { send(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            delay(reconnectMs)
        }
    }

    private fun socket(roomId: String): Flow<ActivityUpdate> = callbackFlow {
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(listenMessage(roomId))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (isReconnect(text)) { webSocket.close(1000, "reconnect"); return }
                parse(text)?.let { trySendBlocking(it) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(t)
            }
        }
        val ws = http.newWebSocket(Request.Builder().url(pubsubUrl).build(), listener)
        val pinger = launch {
            while (true) {
                delay(pingMs)
                ws.send("""{"type":"PING"}""")
            }
        }
        awaitClose { pinger.cancel(); ws.cancel() }
    }

    companion object {
        internal fun listenMessage(roomId: String): String = buildJsonObject {
            put("type", "LISTEN")
            put("nonce", "activity")
            putJsonObject("data") {
                putJsonArray("topics") {
                    add(JsonPrimitive("polls.$roomId"))
                    add(JsonPrimitive("predictions-channel-v1.$roomId"))
                }
            }
        }.toString()

        internal fun isReconnect(text: String): Boolean =
            runCatching { Json.parseToJsonElement(text).jsonObject["type"]?.jsonPrimitive?.contentOrNull == "RECONNECT" }
                .getOrDefault(false)

        /** A PubSub MESSAGE on a poll or prediction topic; null for anything else or anything malformed. */
        internal fun parse(text: String): ActivityUpdate? = runCatching {
            val root = Json.parseToJsonElement(text).jsonObject
            if (root.str("type") != "MESSAGE") return null
            val data = root["data"] as? JsonObject ?: return null
            val topic = data.str("topic") ?: return null
            val inner = Json.parseToJsonElement(data.str("message") ?: return null).jsonObject
            when {
                topic.startsWith("polls.") -> parsePoll(inner)
                topic.startsWith("predictions-channel-v1.") -> parsePrediction(inner)
                else -> null
            }
        }.getOrNull()

        private fun parsePoll(msg: JsonObject): ActivityUpdate? {
            val type = msg.str("type") ?: return null
            val p = (msg["data"] as? JsonObject)?.get("poll") as? JsonObject ?: return null
            val status = p.str("status")
            val choices = (p["choices"] as? JsonArray)?.mapNotNull { c ->
                val o = c as? JsonObject ?: return@mapNotNull null
                // Votes are nested ({"total": n, ...}) in current payloads, a bare number in older ones.
                val v = o["votes"]
                val votes = (v as? JsonObject)?.long("total") ?: (v as? JsonPrimitive)?.longOrNull ?: 0L
                PollChoice(o.str("title") ?: return@mapNotNull null, votes)
            } ?: return null
            val started = p.str("started_at")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            val ends = p.long("duration_seconds")?.let { d -> started?.plus(d * 1000) }
            val finished = type == "POLL_COMPLETE" || type == "POLL_TERMINATE" || type == "POLL_ARCHIVE" ||
                (status != null && status != "ACTIVE")
            return ActivityUpdate.PollUpdate(
                Poll(p.str("poll_id") ?: return null, p.str("title").orEmpty(), choices, ends, finished),
                archived = type == "POLL_ARCHIVE" || status == "ARCHIVED",
            )
        }

        private fun parsePrediction(msg: JsonObject): ActivityUpdate? {
            val e = (msg["data"] as? JsonObject)?.get("event") as? JsonObject ?: return null
            val outcomes = (e["outcomes"] as? JsonArray)?.mapNotNull { x ->
                val o = x as? JsonObject ?: return@mapNotNull null
                PredictionOutcome(
                    id = o.str("id") ?: return@mapNotNull null,
                    title = o.str("title").orEmpty(),
                    color = o.str("color").orEmpty(),
                    points = o.long("total_points") ?: 0L,
                    users = o.long("total_users") ?: 0L,
                )
            } ?: return null
            val status = when (e.str("status")) {
                "ACTIVE" -> PredictionStatus.ACTIVE
                "LOCKED", "RESOLVE_PENDING" -> PredictionStatus.LOCKED
                "RESOLVED" -> PredictionStatus.RESOLVED
                "CANCELED", "CANCEL_PENDING" -> PredictionStatus.CANCELED
                else -> return null
            }
            val created = e.str("created_at")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            val locks = e.long("prediction_window_seconds")?.let { w -> created?.plus(w * 1000) }
            return ActivityUpdate.PredictionUpdate(
                Prediction(e.str("id") ?: return null, e.str("title").orEmpty(), outcomes, status, locks, e.str("winning_outcome_id")),
            )
        }

        private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
        private fun JsonObject.long(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull
    }
}
