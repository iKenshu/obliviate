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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.ttvclient.api.FollowedChannel
import io.github.ttvclient.api.LiveChannel
import io.github.ttvclient.app.following.FollowingViewModel
import java.util.Locale

private val LiveRed = Color(0xFFEB0400)
private val FocusedPanel = Color(0xFF2A2A30)

/** Followed channels: live ones first as preview cards, then the offline ones. OK opens the player. */
@Composable
fun FollowingScreen(vm: FollowingViewModel, login: String, onOpen: (String) -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleStartEffect(vm) {
        vm.start()
        onStopOrDispose { vm.stop() }
    }

    val grid = rememberLazyGridState(vm.scrollIndex, vm.scrollOffset)
    DisposableEffect(grid) {
        onDispose {
            vm.scrollIndex = grid.firstVisibleItemIndex
            vm.scrollOffset = grid.firstVisibleItemScrollOffset
        }
    }

    val following = ui.following
    val target = vm.lastFocused ?: following?.live?.firstOrNull()?.login ?: following?.offline?.firstOrNull()?.login
    val cardFocus = remember { FocusRequester() }
    val refreshFocus = remember { FocusRequester() }
    // Put focus back on the card the user opened (or the first one) once the list is laid out.
    LaunchedEffect(following != null) {
        withFrameNanos { }
        if (following == null || runCatching { cardFocus.requestFocus() }.isFailure) {
            runCatching { refreshFocus.requestFocus() }
        }
    }

    fun Modifier.card(channel: String) = this
        .then(if (channel == target) Modifier.focusRequester(cardFocus) else Modifier)
        .onFocusChanged { if (it.isFocused) vm.lastFocused = channel }

    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        state = grid,
        modifier = Modifier.fillMaxSize().background(Bg),
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 27.dp), // overscan-safe
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        fullRow("header") {
            Header(login, ui.loading, vm::refresh, vm::signOut, refreshFocus)
        }
        ui.error?.let { error ->
            fullRow("error") { Text("No se pudo cargar la lista: $error", color = LiveRed, fontSize = 16.sp) }
        }
        if (following == null) {
            if (ui.loading) fullRow("loading") { Text("Cargando canales…", color = Muted, fontSize = 18.sp) }
            return@LazyVerticalGrid
        }

        fullRow("live-title") { SectionTitle("En vivo", following.live.size) }
        if (following.live.isEmpty()) {
            fullRow("live-empty") { Text("Ninguno de los canales que sigues está en vivo ahora.", color = Muted, fontSize = 16.sp) }
        }
        items(following.live, key = { "live-${it.userId}" }) { c ->
            LiveCard(c, ui.loadedAt, Modifier.card(c.login)) { onOpen(c.login) }
        }

        if (following.offline.isNotEmpty()) {
            fullRow("offline-title") { SectionTitle("Sin conexión", following.offline.size) }
            items(following.offline, key = { "off-${it.userId}" }) { c ->
                OfflineCard(c, Modifier.card(c.login)) { onOpen(c.login) }
            }
        }
    }
}

private fun LazyGridScope.fullRow(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun Header(login: String, loading: Boolean, onRefresh: () -> Unit, onSignOut: () -> Unit, refreshFocus: FocusRequester) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Siguiendo", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text(if (loading) "@$login · actualizando…" else "@$login", color = Muted, fontSize = 15.sp)
        }
        Button(onClick = onRefresh, modifier = Modifier.focusRequester(refreshFocus)) { Text("Actualizar") }
        Spacer(Modifier.width(12.dp))
        OutlinedButton(onClick = onSignOut) { Text("Cerrar sesión") }
    }
}

@Composable
private fun SectionTitle(title: String, count: Int) {
    Text("$title · $count", Modifier.padding(top = 8.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun LiveCard(c: LiveChannel, loadedAt: Long, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = CardDefaults.shape(RoundedCornerShape(8.dp)),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = FocusedPanel),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(8.dp))),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            AsyncImage(
                // Twitch refreshes previews every few minutes; a new query per load fetches the current one.
                model = c.thumbnail(440, 248) + "?t=${loadedAt / 60_000}",
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            Badge("EN VIVO", LiveRed, Modifier.align(Alignment.TopStart).padding(8.dp))
            Badge(viewers(c.viewerCount), Color(0xCC000000), Modifier.align(Alignment.BottomStart).padding(8.dp))
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(c.displayName, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.title, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.gameName, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun OfflineCard(c: FollowedChannel, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = CardDefaults.shape(RoundedCornerShape(8.dp)),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = FocusedPanel),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = RoundedCornerShape(8.dp))),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = c.profileImageUrl,
                contentDescription = null,
                modifier = Modifier.size(44.dp).clip(CircleShape).background(Bg),
            )
            Spacer(Modifier.width(12.dp))
            Text(c.displayName, color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Badge(text: String, background: Color, modifier: Modifier) {
    Text(
        text,
        modifier.background(background, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
        color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
    )
}

private fun viewers(n: Int): String = when {
    n >= 1_000 -> String.format(Locale("es"), "%.1f mil espectadores", n / 1000f)
    n == 1 -> "1 espectador"
    else -> "$n espectadores"
}
