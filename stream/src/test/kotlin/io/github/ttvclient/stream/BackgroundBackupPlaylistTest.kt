package io.github.ttvclient.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class BackgroundBackupPlaylistTest {
    private val now = AtomicLong(1_000)
    private val calls = AtomicInteger()

    private fun waitFor(timeoutMs: Long = 2_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond() && System.currentTimeMillis() < end) Thread.sleep(5)
    }

    @Test fun firstRequestFetchesInPlace() {
        val b = BackgroundBackupPlaylist({ "p${calls.incrementAndGet()}" }, intervalMs = 10_000, clock = now::get)
        assertEquals("p1", b.mediaPlaylist())
        b.close()
    }

    @Test fun freshCopyIsReturnedWithoutFetching() {
        val b = BackgroundBackupPlaylist({ "p${calls.incrementAndGet()}" }, intervalMs = 10_000, maxAgeMs = 3_000, clock = now::get)
        b.mediaPlaylist()
        now.addAndGet(1_000)
        assertEquals("p1", b.mediaPlaylist())
        assertEquals(1, calls.get())
        b.close()
    }

    @Test fun staleCopyIsFetchedAgain() {
        val b = BackgroundBackupPlaylist({ "p${calls.incrementAndGet()}" }, intervalMs = 10_000, maxAgeMs = 3_000, clock = now::get)
        b.mediaPlaylist()
        now.addAndGet(60_000)
        assertEquals("p2", b.mediaPlaylist())
        b.close()
    }

    @Test fun pollerKeepsTheCopyFresh() {
        val b = BackgroundBackupPlaylist({ "p${calls.incrementAndGet()}" }, intervalMs = 5, maxAgeMs = 3_000, idleMs = 60_000, clock = now::get)
        b.mediaPlaylist()
        waitFor { calls.get() >= 4 }
        assertTrue("poller fetched in the background: ${calls.get()}", calls.get() >= 4)
        // The caller gets the poller's latest copy without a fetch of its own.
        val before = calls.get()
        val text = b.mediaPlaylist()
        assertTrue(text!!.startsWith("p"))
        assertTrue(calls.get() - before <= 2)
        b.close()
    }

    @Test fun pollerStopsWhenNobodyAsksAnymore() {
        val b = BackgroundBackupPlaylist({ "p${calls.incrementAndGet()}" }, intervalMs = 5, idleMs = 100, clock = now::get)
        b.mediaPlaylist()
        now.addAndGet(10_000) // the break is long over
        Thread.sleep(100)
        val settled = calls.get()
        Thread.sleep(100)
        assertEquals("no more fetches once idle", settled, calls.get())
        b.close()
    }

    @Test fun failingSourceGivesNullInsteadOfThrowing() {
        val b = BackgroundBackupPlaylist({ error("network down") }, intervalMs = 10_000, clock = now::get)
        assertNull(b.mediaPlaylist())
        b.close()
    }
}
