package io.github.ttvclient.app

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.ttvclient.chat.YouTubeChat
import io.github.ttvclient.chat.YouTubeEvent
import io.github.ttvclient.chat.ActivityUpdate
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.update
import io.github.ttvclient.chat.ChannelActivity
import io.github.ttvclient.chat.PredictionStatus
import io.github.ttvclient.chat.apply
import io.github.ttvclient.chat.ChatEvent
import io.github.ttvclient.chat.ChatLinks
import io.github.ttvclient.chat.ChatMessage
import io.github.ttvclient.chat.PinnedMessage
import io.github.ttvclient.chat.TwitchChatClient
import io.github.ttvclient.chat.TwitchEmoteRange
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
import android.util.Log
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

@Immutable
data class UiMessage(
    val id: String,
    val userId: String?,
    val name: String,
    val badges: List<Emote> = emptyList(),
    val nameColor: Int,
    val isAction: Boolean,
    val segments: List<Segment>,
    val gifUrls: List<String> = emptyList(),
    val previewUrl: String? = null,
    val highlight: UiHighlight? = null,
    /** What it takes to tokenize the text again once more emotes are known; null for messages that never need it. */
    val raw: RawText? = null,
)

/** [originId] and [foreignId] are the Shared Chat rooms that pick the emote map, as when the message arrived. */
@Immutable
data class RawText(val text: String, val twitchEmotes: List<TwitchEmoteRange>, val originId: String?, val foreignId: String?)

data class SourceChannel(val name: String, val avatarUrl: String?)

@Immutable
data class UiPin(val line: UiMessage, val author: String, val authorColor: Int, val preview: String, val pinnedBy: String?)

class ChatViewModel(
    val channel: String,
    private val events: Flow<ChatEvent>,
    private val emotes: EmoteRepository,
    private val badges: BadgeRepository,
    private val activityFeed: ((roomId: String) -> Flow<ActivityUpdate>)? = null,
    private val pins: ((roomId: String) -> Flow<PinnedMessage?>)? = null,
    private val sourceChannel: (suspend (roomId: String) -> SourceChannel?)? = null,
    /** Sends [text] to the room as the signed-in user; null when this chat can't send (VOD, signed out, no scope). */
    private val sender: (suspend (roomId: String, text: String) -> io.github.ttvclient.api.ChatSendResult)? = null,
    /** Mixes a YouTube channel's live chat into this one; null where that isn't offered (VOD). */
    private val youTubeFeed: ((handle: String) -> Flow<YouTubeEvent>)? = null,
    linkedYouTube: String? = null,
    private val saveYouTube: (handle: String?) -> Unit = {},
) : ViewModel() {

    val canLinkYouTube: Boolean get() = youTubeFeed != null

    private val _youTube = MutableStateFlow(linkedYouTube)
    /** The linked YouTube `@handle`, or null. */
    val youTube: StateFlow<String?> = _youTube.asStateFlow()
    private var youTubeJob: Job? = null

    /** Links what the viewer typed, or unlinks with null. */
    fun linkYouTube(input: String?) {
        val handle = input?.let { YouTubeChat.handle(it) ?: run { _sendStatus.value = t(R.string.yt_invalid); return } }
        saveYouTube(handle)
        _youTube.value = handle
        followYouTube(handle)
    }

    private fun followYouTube(handle: String?) {
        val previous = youTubeJob
        val feed = youTubeFeed ?: return
        youTubeJob = viewModelScope.launch(Dispatchers.Default) {
            previous?.cancelAndJoin()
            if (previous != null) removals.add { m: UiMessage -> m.fromYouTube }
            if (handle == null) return@launch
            feed(handle).collect { ev ->
                when (ev) {
                    YouTubeEvent.Live -> _sendStatus.value = t(R.string.yt_connected)
                    YouTubeEvent.Offline -> _sendStatus.value = t(R.string.yt_not_live, handle)
                    YouTubeEvent.Failed -> _sendStatus.value = t(R.string.yt_read_failed)
                    is YouTubeEvent.Message -> {
                        counter.incrementAndGet()
                        incoming += Held(ev.toUi(emotes.map.value), 0)
                    }
                    is YouTubeEvent.Deleted -> removals.add { m: UiMessage -> m.id == YOUTUBE + ev.id }
                    is YouTubeEvent.AuthorRemoved -> removals.add { m: UiMessage -> m.userId == YOUTUBE + ev.authorId }
                }
            }
        }
    }

    private fun YouTubeEvent.Message.toUi(map: EmoteMap) = UiMessage(
        id = YOUTUBE + id,
        userId = YOUTUBE + authorId,
        name = author,
        // Same slot and shape as a Shared Chat source avatar.
        badges = listOf(BadgeImage("source:youtube", "YouTube", listOf("file:///android_asset/youtube.svg")).asEmote),
        nameColor = NameColors.readable(null, authorId),
        isAction = false,
        segments = MessageTokenizer.tokenize(text, emptyList(), map),
    )

    private val UiMessage.fromYouTube: Boolean get() = userId?.startsWith(YOUTUBE) == true

    val canSend: Boolean get() = sender != null

    private val roomId = MutableStateFlow<String?>(null)

    private val _sendStatus = MutableStateFlow<String?>(null)
    /** Last send outcome for a toast: null while idle; cleared by [clearSendStatus]. */
    val sendStatus: StateFlow<String?> = _sendStatus.asStateFlow()
    fun clearSendStatus() { _sendStatus.value = null }

    private val _recent = MutableStateFlow<List<String>>(emptyList())
    /** Emote codes sent this session, newest first: the picker lists them before the rest. */
    val recent: StateFlow<List<String>> = _recent.asStateFlow()

    fun send(text: String) {
        val post = sender ?: return
        _recent.update { (listOf(text) + it.filter { c -> c != text }).take(MAX_RECENT) }
        val room = roomId.value ?: run { _sendStatus.value = t(R.string.chat_not_ready); return }
        viewModelScope.launch(Dispatchers.IO) {
            _sendStatus.value = runCatching { post(room, text) }.fold(
                { if (it.sent) t(R.string.chat_sent, text) else t(R.string.chat_not_sent, it.dropReason ?: t(R.string.chat_rejected)) },
                { t(R.string.chat_send_failed, it.message.orEmpty()) },
            )
        }
    }

    private val _sharedChat = MutableStateFlow<List<SourceChannel>?>(null)
    /** Shared Chat participants seen so far, this room first; null when the chat isn't shared. */
    val sharedChat: StateFlow<List<SourceChannel>?> = _sharedChat.asStateFlow()

    private val _messages = MutableStateFlow<List<UiMessage>>(emptyList())
    val messages: StateFlow<List<UiMessage>> = _messages.asStateFlow()

    private val _status = MutableStateFlow("connecting")
    val status: StateFlow<String> = _status.asStateFlow()

    val emoteMap: StateFlow<EmoteMap> = emotes.map
    val providerResults: StateFlow<List<ProviderResult>> = emotes.results

    private val _messagesPerSecond = MutableStateFlow(0)
    val messagesPerSecond: StateFlow<Int> = _messagesPerSecond.asStateFlow()

    private val _activity = MutableStateFlow(ChannelActivity())
    private var activityJob: Job? = null
    val activity: StateFlow<ChannelActivity> = _activity.asStateFlow()

    private val rawPin = MutableStateFlow<PinnedMessage?>(null)
    private var pinJob: Job? = null
    /** The pin the viewer dismissed; a different pin shows again. */
    private val dismissedPin = MutableStateFlow<PinnedMessage?>(null)
    val pinHidden: StateFlow<Boolean> = combine(rawPin, dismissedPin) { p, d -> p != null && p == d }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setPinHidden(hidden: Boolean) { dismissedPin.value = if (hidden) rawPin.value else null }
    val pin: StateFlow<UiPin?> = combine(rawPin, emotes.map) { p, map -> p?.toUi(map) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /**
     * How long to hold a message sent at the given Twitch time so it shows when the video reaches that
     * moment; set by the live player, null elsewhere (chat-only, VODs). Read off the main thread.
     */
    @Volatile var holdFor: ((sentAtMs: Long) -> Long)? = null

    private class Held(val message: UiMessage, val showAtMs: Long)

    private val incoming = ConcurrentLinkedQueue<Held>()
    private val removals = ConcurrentLinkedQueue<(UiMessage) -> Boolean>()
    private val counter = AtomicInteger()

    // Declared before init: flushLoop starts there on another thread and reads it straight away.
    private val sharedVersion = AtomicInteger()

    init {
        viewModelScope.launch(Dispatchers.IO) { emotes.loadGlobal() }
        viewModelScope.launch(Dispatchers.IO) { badges.loadGlobal() }
        viewModelScope.launch(Dispatchers.Default) { collectChat() }
        viewModelScope.launch(Dispatchers.Default) { flushLoop() }
        followYouTube(_youTube.value)
        viewModelScope.launch {
            while (true) {
                delay(1_000)
                _messagesPerSecond.value = counter.getAndSet(0)
            }
        }
    }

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
                    PredictionStatus.LOCKED -> LOCKED_MS
                    PredictionStatus.CANCELED -> return
                }
                viewModelScope.launch {
                    delay(wait.coerceAtLeast(0))
                    _activity.update {
                        if (p.status == PredictionStatus.LOCKED) it.hideLocked(p.id)
                        else if (it.prediction?.let { x -> x.id == p.id && x.status == p.status } == true) it.copy(prediction = null)
                        else it
                    }
                }
            }
            is ActivityUpdate.TrainUpdate -> {
                val t = u.train
                val wait = if (t.ended) RESULT_MS else (t.expiresAtMs?.let { it - System.currentTimeMillis() + OVERDUE_MS } ?: return)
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
                    roomId.value = ev.roomId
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
                    val foreignId = ev.message.sourceRoomId.takeIf { sourceChannel != null }
                    // In a shared session this room's own messages are marked too, as Twitch does.
                    val originId = if (ev.message.inSharedChat && sourceChannel != null) foreignId ?: ev.message.roomId else null
                    val source = originId?.let { sourceOf(it) }
                    if (originId == null) _sharedChat.value = null else _sharedChat.update { seen ->
                        val list = seen.orEmpty()
                        if (source == null || source in list) list
                        else if (foreignId == null) listOf(source) + list else list + source
                    }
                    val ui = ev.message.toUi(mapFor(originId, foreignId), foreignId?.let { badges.sourceMap(it) } ?: badges.map.value, source, originId, foreignId)
                    if (ui.segments.isNotEmpty() || ui.gifUrls.isNotEmpty() || ui.highlight != null) {
                        val hold = holdFor?.invoke(ev.message.timestampMs) ?: 0
                        if (BuildConfig.DEBUG) Log.i("ChatSync", "irc_delay_ms=${System.currentTimeMillis() - ev.message.timestampMs} hold_ms=$hold")
                        incoming += Held(ui, System.currentTimeMillis() + hold)
                    }
                }
                is ChatEvent.ClearChat -> {
                    val target = ev.userId
                    removals.add { m: UiMessage -> if (target == null) !m.fromYouTube else m.userId == target }
                }
                is ChatEvent.ClearMessage -> removals.add { m: UiMessage -> m.id == ev.messageId }
                is ChatEvent.Notice -> Unit
            }
        }
    }

    private suspend fun flushLoop() {
        val buffer = ArrayDeque<UiMessage>(MAX_MESSAGES + 64)
        var lastMap = emotes.map.value
        var lastShared = sharedVersion.get()
        while (true) {
            delay(FLUSH_INTERVAL_MS)
            var changed = false
            while (true) {
                val pred = removals.poll() ?: break
                changed = buffer.removeAll(pred) || changed
            }
            // In arrival order: a message that is not due yet holds back the ones behind it.
            val now = System.currentTimeMillis()
            while (true) {
                val next = incoming.peek() ?: break
                if (next.showAtMs > now) break
                buffer.addLast(incoming.poll().message)
                changed = true
            }
            while (buffer.size > MAX_MESSAGES) buffer.removeFirst()
            val map = emotes.map.value
            val shared = sharedVersion.get()
            if (map !== lastMap || shared != lastShared) {
                lastMap = map
                lastShared = shared
                for (i in buffer.indices) {
                    val m = buffer[i]
                    val r = m.raw ?: continue
                    val segments = MessageTokenizer.tokenize(r.text, r.twitchEmotes, mapFor(r.originId, r.foreignId)).trimBlankText()
                    if (segments != m.segments) {
                        buffer[i] = m.copy(segments = segments)
                        changed = true
                    }
                }
            }
            if (changed) _messages.value = buffer.toList()
        }
    }

    private val sources = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<SourceChannel?>>()

    /** Channel emotes of the other Shared Chat participants, by room id. */
    private val sharedEmotes = java.util.concurrent.ConcurrentHashMap<String, Map<String, Emote>>()

    private fun mapFor(originId: String?, foreignId: String?): EmoteMap {
        val current = emotes.map.value
        return if (originId == null) current else current.shared(foreignId?.let { sharedEmotes[it] }, sharedEmotes.values)
    }

    private suspend fun sourceOf(roomId: String): SourceChannel? {
        val lookup = sourceChannel ?: return null
        val d = sources.computeIfAbsent(roomId) {
            CompletableDeferred<SourceChannel?>().also { d ->
                viewModelScope.launch(Dispatchers.IO) {
                    val badgesJob = launch { badges.loadSource(roomId) }
                    val emotesJob = launch { if (roomId != this@ChatViewModel.roomId.value) { sharedEmotes[roomId] = emotes.fetchChannel(roomId); sharedVersion.incrementAndGet() } }
                    val found = runCatching { lookup(roomId) }.getOrNull()
                    badgesJob.join()
                    emotesJob.join()
                    d.complete(found)
                }
            }
        }
        return if (d.isCompleted) d.getCompleted() else withTimeoutOrNull(SOURCE_WAIT_MS) { d.await() }
    }

    private fun ChatMessage.toUi(map: EmoteMap, badgeMap: BadgeMap, source: SourceChannel? = null, originId: String? = null, foreignId: String? = null): UiMessage {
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
            badges = (listOfNotNull(source?.avatarUrl?.let { BadgeImage("source:$originId", source.name, listOf(it)) }) +
                badgeMap.resolve((if (sourceRoomId != null) sourceBadges.ifEmpty { this.badges } else this.badges).map { "${it.setId}/${it.version}" }) +
                this@ChatViewModel.badges.extraFor(userId)).map { it.asEmote },
            nameColor = NameColors.readable(color, login),
            isAction = isAction,
            segments = MessageTokenizer.tokenize(shown, twitchEmotes, map).trimBlankText(),
            gifUrls = gifs.map { it.url },
            previewUrl = if (gifs.isEmpty()) ChatLinks.find(text).firstOrNull()?.url else null,
            highlight = ChatHighlights.describe(this),
            raw = RawText(shown, twitchEmotes, originId, foreignId),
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
        private const val MAX_RECENT = 5
        private const val YOUTUBE = "yt:"
        private const val SOURCE_WAIT_MS = 1_500L
        private const val RESULT_MS = 20_000L
        private const val OVERDUE_MS = 30_000L
        private const val LOCKED_MS = 30_000L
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
        fun lift(c: Int) = (c + (255 - c) * 0.45).toInt()
        return (0xFF shl 24) or (lift(r) shl 16) or (lift(g) shl 8) or lift(b)
    }
}
