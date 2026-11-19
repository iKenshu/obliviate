package io.github.ttvclient.chat

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PinnedMessagesTest {
    private fun body(ends: String?) = """{"data":{"channel":{"pinnedChatMessages":{"edges":[{"node":{"endsAt":${ends?.let { "\"$it\"" }},"pinnedBy":{"displayName":"Sali"},"pinnedMessage":{"sender":{"displayName":"Sali","chatColor":"#DF14F6"},"content":{"text":"hola"}}}}]}}}}"""

    @Test fun parsesPin() {
        assertEquals(PinnedMessage("Sali", "#DF14F6", "hola", "Sali"), PinnedMessages.parse(body(null)))
    }

    @Test fun ignoresExpired() {
        assertNull(PinnedMessages.parse(body("2020-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z")))
    }

    @Test fun noPins() {
        assertNull(PinnedMessages.parse("""{"data":{"channel":{"pinnedChatMessages":{"edges":[]}}}}"""))
        assertNull(PinnedMessages.parse("""{"data":{"channel":null}}"""))
    }
}
