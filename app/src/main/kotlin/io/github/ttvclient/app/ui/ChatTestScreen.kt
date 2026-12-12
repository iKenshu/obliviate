package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import coil3.compose.AsyncImage
import io.github.ttvclient.app.player.ChatSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.text.font.FontWeight
import androidx.tv.material3.Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.github.ttvclient.app.ChatViewModel
import io.github.ttvclient.app.image.AnimationBudget
import io.github.ttvclient.app.image.EmoteImage
import io.github.ttvclient.app.perf.PerfSample
import io.github.ttvclient.emotes.Emote
import io.github.ttvclient.emotes.EmoteProvider
import io.github.ttvclient.emotes.ProviderResult

private val Accent = Color(0xFF9147FF)

private enum class EmoteFilter(val label: String) { ALL("All"), SEVENTV("7TV"), BTTV("BTTV"), FFZ("FFZ"), ZERO_WIDTH("Zero-width") }

@Composable
fun ChatTestScreen(
    vm: ChatViewModel,
    perf: PerfSample,
    chatBudget: AnimationBudget,
    gridBudget: AnimationBudget,
) {
    val messages by vm.messages.collectAsStateWithLifecycle()
    val status by vm.status.collectAsStateWithLifecycle()
    val map by vm.emoteMap.collectAsStateWithLifecycle()
    val results by vm.providerResults.collectAsStateWithLifecycle()
    val mps by vm.messagesPerSecond.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .padding(horizontal = 32.dp, vertical = 20.dp),
    ) {
        Header(vm.channel, status, perf, mps, chatBudget, gridBudget)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            EmotePanel(map.all, results, gridBudget, Modifier.weight(0.42f).fillMaxHeight())
            ChatPanel(messages, chatBudget, Modifier.weight(0.58f).fillMaxHeight())
        }
    }
}

@Composable
private fun Header(
    channel: String,
    status: String,
    perf: PerfSample,
    mps: Int,
    chatBudget: AnimationBudget,
    gridBudget: AnimationBudget,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("#$channel", color = Color.White, fontSize = 22.sp)
        Spacer(Modifier.width(12.dp))
        Text(status, color = if (status == "joined") Color(0xFF00F593) else Color(0xFFFFB31A), fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        Text(
            "CPU %.0f%% (/%d cores)  PSS %.0f MB  heap %.0f MB  native %.0f MB  %d fps  jank %d  msg/s %d  anim %d+%d".format(
                java.util.Locale.US,
                perf.cpuPercent, perf.cores, perf.pssMb, perf.javaHeapMb, perf.nativeHeapMb,
                perf.fps, perf.jankFrames, mps, chatBudget.active, gridBudget.active,
            ),
            color = Muted,
            fontSize = 13.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
internal fun ChatPanel(
    messages: List<io.github.ttvclient.app.UiMessage>,
    budget: AnimationBudget,
    modifier: Modifier,
    textScale: Float = 1f,
    pin: io.github.ttvclient.app.UiPin? = null,
    pinExpanded: Boolean = false,
    pinFocused: Boolean = false,
    activity: io.github.ttvclient.chat.ChannelActivity? = null,
    sharedChat: List<io.github.ttvclient.app.SourceChannel>? = null,
    /** Set when the chat floats over the video: bare shadowed lines that fade with age, no cards. */
    overlay: ChatSize? = null,
) {
    val listState = rememberLazyListState()
    // Keyed lazy lists keep the previous first item in place when items are inserted before it,
    // which pushed each new message below the visible edge. The chat can't be scrolled by hand
    // on TV, so pin it to the newest message on every batch; this is applied in the next measure.
    SideEffect { listState.requestScrollToItem(0) }
    val shown = remember(messages, overlay) {
        (if (overlay == ChatSize.COMPACT) messages.takeLast(COMPACT_FADE.size) else messages).asReversed()
    }
    Column(if (overlay == null) modifier.background(ChatBg) else modifier) {
        if (sharedChat != null) SharedChatHeader(sharedChat, textScale)
        if (pin != null) PinnedCard(pin, pinExpanded, pinFocused, budget, textScale, Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
        activity?.train?.let { TrainCard(it, textScale, Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) }
        activity?.prediction?.let { PredictionCard(it, textScale, Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) }
        activity?.poll?.let { PollCard(it, textScale, Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                reverseLayout = true,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(shown, key = { _, m -> m.id }, contentType = { _, _ -> 0 }) { i, m ->
                    val line = if (overlay == null) Modifier else Modifier.graphicsLayer {
                    alpha = if (overlay == ChatSize.COMPACT) COMPACT_FADE.getOrElse(i) { 0f } else (1f - (i - 7) * 0.15f).coerceIn(0.25f, 1f)
                    compositingStrategy = CompositingStrategy.ModulateAlpha // no offscreen buffer over video
                }
                    ChatLine(m, budget, line.padding(vertical = 3.dp), textScale, recent = i < budget.recent, shadow = overlay != null)
                }
            }
            if (messages.isEmpty()) {
                Text(t(R.string.chat_waiting), color = Muted, modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

private val COMPACT_FADE = floatArrayOf(1f, 1f, 0.85f, 0.65f, 0.45f, 0.28f)

@Composable
private fun SharedChatHeader(channels: List<io.github.ttvclient.app.SourceChannel>, textScale: Float) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)
            .background(PanelRaised, RoundedCornerShape(4.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        // Overlapped like Twitch's header; capped so a big session doesn't push the title out.
        Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
            channels.take(5).forEach {
                AsyncImage(it.avatarUrl, it.name, Modifier.size((20 * textScale).dp).clip(CircleShape), contentScale = ContentScale.Crop)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(t(R.string.chat_shared), color = Ink, fontWeight = FontWeight.Bold, fontSize = (14 * textScale).sp, maxLines = 1)
    }
}

@Composable
private fun PinnedCard(
    pin: io.github.ttvclient.app.UiPin,
    expanded: Boolean,
    focused: Boolean,
    budget: AnimationBudget,
    textScale: Float,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier
            .fillMaxWidth()
            .background(PanelRaised, shape)
            .border(2.dp, if (focused) Focus else Color.Transparent, shape)
            .animateContentSize(tween(160))
            .height(IntrinsicSize.Min),
    ) {
        if (expanded) Box(Modifier.width(3.dp).fillMaxHeight().background(Focus, RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp)))
        Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 9.dp)) {
            if (expanded) {
                ChatLine(pin.line, budget, Modifier.fillMaxWidth(), textScale, showName = false)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Pin, null, Modifier.size((13 * textScale).dp), tint = Muted)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        pin.author,
                        color = Color(pin.authorColor),
                        fontWeight = FontWeight.Bold,
                        fontSize = (13 * textScale).sp,
                        maxLines = 1,
                    )
                    if (pin.pinnedBy != null && !pin.pinnedBy.equals(pin.author, ignoreCase = true)) {
                        Text(
                            "  " + t(R.string.chat_pinned_by, pin.pinnedBy),
                            color = Muted,
                            fontSize = (13 * textScale).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Pin, null, Modifier.size((14 * textScale).dp), tint = Muted)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        pin.preview,
                        color = Ink,
                        fontSize = (15 * textScale).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun EmotePanel(all: List<Emote>, results: List<ProviderResult>, budget: AnimationBudget, modifier: Modifier) {
    var filter by rememberSaveable { mutableStateOf(EmoteFilter.ALL) }
    var selected by remember { mutableStateOf<Emote?>(null) }
    val firstChip = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstChip.requestFocus() } }

    val shown = remember(all, filter) {
        when (filter) {
            EmoteFilter.ALL -> all
            EmoteFilter.SEVENTV -> all.filter { it.provider == EmoteProvider.SEVENTV }
            EmoteFilter.BTTV -> all.filter { it.provider == EmoteProvider.BTTV }
            EmoteFilter.FFZ -> all.filter { it.provider == EmoteProvider.FFZ }
            EmoteFilter.ZERO_WIDTH -> all.filter { it.zeroWidth }
        }.sortedWith(compareBy({ it.scope }, { it.provider }, { it.code.lowercase() }))
    }

    Column(modifier.background(Panel, RoundedCornerShape(8.dp)).padding(12.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(EmoteFilter.entries, key = { it.name }) { f ->
                FilterChip(
                    selected = filter == f,
                    onClick = { filter = f },
                    modifier = if (f == EmoteFilter.ALL) Modifier.focusRequester(firstChip) else Modifier,
                ) { Text(f.label) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            results.sortedWith(compareBy({ it.scope }, { it.provider })).joinToString("  ") {
                "${it.provider}/${it.scope.name.lowercase()}: " + (it.error?.let { e -> "ERR $e" } ?: it.count.toString())
            }.ifEmpty { "loading emotes…" },
            color = Muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Text(
            selected?.let { "${it.code} · ${it.provider} ${it.scope.name.lowercase()} · ${if (it.animated) "animated" else "static"}${if (it.zeroWidth) " · zero-width" else ""}" }
                ?: "${shown.size} emotes · select one for details",
            color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(vertical = 6.dp),
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(92.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(shown, key = { "${it.provider}:${it.scope}:${it.id}:${it.code}" }, contentType = { 0 }) { e ->
                EmoteCell(e, budget, onClick = { selected = e })
            }
        }
    }
}

@Composable
private fun EmoteCell(emote: Emote, budget: AnimationBudget, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ClickableSurfaceDefaults.colors(containerColor = Bg, focusedContainerColor = Accent),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        modifier = Modifier.height(84.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize().padding(4.dp),
        ) {
            EmoteImage(emote, height = 40.dp, budget = budget)
            Spacer(Modifier.height(4.dp))
            Text(
                emote.code,
                style = MaterialTheme.typography.labelSmall,
                color = if (emote.zeroWidth) Color(0xFFFFB31A) else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
