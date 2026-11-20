package io.github.ttvclient.emotes

import io.github.ttvclient.emotes.providers.UserBadgeClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A chat badge image. [key] is `setId/version`, as in the IRC `badges` tag. */
data class BadgeImage(val key: String, val title: String, val urls: List<String>) {
    /** Badges are square. Reuses the emote pipeline (sizing, caching) with a fixed 18 px 1x size. */
    val asEmote: Emote = Emote(
        code = title.ifEmpty { key },
        id = "badge:$key",
        provider = EmoteProvider.TWITCH,
        scope = EmoteScope.GLOBAL,
        urls = urls,
        staticUrls = null,
        animated = false,
        zeroWidth = false,
        width = 18,
        height = 18,
    )
}

/** Channel badges win over global ones (a channel's own subscriber badge replaces the default). */
class BadgeMap(
    private val global: Map<String, BadgeImage> = emptyMap(),
    private val channel: Map<String, BadgeImage> = emptyMap(),
) {
    operator fun get(key: String): BadgeImage? = channel[key] ?: global[key]

    /** Images for a message's badges, in the order Twitch sent them; unknown badges are skipped. */
    fun resolve(keys: List<String>): List<BadgeImage> = keys.mapNotNull { get(it) }

    companion object {
        val EMPTY = BadgeMap()
    }
}

/**
 * Twitch chat badges. The fetch itself is injected ([source] gets a broadcaster id, or null for the
 * global set) so this stays free of the signed-in API client. A failed fetch leaves the badges
 * unset: chat still works, just without them.
 */
class BadgeRepository(
    private val userBadges: UserBadgeClient? = null,
    private val source: suspend (broadcasterId: String?) -> List<BadgeImage>,
) {
    // FFZ + BTTV by Twitch user id (bulk, loaded once); 7TV filled in per chatter as they speak.
    @Volatile private var bulk: Map<String, List<BadgeImage>> = emptyMap()
    private val sevenTv = java.util.concurrent.ConcurrentHashMap<String, List<BadgeImage>>()
    private val sevenTvAsked = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val sevenTvGate = kotlinx.coroutines.sync.Semaphore(3)

    /** Third-party badges known for [userId] right now (FFZ, BTTV, 7TV), without any network call. */
    fun extraFor(userId: String?): List<BadgeImage> {
        if (userId == null) return emptyList()
        return bulk[userId].orEmpty() + sevenTv[userId].orEmpty()
    }

    /** Looks up [userId]'s 7TV badge once. Later messages from them pick it up; failures are silent. */
    suspend fun lookupSevenTv(userId: String?) {
        val client = userBadges ?: return
        if (userId == null || !sevenTvAsked.add(userId)) return
        val r = runCatching { sevenTvGate.withPermit { client.sevenTv(userId) } }
        r.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        r.getOrNull()?.let { sevenTv[userId] = listOf(it) }
    }

    private suspend fun loadBulk() {
        val client = userBadges ?: return
        val ffz = runCatching { client.ffz() }.also { it.exceptionOrNull()?.let { e -> if (e is kotlinx.coroutines.CancellationException) throw e } }.getOrDefault(emptyMap())
        val bttv = runCatching { client.bttv() }.also { it.exceptionOrNull()?.let { e -> if (e is kotlinx.coroutines.CancellationException) throw e } }.getOrDefault(emptyMap())
        bulk = (ffz.keys + bttv.keys).associateWith { ffz[it].orEmpty() + bttv[it].orEmpty() }
    }

    private val _map = MutableStateFlow(BadgeMap.EMPTY)
    val map: StateFlow<BadgeMap> = _map.asStateFlow()

    private var global: Map<String, BadgeImage> = emptyMap()
    private var channel: Map<String, BadgeImage> = emptyMap()
    private var globalLoaded = false

    suspend fun loadGlobal() {
        if (bulk.isEmpty()) loadBulk()
        if (globalLoaded) return
        val list = fetch(null) ?: return
        globalLoaded = true
        global = list.associateBy { it.key }
        _map.value = BadgeMap(global, channel)
    }

    suspend fun loadChannel(broadcasterId: String) {
        val list = fetch(broadcasterId) ?: return
        channel = list.associateBy { it.key }
        _map.value = BadgeMap(global, channel)
    }

    // Shared Chat: badge sets of the other channels whose messages show up in this room.
    private val sources = java.util.concurrent.ConcurrentHashMap<String, Map<String, BadgeImage>>()

    /** Loads [broadcasterId]'s badge set for Shared Chat messages; the room's own set is untouched. */
    suspend fun loadSource(broadcasterId: String) {
        if (sources.containsKey(broadcasterId)) return
        fetch(broadcasterId)?.let { list -> sources[broadcasterId] = list.associateBy { it.key } }
    }

    /** Global badges plus [broadcasterId]'s own, or null until [loadSource] has finished. */
    fun sourceMap(broadcasterId: String): BadgeMap? = sources[broadcasterId]?.let { BadgeMap(global, it) }

    private suspend fun fetch(id: String?): List<BadgeImage>? {
        val r = runCatching { source(id) }
        r.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        return r.getOrNull()
    }
}
