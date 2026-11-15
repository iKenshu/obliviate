package io.github.ttvclient.app.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * The viewer's settings shared by the live and VOD players: rendition pick, chat width and chat
 * text size. Remembered across channels and restarts through [PlayerPrefs].
 */
@OptIn(UnstableApi::class)
class PlayerOptions(context: Context, private val player: ExoPlayer) {

    private val prefs = PlayerPrefs(context)

    /** Renditions the current stream offers that this TV can decode, best first. */
    private val _qualities = MutableStateFlow<List<Quality>>(emptyList())
    val qualities: StateFlow<List<Quality>> = _qualities.asStateFlow()

    /** The viewer's pick; null = automatic. */
    private val _quality = MutableStateFlow(prefs.quality)
    val quality: StateFlow<Quality?> = _quality.asStateFlow()

    private val _chatSize = MutableStateFlow(prefs.chatSize)
    val chatSize: StateFlow<ChatSize> = _chatSize.asStateFlow()

    private val _chatText = MutableStateFlow(prefs.chatText)
    val chatText: StateFlow<ChatText> = _chatText.asStateFlow()

    /** Last visible width, so OK can bring the chat back at the size the viewer had. */
    private var lastShownChat = prefs.chatSize.takeIf { it != ChatSize.HIDDEN } ?: ChatSize.NORMAL

    fun setChatSize(v: ChatSize) {
        if (v != ChatSize.HIDDEN) lastShownChat = v
        _chatSize.value = v
        prefs.chatSize = v
    }

    fun toggleChat() = setChatSize(if (_chatSize.value == ChatSize.HIDDEN) lastShownChat else ChatSize.HIDDEN)

    fun setChatText(v: ChatText) {
        _chatText.value = v
        prefs.chatText = v
    }

    fun setQuality(q: Quality?) {
        _quality.value = q
        prefs.quality = q
        applyQuality()
    }

    /** Call from [androidx.media3.common.Player.Listener.onTracksChanged]. */
    fun onTracksChanged(tracks: Tracks) {
        val group = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO } ?: return
        val list = (0 until group.length)
            .filter { group.isTrackSupported(it) }
            .map { group.getTrackFormat(it).quality() }
            .distinct()
            .sortedWith(compareByDescending<Quality> { it.height }.thenByDescending { it.fps })
        // Only on a new stream: re-applying on every change would loop through our own override.
        if (list != _qualities.value) {
            _qualities.value = list
            applyQuality()
        }
    }

    /**
     * Pins the chosen rendition, or the closest one below it when this stream lacks it (e.g. no
     * 1080p60 on a 720p channel). Automatic clears the pin and falls back to the best rendition.
     */
    private fun applyQuality() {
        val params = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        val want = _quality.value
        val group = player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
        if (want != null && group != null) {
            val candidates = (0 until group.length).filter { group.isTrackSupported(it) }
            val pick = candidates.firstOrNull { group.getTrackFormat(it).quality() == want }
                ?: candidates
                    .filter { group.getTrackFormat(it).height <= want.height }
                    .maxByOrNull { group.getTrackFormat(it).let { f -> f.height * 1000 + f.frameRate } }
            if (pick != null) params.addOverride(TrackSelectionOverride(group.mediaTrackGroup, pick))
        }
        player.trackSelectionParameters = params.build()
    }

    private fun Format.quality() = Quality(height, if (frameRate > 0) frameRate.roundToInt() else 30)
}
