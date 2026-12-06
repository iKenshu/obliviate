package io.github.ttvclient.app.following

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ttvclient.api.Following
import io.github.ttvclient.api.HelixClient
import io.github.ttvclient.api.SignedOutException
import io.github.ttvclient.api.TwitchSession
import io.github.ttvclient.api.LiveChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

data class FollowingUi(
    val loading: Boolean = true,
    val following: Following? = null,
    val error: String? = null,
    val loadedAt: Long = 0,
    val popular: List<LiveChannel> = emptyList(),
    val avatar: String? = null,
)

class FollowingViewModel(private val helix: HelixClient, private val session: TwitchSession) : ViewModel() {

    private val _ui = MutableStateFlow(FollowingUi())
    val ui: StateFlow<FollowingUi> = _ui.asStateFlow()

    var lastFocused: String? = null
    var scrollIndex = 0
    var scrollOffset = 0

    private var job: Job? = null

    fun start() {
        job?.cancel()
        job = viewModelScope.launch {
            while (true) {
                load()
                delay(AUTO_REFRESH_MS)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun refresh() = start()

    fun signOut() {
        stop()
        _ui.value = FollowingUi()
        lastFocused = null
        scrollIndex = 0
        scrollOffset = 0
        viewModelScope.launch { session.signOut() }
    }

    private suspend fun load() {
        _ui.update { it.copy(loading = true, error = null) }
        try {
            val avatar = _ui.value.avatar ?: runCatching { helix.myAvatar() }.getOrNull()
            val (following, top) = coroutineScope {
                val top = async { runCatching { helix.topStreams() }.getOrDefault(emptyList()) }
                helix.following() to top.await()
            }
            val followedLive = following.live.mapTo(HashSet()) { it.userId }
            _ui.value = FollowingUi(
                loading = false, following = following, loadedAt = System.currentTimeMillis(),
                popular = top.filter { it.userId !in followedLive }, avatar = avatar,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: SignedOutException) {
            _ui.update { it.copy(loading = false) }
        } catch (e: Exception) {
            Log.w("Following", "load failed", e)
            val offline = e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException
            _ui.update { it.copy(loading = false, error = if (offline) t(R.string.offline_no_internet) else t(R.string.load_list_failed)) }
        }
    }

    private companion object {
        const val AUTO_REFRESH_MS = 60_000L
    }
}
