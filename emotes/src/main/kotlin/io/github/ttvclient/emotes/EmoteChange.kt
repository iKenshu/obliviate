package io.github.ttvclient.emotes

/** A channel emote added or removed while the stream is on, as announced by a provider's live socket. */
sealed interface EmoteChange {
    data class Added(val emote: Emote) : EmoteChange
    data class Removed(val provider: EmoteProvider, val id: String) : EmoteChange
}
