package io.github.ttvclient.app.ui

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
import io.github.ttvclient.app.channel.ChannelRef
import io.github.ttvclient.app.channel.ChannelViewModel
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * A channel's page: header with "watch live" while it is on air, then its videos as a grid,
 * newest first. OK on a video opens it with the chat replay.
 */
@Composable
fun ChannelScreen(
    vm: ChannelViewModel,
    channel: ChannelRef,
    onWatchLive: () -> Unit,
    onOpenVideo: (Video) -> Unit,
) {
    LaunchedEffect(channel.userId) { vm.show(channel) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    // Read when the screen (re)enters composition, so coming back from a VOD shows the new position.
    val progress = (androidx.compose.ui.platform.LocalContext.current.applicationContext as io.github.ttvclient.app.TtvApp).vodProgress
    val target = vm.lastFocused
        ?: if (ui.live != null) ChannelViewModel.LIVE_KEY else ui.videos.firstOrNull()?.id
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
        ChannelHeader(channel, ui.live, ui.videos.size.takeIf { !ui.loading })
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
                        Text("No se pudieron cargar los videos: $error", color = Signal, fontSize = 16.sp)
                        Spacer(Modifier.width(16.dp))
                        PlainButton("Reintentar", { vm.retry() }, Modifier.focusRequester(fallbackFocus))
                    }
                }
                ui.videos.isEmpty() -> item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "Este canal no tiene videos guardados.",
                        color = Muted, fontSize = 16.sp,
                        modifier = Modifier.padding(top = 48.dp),
                    )
                }
                else -> items(ui.videos, key = { it.id }) { v ->
                    VideoCard(v, progress.get(v.id)?.fraction ?: 0f, Modifier.focusKey(v.id)) { onOpenVideo(v) }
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
                    LiveTag("En vivo")
                }
            }
            Text(
                if (count == null) "@${channel.login}" else "@${channel.login} · ${videoCount(count)}",
                color = Muted, fontSize = 15.sp, maxLines = 1,
            )
        }
    }
}

/** Full-width card at the top while the channel is on air; OK opens the live player. */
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
                    LiveTag("En vivo")
                    Spacer(Modifier.width(10.dp))
                    Caps("Ver ahora", Ink, 18.sp)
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
            // Still-recording broadcasts have no thumbnail yet.
            v.thumbnail(320, 180)?.let {
                AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            typeLabel(v.type)?.let { Badge(it, Modifier.align(Alignment.TopStart).padding(8.dp)) }
            Badge(duration(v.durationSec), Modifier.align(Alignment.BottomEnd).padding(8.dp))
            // Resume marker: how much of it you've seen, flush along the bottom edge.
            if (watched > 0f) Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x99000000)),
            ) { Box(Modifier.fillMaxWidth(watched.coerceAtLeast(0.04f)).fillMaxHeight().background(Focus)) }
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                v.title.ifBlank { "Sin título" },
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
    "highlight" -> "Destacado"
    "upload" -> "Subido"
    else -> null // past broadcasts are the norm; no tag
}

internal fun duration(sec: Int): String =
    if (sec >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60)
    else String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60)

private fun videoCount(n: Int) = if (n == 1) "1 video" else "$n videos"

private fun views(n: Int): String = when {
    n >= 1_000_000 -> String.format(Locale("es"), "%.1f M vistas", n / 1_000_000f)
    n >= 1_000 -> String.format(Locale("es"), "%.1f mil vistas", n / 1000f)
    n == 1 -> "1 vista"
    else -> "$n vistas"
}

private fun ago(iso: String): String {
    val t = runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(iso)?.time
    }.getOrNull() ?: return ""
    val h = (System.currentTimeMillis() - t) / 3_600_000
    val d = h / 24
    return when {
        h < 1 -> "hace un momento"
        h < 24 -> if (h == 1L) "hace 1 hora" else "hace $h horas"
        d < 30 -> if (d == 1L) "ayer" else "hace $d días"
        d < 365 -> if (d / 30 == 1L) "hace 1 mes" else "hace ${d / 30} meses"
        else -> if (d / 365 == 1L) "hace 1 año" else "hace ${d / 365} años"
    }
}
