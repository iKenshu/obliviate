package io.github.ttvclient.emotes

import io.github.ttvclient.emotes.providers.BttvClient
import io.github.ttvclient.emotes.providers.EmoteLiveUpdates
import io.github.ttvclient.emotes.providers.FfzClient
import io.github.ttvclient.emotes.providers.SevenTvClient
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient

/**
 * Word → emote lookup. Channel emotes win over global ones; within a scope the priority is
 * 7TV > BTTV > FFZ (same order Chatterino uses).
 */
class EmoteMap(
    val global: Map<String, Emote> = emptyMap(),
    val channel: Map<String, Emote> = emptyMap(),
    private val fallbacks: List<Map<String, Emote>> = emptyList(),
) {
    operator fun get(code: String): Emote? = channel[code] ?: fallbacks.firstNotNullOfOrNull { it[code] } ?: global[code]

    /**
     * Shared Chat: everyone's channel emotes work, as on the web. [sender]'s win for messages from
     * its room (null for this room's own), then this channel's, then the [others].
     */
    fun shared(sender: Map<String, Emote>?, others: Collection<Map<String, Emote>>) =
        EmoteMap(global, sender ?: channel, listOfNotNull(channel.takeIf { sender != null }) + others)

    val all: List<Emote> get() = channel.values + global.values.filter { it.code !in channel }

    companion object {
        val EMPTY = EmoteMap()

        /** Builds a priority map: later providers in [byPriorityLowToHigh] overwrite earlier ones. */
        fun merge(vararg byPriorityLowToHigh: List<Emote>): Map<String, Emote> {
            val out = HashMap<String, Emote>()
            for (list in byPriorityLowToHigh) for (e in list) out[e.code] = e
            return out
        }
    }
}

data class ProviderResult(val provider: EmoteProvider, val scope: EmoteScope, val count: Int, val error: String?)

class EmoteRepository(
    private val http: OkHttpClient,
    private val seventv: SevenTvClient = SevenTvClient(http),
    private val bttv: BttvClient = BttvClient(http),
    private val ffz: FfzClient = FfzClient(http),
    private val live: EmoteLiveUpdates = EmoteLiveUpdates(http),
) {
    private val channelEmotesByProvider = HashMap<EmoteProvider, List<Emote>>()

    private val _map = MutableStateFlow(EmoteMap.EMPTY)
    val map: StateFlow<EmoteMap> = _map.asStateFlow()

    private val _results = MutableStateFlow<List<ProviderResult>>(emptyList())
    val results: StateFlow<List<ProviderResult>> = _results.asStateFlow()

    /** 7TV emote-set ID of the current channel, for subscribing to live updates later. */
    var sevenTvChannelSetId: String? = null
        private set

    suspend fun loadGlobal() = coroutineScope {
        val s = async { fetchIsolated(EmoteProvider.SEVENTV, EmoteScope.GLOBAL) { seventv.global() } }
        val b = async { fetchIsolated(EmoteProvider.BTTV, EmoteScope.GLOBAL) { bttv.global() } }
        val f = async { fetchIsolated(EmoteProvider.FFZ, EmoteScope.GLOBAL) { ffz.global() } }
        val merged = EmoteMap.merge(f.await(), b.await(), s.await())
        _map.update { EmoteMap(global = merged, channel = it.channel) }
    }

    suspend fun loadChannel(twitchUserId: String) = coroutineScope {
        val s = async {
            fetchIsolated(EmoteProvider.SEVENTV, EmoteScope.CHANNEL) {
                seventv.channel(twitchUserId).also { sevenTvChannelSetId = it.emoteSetId }.emotes
            }
        }
        val b = async { fetchIsolated(EmoteProvider.BTTV, EmoteScope.CHANNEL) { bttv.channel(twitchUserId) } }
        val f = async { fetchIsolated(EmoteProvider.FFZ, EmoteScope.CHANNEL) { ffz.channel(twitchUserId) } }
        val ffzEmotes = f.await()
        val bttvEmotes = b.await()
        val sevenTvEmotes = s.await()
        synchronized(channelEmotesByProvider) {
            channelEmotesByProvider[EmoteProvider.FFZ] = ffzEmotes
            channelEmotesByProvider[EmoteProvider.BTTV] = bttvEmotes
            channelEmotesByProvider[EmoteProvider.SEVENTV] = sevenTvEmotes
            publishChannel()
        }
    }

    /** Another room's channel emotes, without touching the open channel's [map]. No live updates. */
    suspend fun fetchChannel(twitchUserId: String): Map<String, Emote> = coroutineScope {
        fun fetch(block: suspend () -> List<Emote>) = async {
            runCatching { block() }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else emptyList() }
        }
        val s = fetch { seventv.channel(twitchUserId).emotes }
        val b = fetch { bttv.channel(twitchUserId) }
        val f = fetch { ffz.channel(twitchUserId) }
        EmoteMap.merge(f.await(), b.await(), s.await())
    }

    /**
     * Follows 7TV and BetterTTV for emotes added to or removed from the channel while it is open;
     * runs until cancelled. Call after [loadChannel] so the 7TV set id is known.
     */
    suspend fun followChannelEmotes(twitchUserId: String) {
        live.changes(twitchUserId, sevenTvChannelSetId).collect { apply(it) }
    }

    internal fun apply(change: EmoteChange) = synchronized(channelEmotesByProvider) {
        when (change) {
            is EmoteChange.Added -> {
                val p = change.emote.provider
                channelEmotesByProvider[p] = channelEmotesByProvider[p].orEmpty().filterNot { it.id == change.emote.id } + change.emote
            }
            is EmoteChange.Removed ->
                channelEmotesByProvider[change.provider] = channelEmotesByProvider[change.provider].orEmpty().filterNot { it.id == change.id }
        }
        publishChannel()
    }

    private fun publishChannel() {
        val merged = EmoteMap.merge(
            channelEmotesByProvider[EmoteProvider.FFZ].orEmpty(),
            channelEmotesByProvider[EmoteProvider.BTTV].orEmpty(),
            channelEmotesByProvider[EmoteProvider.SEVENTV].orEmpty(),
        )
        _map.update { EmoteMap(global = it.global, channel = merged) }
    }

    private suspend fun fetchIsolated(p: EmoteProvider, scope: EmoteScope, block: suspend () -> List<Emote>): List<Emote> {
        val result = runCatching { block() }
        result.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        val emotes = result.getOrElse { emptyList() }
        val err = result.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }
        _results.update { old -> old.filterNot { it.provider == p && it.scope == scope } + ProviderResult(p, scope, emotes.size, err) }
        return emotes
    }
}
