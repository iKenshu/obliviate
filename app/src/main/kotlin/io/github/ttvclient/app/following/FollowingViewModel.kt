package io.github.ttvclient.app.following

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
    /** Changes on every successful load; busts the thumbnail cache so previews stay current. */
    val loadedAt: Long = 0,
    /** Most watched streams on Twitch, minus followed ones; shown below the followed live cards. */
    val popular: List<LiveChannel> = emptyList(),
    /** Profile picture of the signed-in account; fetched once and kept across refreshes. */
    val avatar: String? = null,
)

/**
 * Followed channels for the signed-in user. Lives at activity scope so the list, scroll position
 * and focused card survive a trip into the player and back.
 */
class FollowingViewModel(private val helix: HelixClient, private val session: TwitchSession) : ViewModel() {

    private val _ui = MutableStateFlow(FollowingUi())
    val ui: StateFlow<FollowingUi> = _ui.asStateFlow()

    /** Login of the last focused card, to put focus back there when returning from the player. */
    var lastFocused: String? = null
    var scrollIndex = 0
    var scrollOffset = 0

    private var job: Job? = null

    /** Loads now and then every minute until [stop]. Called while the screen is visible. */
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
                // Popular is extra: if it fails the followed list still shows.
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
            _ui.update { it.copy(loading = false) } // the activity switches to the login screen
        } catch (e: Exception) {
            Log.w("Following", "load failed", e)
            val offline = e is java.net.UnknownHostException || e is java.net.ConnectException || e is java.net.SocketTimeoutException
            _ui.update { it.copy(loading = false, error = if (offline) "Sin conexión a internet" else "No pudimos cargar tu lista") }
        }
    }

    private companion object {
        const val AUTO_REFRESH_MS = 60_000L
    }
}
