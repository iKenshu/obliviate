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

@OptIn(UnstableApi::class)
class PlayerOptions(context: Context, private val player: ExoPlayer) {

    private val prefs = PlayerPrefs(context)

    private val _qualities = MutableStateFlow<List<Quality>>(emptyList())
    val qualities: StateFlow<List<Quality>> = _qualities.asStateFlow()

    /** The streamer's own rendition: the tallest in the playlist, playable here or not. */
    private val _source = MutableStateFlow<Quality?>(null)
    val source: StateFlow<Quality?> = _source.asStateFlow()

    private val _quality = MutableStateFlow(prefs.quality)
    val quality: StateFlow<Quality?> = _quality.asStateFlow()

    private val _chatSize = MutableStateFlow(prefs.chatSize)
    val chatSize: StateFlow<ChatSize> = _chatSize.asStateFlow()

    private val _chatText = MutableStateFlow(prefs.chatText)
    val chatText: StateFlow<ChatText> = _chatText.asStateFlow()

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

    /** Not remembered between channels: a stream that opens with no picture would look broken. */
    private val _audioOnly = MutableStateFlow(false)
    val audioOnly: StateFlow<Boolean> = _audioOnly.asStateFlow()

    fun toggleAudioOnly() {
        _audioOnly.value = !_audioOnly.value
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, _audioOnly.value).build()
    }

    fun setQuality(q: Quality?) {
        _quality.value = q
        prefs.quality = q
        applyQuality()
    }

    fun onTracksChanged(tracks: Tracks) {
        val group = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO } ?: return
        _source.value = (0 until group.length).map { group.getTrackFormat(it).quality() }.maxWithOrNull(compareBy({ it.height }, { it.fps }))
        val list = (0 until group.length)
            .filter { group.isTrackSupported(it) }
            .map { group.getTrackFormat(it).quality() }
            .distinct()
            .sortedWith(compareByDescending<Quality> { it.height }.thenByDescending { it.fps })
        if (list != _qualities.value) {
            _qualities.value = list
            applyQuality()
        }
    }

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
