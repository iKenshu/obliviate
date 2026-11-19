package io.github.ttvclient.stream

/**
 * Keeps [source] fresh on its own thread so [AdPlaylistFilter] never waits for the network.
 *
 * The filter asks for the backup playlist while ExoPlayer is parsing the main one, so a slow fetch
 * there delays the main playlist refresh and the player runs dry. Here the first request fetches
 * once in place (there is nothing better to return yet) and starts a poller; later requests return
 * what the poller last fetched, at most [maxAgeMs] old. The poller stops by itself after [idleMs]
 * without requests, i.e. when the ad break is over, and restarts on the next one.
 */
class BackgroundBackupPlaylist(
    private val source: BackupPlaylistSource,
    private val intervalMs: Long = 1_000,
    private val maxAgeMs: Long = 3_000,
    private val idleMs: Long = 15_000,
    private val clock: () -> Long = System::currentTimeMillis,
) : BackupPlaylistSource, AutoCloseable {
    private class Snapshot(val text: String, val at: Long)

    private val lock = Any()
    @Volatile private var latest: Snapshot? = null
    @Volatile private var lastAsked = 0L
    @Volatile private var closed = false
    private var poller: Thread? = null

    override fun mediaPlaylist(): String? {
        lastAsked = clock()
        val cached = latest
        if (cached != null && lastAsked - cached.at <= maxAgeMs) {
            ensurePolling()
            return cached.text
        }
        // Nothing fresh yet (first ad of the session, or an old break's leftovers): wait for it once.
        val text = fetch() ?: return null
        ensurePolling()
        return text
    }

    private fun fetch(): String? {
        val text = runCatching { source.mediaPlaylist() }.getOrNull() ?: return null
        latest = Snapshot(text, clock())
        return text
    }

    private fun ensurePolling() = synchronized(lock) {
        if (closed || poller?.isAlive == true) return
        poller = Thread({
            while (!closed && clock() - lastAsked < idleMs) {
                try { Thread.sleep(intervalMs) } catch (_: InterruptedException) { break }
                if (!closed) fetch()
            }
        }, "backup-playlist").apply { isDaemon = true; start() }
    }

    override fun close() {
        closed = true
        synchronized(lock) { poller?.interrupt(); poller = null }
    }
}
