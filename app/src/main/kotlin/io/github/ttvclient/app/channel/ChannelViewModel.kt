package io.github.ttvclient.app.channel

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

data class ChannelRef(
    val userId: String,
    val login: String,
    val displayName: String,
    val profileImageUrl: String? = null,
)

data class ChannelUi(
    val loading: Boolean = true,
    val videos: List<Video> = emptyList(),
    val live: LiveChannel? = null,
    /** Null when they couldn't be loaded. */
    val clips: List<Video>? = emptyList(),
    val error: String? = null,
)

class ChannelViewModel(private val helix: HelixClient) : ViewModel() {

    private val _ui = MutableStateFlow(ChannelUi())
    val ui: StateFlow<ChannelUi> = _ui.asStateFlow()

    var channel: ChannelRef? = null
        private set

    var lastFocused: String? = null
    var showClips by mutableStateOf(false)

    private var job: Job? = null

    fun show(ref: ChannelRef) {
        if (ref.userId == channel?.userId && _ui.value.error == null) return
        channel = ref
        lastFocused = null
        showClips = false
        load(ref)
    }

    fun retry() = channel?.let(::load)

    private fun load(ref: ChannelRef) {
        job?.cancel()
        _ui.value = ChannelUi()
        job = viewModelScope.launch {
            try {
                _ui.value = coroutineScope {
                    val v = async { helix.videos(ref.userId) }
                    val l = async { runCatching { helix.liveStream(ref.userId) }.getOrNull() }
                    val c = async { runCatching { helix.clips(ref.userId) }.getOrNull() }
                    ChannelUi(loading = false, videos = v.await(), live = l.await(), clips = c.await())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SignedOutException) {
                _ui.value = ChannelUi(loading = false, error = t(R.string.signed_out))
            } catch (e: Exception) {
                _ui.value = ChannelUi(loading = false, error = e.message ?: e.toString())
            }
        }
    }

    companion object {
        const val LIVE_KEY = "live"
    }
}
