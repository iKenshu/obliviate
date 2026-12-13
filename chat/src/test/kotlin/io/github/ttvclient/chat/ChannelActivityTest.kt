package io.github.ttvclient.chat

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelActivityTest {
    private fun msg(topic: String, inner: String) =
        """{"type":"MESSAGE","data":{"topic":"$topic","message":${JsonPrimitive(inner)}}}"""

    private fun poll(type: String, status: String, a: Int = 3, b: Int = 7) = msg(
        "polls.1",
        """{"type":"$type","data":{"poll":{"poll_id":"p1","title":"¿Jugamos?","status":"$status","started_at":"2026-01-01T00:00:00Z","duration_seconds":60,
        "choices":[{"choice_id":"a","title":"Sí","votes":{"total":$a,"bits":0}},{"choice_id":"b","title":"No","votes":{"total":$b}}]}}}""",
    )

    private fun prediction(status: String, winner: String? = null) = msg(
        "predictions-channel-v1.1",
        """{"type":"event-updated","data":{"event":{"id":"e1","title":"¿Gana?","status":"$status","created_at":"2026-01-01T00:00:00Z","prediction_window_seconds":120,
        ${winner?.let { "\"winning_outcome_id\":\"$it\"," } ?: ""}
        "outcomes":[{"id":"o1","title":"Sí","color":"BLUE","total_points":900,"total_users":4},{"id":"o2","title":"No","color":"PINK","total_points":100,"total_users":2}]}}}""",
    )

    @Test fun `an active poll parses votes, end time and totals`() {
        val u = ChannelActivityFeed.parse(poll("POLL_UPDATE", "ACTIVE")) as ActivityUpdate.PollUpdate
        assertEquals(listOf(PollChoice("Sí", 3), PollChoice("No", 7)), u.poll.choices)
        assertEquals(10, u.poll.totalVotes)
        assertEquals(1767225660000L, u.poll.endsAtMs)
        assertEquals(false, u.poll.finished)
        assertEquals(false, u.archived)
    }

    @Test fun `completed and archived polls`() {
        assertTrue((ChannelActivityFeed.parse(poll("POLL_COMPLETE", "COMPLETED")) as ActivityUpdate.PollUpdate).poll.finished)
        assertTrue((ChannelActivityFeed.parse(poll("POLL_ARCHIVE", "ARCHIVED")) as ActivityUpdate.PollUpdate).archived)
    }

    @Test fun `predictions map status, lock time and winner`() {
        val active = (ChannelActivityFeed.parse(prediction("ACTIVE")) as ActivityUpdate.PredictionUpdate).prediction
        assertEquals(PredictionStatus.ACTIVE, active.status)
        assertEquals(1767225720000L, active.locksAtMs)
        assertEquals(1000, active.totalPoints)
        val done = (ChannelActivityFeed.parse(prediction("RESOLVED", "o2")) as ActivityUpdate.PredictionUpdate).prediction
        assertEquals(PredictionStatus.RESOLVED, done.status)
        assertEquals("o2", done.winningOutcomeId)
        assertEquals(PredictionStatus.LOCKED, (ChannelActivityFeed.parse(prediction("RESOLVE_PENDING")) as ActivityUpdate.PredictionUpdate).prediction.status)
    }

    @Test fun `malformed or foreign messages are ignored`() {
        assertNull(ChannelActivityFeed.parse("""{"type":"PONG"}"""))
        assertNull(ChannelActivityFeed.parse("nope"))
        assertNull(ChannelActivityFeed.parse(msg("polls.1", """{"type":"POLL_UPDATE","data":{}}""")))
        assertNull(ChannelActivityFeed.parse(msg("pinned-chat-updates-v1.1", """{"type":"x"}""")))
    }

    @Test fun `state keeps one poll and one prediction and drops archived or canceled ones`() {
        var s = ChannelActivity()
        s = s.apply(ChannelActivityFeed.parse(poll("POLL_UPDATE", "ACTIVE"))!!)
        s = s.apply(ChannelActivityFeed.parse(prediction("ACTIVE"))!!)
        assertTrue(s.poll != null && s.prediction != null)
        s = s.apply(ChannelActivityFeed.parse(poll("POLL_ARCHIVE", "ARCHIVED"))!!)
        assertNull(s.poll)
        s = s.apply(ChannelActivityFeed.parse(prediction("CANCELED"))!!)
        assertTrue(s.isEmpty)
    }

    @Test fun `a hidden locked prediction stays hidden until its result`() {
        fun parsed(status: String, winner: String? = null) = ChannelActivityFeed.parse(prediction(status, winner))!!
        val active = ChannelActivity().apply(parsed("ACTIVE"))
        assertEquals(active, active.hideLocked("e1"))
        val hidden = active.apply(parsed("LOCKED")).hideLocked("e1")
        assertNull(hidden.prediction)
        assertNull(hidden.apply(parsed("RESOLVE_PENDING")).prediction)
        assertEquals("o2", hidden.apply(parsed("RESOLVED", "o2")).prediction?.winningOutcomeId)
    }

    private fun train(type: String, data: String) = msg("hype-train-events-v2.1", """{"type":"$type","data":$data}""")

    @Test fun `hype train start, progress, end and ignored types`() {
        val start = ChannelActivityFeed.parse(
            train("hype-train-start", """{"expires_at":"2026-01-01T00:05:00Z","progress":{"level":{"value":2,"goal":1800},"value":400,"goal":1800,"remaining_seconds":300}}"""),
        ) as ActivityUpdate.TrainUpdate
        assertEquals(2, start.train.level)
        assertEquals(1800L, start.train.goal)
        assertEquals(1767225900000L, start.train.expiresAtMs)
        val prog = ChannelActivityFeed.parse(train("hype-train-progression", """{"progress":{"level":{"value":2},"value":900,"goal":1800}}"""))!!
        val s = ChannelActivity().apply(start).apply(prog).train!!
        assertEquals(900L, s.value)
        assertEquals(start.train.expiresAtMs, s.expiresAtMs)
        val end = ChannelActivityFeed.parse(train("hype-train-end", """{"ending_reason":"COMPLETED"}""")) as ActivityUpdate.TrainUpdate
        assertTrue(end.train.ended)
        assertEquals(2, ChannelActivity().apply(start).apply(end).train!!.level)
        assertNull(ChannelActivityFeed.parse(train("hype-train-conductor-update", """{"progress":{}}""")))
    }

    @Test fun `hype train type comes from any field that names it`() {
        fun kind(data: String) = (ChannelActivityFeed.parse(train("hype-train-start", data)) as ActivityUpdate.TrainUpdate).train
        val p = """"progress":{"level":{"value":1},"value":1,"goal":2}"""
        assertEquals(TrainKind.GOLDEN, kind("""{"config":{"type":"GOLDEN_KAPPA"},$p}""").kind)
        assertTrue(kind("""{"config":{"type":"GOLDEN_KAPPA"},$p}""").golden)
        assertEquals(TrainKind.TREASURE, kind("""{"train_type":"treasure",$p}""").kind)
        assertEquals(TrainKind.REGULAR, kind("""{"is_golden_kappa_train":false,$p}""").kind)
    }
}
