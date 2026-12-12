package io.github.ttvclient.api

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSyncTest {
    @Test
    fun `keeps wanted rows and deletes stale, unkeyed and duplicated ones`() {
        val plan = planSync(listOf("a" to 1L, "b" to 2L, null to 3L, "a" to 4L), setOf("a", "c"))

        assertEquals(mapOf("a" to 1L), plan.keep)
        assertEquals(listOf(2L, 3L, 4L), plan.delete)
    }
}
