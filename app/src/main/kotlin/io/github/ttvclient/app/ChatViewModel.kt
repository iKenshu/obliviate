package io.github.ttvclient.app

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ttvclient.chat.ActivityUpdate
import kotlinx.coroutines.flow.update
import io.github.ttvclient.chat.ChannelActivity
import io.github.ttvclient.chat.PredictionStatus
import io.github.ttvclient.chat.apply
import io.github.ttvclient.chat.ChatEvent
import io.github.ttvclient.chat.ChatLinks
import io.github.ttvclient.chat.ChatMessage
import io.github.ttvclient.chat.PinnedMessage
import io.github.ttvclient.chat.TwitchChatClient
import io.github.ttvclient.emotes.BadgeImage
import io.github.ttvclient.emotes.BadgeMap
import io.github.ttvclient.emotes.BadgeRepository
import io.github.ttvclient.emotes.Emote
import io.github.ttvclient.emotes.EmoteMap
import io.github.ttvclient.emotes.EmoteRepository
import io.github.ttvclient.emotes.MessageTokenizer
import io.github.ttvclient.emotes.ProviderResult
import io.github.ttvclient.emotes.Segment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class UiMessage(
    val id: String,
    val userId: String?,
    val name: String,
    /** Badges drawn before the name, in Twitch's order. */
    val badges: List<Emote> = emptyList(),
    /** ARGB, already adjusted to be readable on a dark background. */
    val nameColor: Int,
    val isAction: Boolean,
    val segments: List<Segment>,
    /** GIPHY GIFs sent with the message, drawn under the text. */
    val gifUrls: List<String> = emptyList(),
    /** First link in the message, previewed under the text (not for GIF messages). */
    val previewUrl: String? = null,
    /** Sub, gift, raid, announcement or first message: drawn with an accent and a label. */
    val highlight: UiHighlight? = null,
)

/** The channel a Shared Chat message was sent from: its name and avatar. */
data class SourceChannel(val name: String, val avatarUrl: String?)

/** The pinned message: [line] is the full tokenized text, [preview] the plain text for the collapsed row. */
@Immutable
data class UiPin(val line: UiMessage, val author: String, val authorColor: Int, val preview: String, val pinnedBy: String?)

/**
 * Turns chat events into display lines. [events] is the live IRC feed
 * ([TwitchChatClient.connect]) or a VOD's chat replay ([io.github.ttvclient.chat.VodChatReplay]).
 */
class ChatViewModel(
    val channel: String,
    private val events: Flow<ChatEvent>,
    private val emotes: EmoteRepository,
    private val badges: BadgeRepository,
    /** Live polls and predictions for a channel's room id; null for VODs. */
    private val activityFeed: ((roomId: String) -> Flow<ActivityUpdate>)? = null,
    /** Live pinned-message feed for a channel's room id; null for VODs. */
    private val pins: ((roomId: String) -> Flow<PinnedMessage?>)? = null,
    /** Who a Shared Chat room id is; null for VODs, where there is no shared chat. */
    private val sourceChannel: (suspend (roomId: String) -> SourceChannel?)? = null,
) : ViewModel() {

    private val _messages = MutableStateFlow<List<UiMessage>>(emptyList())
    /** Oldest first, capped at [MAX_MESSAGES]. */
    val messages: StateFlow<List<UiMessage>> = _messages.asStateFlow()

    private val _status = MutableStateFlow("connecting")
    val status: StateFlow<String> = _status.asStateFlow()

    val emoteMap: StateFlow<EmoteMap> = emotes.map
    val providerResults: StateFlow<List<ProviderResult>> = emotes.results

    private val _messagesPerSecond = MutableStateFlow(0)
    val messagesPerSecond: StateFlow<Int> = _messagesPerSecond.asStateFlow()

    private val _activity = MutableStateFlow(ChannelActivity())
    private var activityJob: Job? = null
    /** The poll and prediction running now; a finished one stays [RESULT_MS] so the result can be read. */
    val activity: StateFlow<ChannelActivity> = _activity.asStateFlow()

    private val rawPin = MutableStateFlow<PinnedMessage?>(null)
    private var pinJob: Job? = null
    /** The channel's pinned message, drawn as a labeled chat line above the list; null when none. */
    val pin: StateFlow<UiPin?> = combine(rawPin, emotes.map) { p, map -> p?.toUi(map) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val incoming = ConcurrentLinkedQueue<UiMessage>()
    private val removals = ConcurrentLinkedQueue<(UiMessage) -> Boolean>()
    private val counter = AtomicInteger()

    init {
        viewModelScope.launch(Dispatchers.IO) { emotes.loadGlobal() }
        viewModelScope.launch(Dispatchers.IO) { badges.loadGlobal() }
        viewModelScope.launch(Dispatchers.Default) { collectChat() }
        viewModelScope.launch(Dispatchers.Default) { flushLoop() }
        viewModelScope.launch {
            while (true) {
                delay(1_000)
                _messagesPerSecond.value = counter.getAndSet(0)
            }
        }
    }

    /**
     * Clears what a finished poll or resolved prediction showed after [RESULT_MS]. An "active" one is
     * also dropped shortly after its own deadline, in case the closing message never arrived.
     */
    private fun scheduleExpiry(u: ActivityUpdate) {
        when (u) {
            is ActivityUpdate.PollUpdate -> {
                val wait = if (u.poll.finished) RESULT_MS else (u.poll.endsAtMs?.let { it - System.currentTimeMillis() + OVERDUE_MS } ?: return)
                viewModelScope.launch { delay(wait.coerceAtLeast(0)); _activity.update { if (it.poll?.let { x -> x.id == u.poll.id && x.finished == u.poll.finished } == true) it.copy(poll = null) else it } }
            }
            is ActivityUpdate.PredictionUpdate -> {
                val p = u.prediction
                val wait = when (p.status) {
                    PredictionStatus.RESOLVED -> RESULT_MS
                    PredictionStatus.ACTIVE -> p.locksAtMs?.let { it - System.currentTimeMillis() + OVERDUE_MS * 6 } ?: return
                    else -> return
                }
                viewModelScope.launch { delay(wait.coerceAtLeast(0)); _activity.update { if (it.prediction?.let { x -> x.id == p.id && x.status == p.status } == true) it.copy(prediction = null) else it } }
            }
            is ActivityUpdate.TrainUpdate -> {
                val t = u.train
                val wait = if (t.ended) RESULT_MS else (t.expiresAtMs?.let { it - System.currentTimeMillis() + OVERDUE_MS } ?: return)
                // A later progress message moves the deadline: only clear the state this timer was set for.
                // The end message has no deadline of its own and inherits the old one, so it matches on `ended` alone.
                viewModelScope.launch { delay(wait.coerceAtLeast(0)); _activity.update { if (it.train?.let { x -> x.ended == t.ended && (t.ended || x.expiresAtMs == t.expiresAtMs) } == true) it.copy(train = null) else it } }
            }
        }
    }

    private suspend fun collectChat() {
        var loadedRoom: String? = null
        events.collect { ev ->
            when (ev) {
                ChatEvent.Connecting -> _status.value = "connecting"
                ChatEvent.Joined -> _status.value = "joined"
                is ChatEvent.Disconnected -> _status.value = "reconnecting in ${ev.retryInMs / 1000}s (${ev.reason})"
                is ChatEvent.RoomState -> if (ev.roomId != loadedRoom) {
                    loadedRoom = ev.roomId
                    viewModelScope.launch(Dispatchers.IO) {
                        emotes.loadChannel(ev.roomId)
                        emotes.followChannelEmotes(ev.roomId)
                    }
                    viewModelScope.launch(Dispatchers.IO) { badges.loadChannel(ev.roomId) }
                    activityFeed?.let { source ->
                        activityJob?.cancel()
                        activityJob = viewModelScope.launch(Dispatchers.IO) {
                            source(ev.roomId).collect { u ->
                                _activity.update { it.apply(u) }
                                scheduleExpiry(u)
                            }
                        }
                    }
                    pins?.let { source ->
                        pinJob?.cancel()
                        pinJob = viewModelScope.launch(Dispatchers.IO) { source(ev.roomId).collect { rawPin.value = it } }
                    }
                }
                is ChatEvent.Message -> {
                    counter.incrementAndGet()
                    viewModelScope.launch(Dispatchers.IO) { badges.lookupSevenTv(ev.message.userId) }
                    // Tokenize off the main thread, once, at arrival.
                    val sourceId = ev.message.sourceRoomId.takeIf { sourceChannel != null }
                    val source = sourceId?.let { sourceOf(it) }
                    val ui = ev.message.toUi(emotes.map.value, sourceId?.let { badges.sourceMap(it) } ?: badges.map.value, source)
                    // An event we can't describe and that carries no text would be an empty line.
                    if (ui.segments.isNotEmpty() || ui.gifUrls.isNotEmpty() || ui.highlight != null) incoming += ui
                }
                is ChatEvent.ClearChat -> {
                    val target = ev.userId
                    removals.add { m: UiMessage -> target == null || m.userId == target }
                }
                is ChatEvent.ClearMessage -> removals.add { m: UiMessage -> m.id == ev.messageId }
                is ChatEvent.Notice -> Unit
            }
        }
    }

    /**
     * Busy chats send 50+ messages/s. Publishing each one would recompose the list 50 times a
     * second; batching to ~8 updates/s keeps the UI thread free for animation and video later.
     */
    private suspend fun flushLoop() {
        val buffer = ArrayDeque<UiMessage>(MAX_MESSAGES + 64)
        while (true) {
            delay(FLUSH_INTERVAL_MS)
            var changed = false
            while (true) {
                val pred = removals.poll() ?: break
                changed = buffer.removeAll(pred) || changed
            }
            while (true) {
                buffer.addLast(incoming.poll() ?: break)
                changed = true
            }
            while (buffer.size > MAX_MESSAGES) buffer.removeFirst()
            if (changed) _messages.value = buffer.toList()
        }
    }

    // One lookup per Shared Chat channel, started by its first message and kept for the session.
    private val sources = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<SourceChannel?>>()

    /** Waits briefly the first time so that message already carries the avatar; later ones answer at once. */
    private suspend fun sourceOf(roomId: String): SourceChannel? {
        val lookup = sourceChannel ?: return null
        val d = sources.computeIfAbsent(roomId) {
            CompletableDeferred<SourceChannel?>().also { d ->
                viewModelScope.launch(Dispatchers.IO) {
                    val badgesJob = launch { badges.loadSource(roomId) }
                    val found = runCatching { lookup(roomId) }.getOrNull()
                    badgesJob.join()
                    d.complete(found)
                }
            }
        }
        return if (d.isCompleted) d.getCompleted() else withTimeoutOrNull(SOURCE_WAIT_MS) { d.await() }
    }

    private fun ChatMessage.toUi(map: EmoteMap, badgeMap: BadgeMap, source: SourceChannel? = null): UiMessage {
        // Hide the "[Foo GIF by Bar]" placeholder. Blanking with spaces keeps emote indices valid.
        val shown = if (gifs.isEmpty()) text else {
            val chars = text.toCharArray()
            for (g in gifs) for (i in g.start until g.endExclusive.coerceAtMost(chars.size)) chars[i] = ' '
            String(chars)
        }
        return UiMessage(
            id = id,
            userId = userId,
            name = displayName,
            badges = (listOfNotNull(source?.avatarUrl?.let { BadgeImage("source:$sourceRoomId", source.name, listOf(it)) }) +
                badgeMap.resolve((if (sourceRoomId != null) sourceBadges.ifEmpty { this.badges } else this.badges).map { "${it.setId}/${it.version}" }) +
                this@ChatViewModel.badges.extraFor(userId)).map { it.asEmote },
            nameColor = NameColors.readable(color, login),
            isAction = isAction,
            segments = MessageTokenizer.tokenize(shown, twitchEmotes, map).trimBlankText(),
            gifUrls = gifs.map { it.url },
            previewUrl = if (gifs.isEmpty()) ChatLinks.find(text).firstOrNull()?.url else null,
            highlight = ChatHighlights.describe(this),
        )
    }

    private fun PinnedMessage.toUi(map: EmoteMap): UiPin {
        val nameColor = NameColors.readable(color, sender)
        val line = UiMessage(
            id = "pin",
            userId = null,
            name = sender,
            nameColor = nameColor,
            isAction = false,
            segments = MessageTokenizer.tokenize(text, emptyList(), map).trimBlankText(),
        )
        return UiPin(line, sender, nameColor, text.replace(Regex("\\s+"), " ").trim(), pinnedBy)
    }

    private fun List<Segment>.trimBlankText(): List<Segment> =
        dropWhile { it is Segment.Text && it.text.isBlank() }.dropLastWhile { it is Segment.Text && it.text.isBlank() }

    companion object {
        const val MAX_MESSAGES = 150
        private const val SOURCE_WAIT_MS = 1_500L
        private const val RESULT_MS = 20_000L
        private const val OVERDUE_MS = 30_000L
        const val FLUSH_INTERVAL_MS = 120L
    }
}

internal object NameColors {
    // Twitch's default palette for users who never set a color.
    private val defaults = intArrayOf(
        0xFFFF0000.toInt(), 0xFF0000FF.toInt(), 0xFF008000.toInt(), 0xFFB22222.toInt(), 0xFFFF7F50.toInt(),
        0xFF9ACD32.toInt(), 0xFFFF4500.toInt(), 0xFF2E8B57.toInt(), 0xFFDAA520.toInt(), 0xFFD2691E.toInt(),
        0xFF5F9EA0.toInt(), 0xFF1E90FF.toInt(), 0xFFFF69B4.toInt(), 0xFF8A2BE2.toInt(), 0xFF00FF7F.toInt(),
    )

    fun readable(hex: String?, login: String): Int {
        val base = hex?.removePrefix("#")?.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
            ?: defaults[(login.hashCode() and 0x7fffffff) % defaults.size]
        val r = (base shr 16) and 0xFF
        val g = (base shr 8) and 0xFF
        val b = base and 0xFF
        val lum = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255
        if (lum >= 0.35) return base
        // Blend dark colors toward white so they stay legible on the dark chat background.
        fun lift(c: Int) = (c + (255 - c) * 0.45).toInt()
        return (0xFF shl 24) or (lift(r) shl 16) or (lift(g) shl 8) or lift(b)
    }
}
