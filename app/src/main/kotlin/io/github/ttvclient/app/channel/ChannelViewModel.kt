package io.github.ttvclient.app.channel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ttvclient.api.HelixClient
import io.github.ttvclient.api.LiveChannel
import io.github.ttvclient.api.SignedOutException
import io.github.ttvclient.api.Video
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Enough to open a channel page from anywhere (followed list, player, search later). */
data class ChannelRef(
    val userId: String,
    val login: String,
    val displayName: String,
    val profileImageUrl: String? = null,
)

data class ChannelUi(
    val loading: Boolean = true,
    val videos: List<Video> = emptyList(),
    /** Non-null while the channel is live: the page offers "watch live" first. */
    val live: LiveChannel? = null,
    val error: String? = null,
)

/**
 * One channel's page: its videos, newest first, and whether it is live. Lives at activity scope so
 * the list and the focused video survive a trip into the VOD player; [show] reloads only when the
 * channel changes.
 */
class ChannelViewModel(private val helix: HelixClient) : ViewModel() {

    private val _ui = MutableStateFlow(ChannelUi())
    val ui: StateFlow<ChannelUi> = _ui.asStateFlow()

    var channel: ChannelRef? = null
        private set

    /** Id of the last focused video (or [LIVE_KEY]), to put focus back after the player. */
    var lastFocused: String? = null

    private var job: Job? = null

    fun show(ref: ChannelRef) {
        if (ref.userId == channel?.userId && _ui.value.error == null) return
        channel = ref
        lastFocused = null
        load(ref)
    }

    fun retry() = channel?.let(::load)

    private fun load(ref: ChannelRef) {
        job?.cancel()
        _ui.value = ChannelUi()
        job = viewModelScope.launch {
            try {
                val (videos, live) = coroutineScope {
                    val v = async { helix.videos(ref.userId) }
                    val l = async { runCatching { helix.liveStream(ref.userId) }.getOrNull() }
                    v.await() to l.await()
                }
                _ui.value = ChannelUi(loading = false, videos = videos, live = live)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignedOutException) {
                _ui.value = ChannelUi(loading = false, error = "Sesión cerrada")
            } catch (e: Exception) {
                _ui.value = ChannelUi(loading = false, error = e.message ?: e.toString())
            }
        }
    }

    companion object {
        const val LIVE_KEY = "live"
    }
}
