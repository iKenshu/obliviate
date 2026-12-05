package io.github.ttvclient.api

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveAlertsTest {
    private fun ch(id: String) = LiveChannel(id, id, id.uppercase(), "t", "g", 1, "", "")

    @Test fun `first poll alerts nobody`() {
        assertEquals(emptyList<LiveChannel>(), LiveAlerts().update(listOf(ch("a"), ch("b")), 0))
    }

    @Test fun `only channels that were not live before alert`() {
        val alerts = LiveAlerts()
        alerts.update(listOf(ch("a")), 0)
        assertEquals(listOf("b"), alerts.update(listOf(ch("a"), ch("b")), 60_000).map { it.userId })
        assertEquals(emptyList<LiveChannel>(), alerts.update(listOf(ch("a"), ch("b")), 120_000))
    }

    @Test fun `a channel that flaps is not alerted again inside the cooldown`() {
        val alerts = LiveAlerts(cooldownMs = 10 * 60_000L)
        alerts.update(emptyList(), 0)
        assertEquals(1, alerts.update(listOf(ch("a")), 60_000).size)
        alerts.update(emptyList(), 120_000)
        assertEquals(0, alerts.update(listOf(ch("a")), 180_000).size)
        alerts.update(emptyList(), 240_000)
        assertEquals(1, alerts.update(listOf(ch("a")), 11 * 60_000L + 60_000).size)
    }

    @Test fun `a push before the first poll does not make already live channels alert`() {
        val alerts = LiveAlerts()
        assertEquals(true, alerts.offer(ch("a"), 0))
        assertEquals(emptyList<LiveChannel>(), alerts.update(listOf(ch("a"), ch("b"), ch("c")), 1_000))
    }
}
