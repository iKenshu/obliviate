package io.github.ttvclient.api

/**
 * Decides which followed channels deserve a "went live" alert from successive polls. The first poll
 * only records who is already live. A channel alerts again only after [cooldownMs], so a stream that
 * drops and reconnects doesn't ping repeatedly.
 */
class LiveAlerts(private val cooldownMs: Long = 30 * 60_000L) {
    private var known: Set<String>? = null
    private val alertedAt = HashMap<String, Long>()

    /** A push signal for one channel: true if it should alert (not alerted within the cooldown). */
    fun offer(c: LiveChannel, now: Long = System.currentTimeMillis()): Boolean {
        // Before the first poll there is no baseline yet, and a push must not stand in for it.
        known = known?.plus(c.userId)
        if (alertedAt[c.userId]?.let { now - it < cooldownMs } == true) return false
        alertedAt[c.userId] = now
        return true
    }

    fun update(live: List<LiveChannel>, now: Long = System.currentTimeMillis()): List<LiveChannel> {
        val previous = known
        known = live.mapTo(HashSet()) { it.userId }
        if (previous == null) return emptyList()
        return live.filter { c ->
            c.userId !in previous && (alertedAt[c.userId]?.let { now - it >= cooldownMs } ?: true)
        }.onEach { alertedAt[it.userId] = now }
    }
}
