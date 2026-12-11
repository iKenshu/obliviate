package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import io.github.ttvclient.app.tp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.ttvclient.api.LiveChannel
import io.github.ttvclient.api.Video
import io.github.ttvclient.app.AppSettings
import io.github.ttvclient.app.channel.ChannelRef
import io.github.ttvclient.app.channel.ChannelViewModel
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Composable
fun ChannelScreen(
    vm: ChannelViewModel,
    channel: ChannelRef,
    onWatchLive: () -> Unit,
    onOpenVideo: (Video) -> Unit,
    onOpenClip: (Video) -> Unit,
    settings: AppSettings,
) {
    LaunchedEffect(channel.userId) { vm.show(channel) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val progress = (androidx.compose.ui.platform.LocalContext.current.applicationContext as io.github.ttvclient.app.TtvApp).vodProgress
    var muted by remember(channel.userId) { mutableStateOf(settings.isMuted(channel.userId)) }
    val shown = if (vm.showClips) ui.clips.orEmpty() else ui.videos
    val target = vm.lastFocused
        ?: if (ui.live != null) ChannelViewModel.LIVE_KEY else shown.firstOrNull()?.id
    val focus = remember { FocusRequester() }
    val fallbackFocus = remember { FocusRequester() }
    LaunchedEffect(ui.loading) {
        if (ui.loading) return@LaunchedEffect
        withFrameNanos { }
        if (runCatching { focus.requestFocus() }.isFailure) runCatching { fallbackFocus.requestFocus() }
    }

    fun Modifier.focusKey(key: String) = this
        .then(if (key == target) Modifier.focusRequester(focus) else Modifier)
        .onFocusChanged { if (it.isFocused) vm.lastFocused = key }

    Column(Modifier.fillMaxSize().background(Bg).padding(start = 48.dp, end = 48.dp, top = 27.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { ChannelHeader(channel, ui.live, ui.videos.size.takeIf { !ui.loading }) }
            PlainButton(
                t(if (vm.showClips) R.string.show_videos else R.string.show_clips),
                { vm.showClips = !vm.showClips; vm.lastFocused = null },
                // Takes the focus on a channel with nothing to open; Retry takes it after an error.
                if (ui.error == null) Modifier.focusRequester(fallbackFocus) else Modifier,
            )
            Spacer(Modifier.width(12.dp))
            PlainButton(t(if (muted) R.string.alerts_off else R.string.alerts_on), {
                muted = !muted
                settings.setMuted(channel.userId, muted)
            })
        }
        Spacer(Modifier.height(16.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp, start = 4.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            ui.live?.let { live ->
                item(key = "live", span = { GridItemSpan(maxLineSpan) }) {
                    LiveBanner(live, Modifier.focusKey(ChannelViewModel.LIVE_KEY), onWatchLive)
                }
            }
            val error = ui.error
            when {
                ui.loading -> item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                    SkeletonGrid(columns = 4, rows = 2, hGap = 20.dp, vGap = 24.dp, thumbAspect = 16f / 9f, radius = 4.dp, modifier = Modifier.height(420.dp))
                }
                error != null -> item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t(R.string.videos_load_failed, error), color = Signal, fontSize = 16.sp)
                        Spacer(Modifier.width(16.dp))
                        PlainButton(t(R.string.retry), { vm.retry() }, Modifier.focusRequester(fallbackFocus))
                    }
                }
                shown.isEmpty() -> item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        t(if (!vm.showClips) R.string.no_videos else if (ui.clips == null) R.string.clips_load_failed else R.string.no_clips),
                        color = Muted, fontSize = 16.sp,
                        modifier = Modifier.padding(top = 48.dp),
                    )
                }
                else -> items(shown, key = { it.id }) { v ->
                    VideoCard(v, progress.get(v.id)?.fraction ?: 0f, Modifier.focusKey(v.id)) {
                        if (vm.showClips) onOpenClip(v) else onOpenVideo(v)
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelHeader(channel: ChannelRef, live: LiveChannel?, count: Int?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(PanelRaised), contentAlignment = Alignment.Center) {
            if (channel.profileImageUrl != null) {
                AsyncImage(channel.profileImageUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Caps(channel.displayName.take(1), Ink, 24.sp)
            }
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caps(channel.displayName, Ink, 30.sp)
                if (live != null) {
                    Spacer(Modifier.width(14.dp))
                    LiveTag(t(R.string.live))
                }
            }
            Text(
                if (count == null) "@${channel.login}" else "@${channel.login} · ${videoCount(count)}",
                color = Muted, fontSize = 15.sp, maxLines = 1,
            )
        }
    }
}

@Composable
private fun LiveBanner(live: LiveChannel, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(120.dp),
        shape = CardDefaults.shape(RoundedCornerShape(4.dp)),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = PanelRaised),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Focus), shape = RoundedCornerShape(4.dp))),
        scale = CardDefaults.scale(focusedScale = 1.02f),
    ) {
        Row(Modifier.fillMaxSize()) {
            AsyncImage(
                live.thumbnail(320, 180),
                null,
                Modifier.fillMaxHeight().aspectRatio(16f / 9f).background(Color.Black),
                contentScale = ContentScale.Crop,
            )
            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveTag(t(R.string.live))
                    Spacer(Modifier.width(10.dp))
                    Caps(t(R.string.watch_now), Ink, 18.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text(live.title, color = Ink, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(live.gameName, color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun VideoCard(v: Video, watched: Float, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = CardDefaults.shape(RoundedCornerShape(4.dp)),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = PanelRaised),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Focus), shape = RoundedCornerShape(4.dp))),
        scale = CardDefaults.scale(focusedScale = 1.06f),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            v.thumbnail(320, 180)?.let {
                AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            typeLabel(v.type)?.let { Badge(it, Modifier.align(Alignment.TopStart).padding(8.dp)) }
            Badge(duration(v.durationSec), Modifier.align(Alignment.BottomEnd).padding(8.dp))
            if (watched > 0f) Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x99000000)),
            ) { Box(Modifier.fillMaxWidth(watched.coerceAtLeast(0.04f)).fillMaxHeight().background(Focus)) }
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                v.title.ifBlank { t(R.string.untitled) },
                color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${ago(v.createdAt)} · ${views(v.viewCount)}",
                color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier) {
    Text(
        text,
        modifier.background(Color(0xCC111216), RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
        color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun PlainButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        shape = ButtonDefaults.shape(RoundedCornerShape(4.dp)),
        colors = ButtonDefaults.colors(
            containerColor = Panel, contentColor = Ink, focusedContainerColor = Focus, focusedContentColor = Bg,
        ),
    ) { Caps(label, Color.Unspecified, 14.sp) }
}

private fun typeLabel(type: String): String? = when (type) {
    "highlight" -> t(R.string.video_type_highlight)
    "upload" -> t(R.string.video_type_upload)
    else -> null
}

internal fun duration(sec: Int): String =
    if (sec >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60)
    else String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60)

private fun videoCount(n: Int) = tp(R.plurals.videos_count, n)

private fun views(n: Int): String = when {
    n >= 1_000_000 -> t(R.string.views_millions, n / 1_000_000f)
    n >= 1_000 -> t(R.string.views_thousands, n / 1000f)
    else -> tp(R.plurals.views_count, n)
}

private fun ago(iso: String): String {
    val created = runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(iso)?.time
    }.getOrNull() ?: return ""
    val h = (System.currentTimeMillis() - created) / 3_600_000
    val d = h / 24
    return when {
        h < 1 -> t(R.string.ago_now)
        h < 24 -> tp(R.plurals.ago_hours, h.toInt())
        d < 30 -> if (d == 1L) t(R.string.ago_yesterday) else tp(R.plurals.ago_days, d.toInt())
        d < 365 -> tp(R.plurals.ago_months, (d / 30).toInt())
        else -> tp(R.plurals.ago_years, (d / 365).toInt())
    }
}
