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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.ttvclient.api.FollowedChannel
import io.github.ttvclient.api.LiveChannel
import io.github.ttvclient.app.following.FollowingViewModel
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private val Grayscale = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/**
 * Followed channels. Offline channels sit in a left rail as avatars only (like Twitch's sidebar);
 * live channels fill the main area as preview cards. OK opens the player.
 */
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
    val railIndex = following?.offline?.indexOfFirst { it.login == target } ?: -1
    val rail = rememberLazyListState(initialFirstVisibleItemIndex = (railIndex - 3).coerceAtLeast(0))
    val cardFocus = remember { FocusRequester() }
    val refreshFocus = remember { FocusRequester() }
    // Put focus back on the channel the user opened (or the first one) once everything is laid out.
    LaunchedEffect(following != null) {
        withFrameNanos { }
        if (following == null || runCatching { cardFocus.requestFocus() }.isFailure) {
            runCatching { refreshFocus.requestFocus() }
        }
    }

    // Name of the focused offline avatar, shown in the header since the rail has no labels.
    var railFocused by remember { mutableStateOf<String?>(null) }

    fun Modifier.channel(login: String) = this
        .then(if (login == target) Modifier.focusRequester(cardFocus) else Modifier)
        .onFocusChanged { if (it.isFocused) vm.lastFocused = login }

    Row(Modifier.fillMaxSize().background(Bg)) {
        if (!following?.offline.isNullOrEmpty()) {
            OfflineRail(
                channels = following!!.offline,
                state = rail,
                itemModifier = { c ->
                    Modifier.channel(c.login).onFocusChanged {
                        if (it.isFocused) railFocused = c.displayName
                        else if (railFocused == c.displayName) railFocused = null
                    }
                },
                onOpen = onOpen,
            )
        }

        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 32.dp, end = 48.dp, top = 27.dp)) {
            Header(
                login = login,
                loading = ui.loading,
                liveCount = following?.live?.size,
                focusedOffline = railFocused,
                onRefresh = vm::refresh,
                onSignOut = vm::signOut,
                refreshFocus = refreshFocus,
            )
            Spacer(Modifier.height(20.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                // Room for the focused card to grow without clipping; bottom keeps clear of overscan.
                contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                ui.error?.let { error ->
                    fullRow("error") { Text("No se pudo cargar la lista: $error", color = Signal, fontSize = 16.sp) }
                }
                when {
                    following == null -> if (ui.loading) fullRow("loading") {
                        Text("Cargando canales…", color = Muted, fontSize = 18.sp)
                    }
                    following.live.isEmpty() -> fullRow("live-empty") { EmptyState() }
                    else -> items(following.live, key = { "live-${it.userId}" }) { c ->
                        LiveCard(c, ui.loadedAt, Modifier.channel(c.login)) { onOpen(c.login) }
                    }
                }
            }
        }
    }
}

private fun LazyGridScope.fullRow(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
private fun OfflineRail(
    channels: List<FollowedChannel>,
    state: androidx.compose.foundation.lazy.LazyListState,
    itemModifier: (FollowedChannel) -> Modifier,
    onOpen: (String) -> Unit,
) {
    Column(
        Modifier.width(106.dp).fillMaxHeight().background(Panel).padding(top = 27.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Caps("Off · ${channels.size}", Muted, 12.sp)
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            items(channels, key = { "off-${it.userId}" }) { c ->
                RailAvatar(c, itemModifier(c)) { onOpen(c.login) }
            }
        }
    }
}

@Composable
private fun RailAvatar(c: FollowedChannel, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier.size(53.dp).onFocusChanged { focused = it.isFocused },
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = PanelRaised,
            focusedContainerColor = PanelRaised,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(3.dp, Ink), inset = 0.dp, shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.15f),
    ) {
        AsyncImage(
            model = c.profileImageUrl,
            contentDescription = c.displayName,
            modifier = Modifier.fillMaxSize().clip(CircleShape).alpha(if (focused) 1f else 0.7f),
            contentScale = ContentScale.Crop,
            // Offline reads as desaturated; colour comes back on focus.
            colorFilter = if (focused) null else Grayscale,
        )
    }
}

@Composable
private fun Header(
    login: String,
    loading: Boolean,
    liveCount: Int?,
    focusedOffline: String?,
    onRefresh: () -> Unit,
    onSignOut: () -> Unit,
    refreshFocus: FocusRequester,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caps("Siguiendo", Ink, 30.sp)
                if (liveCount != null && liveCount > 0) {
                    Spacer(Modifier.width(16.dp))
                    LiveTag("En vivo · $liveCount")
                }
            }
            val sub = when {
                focusedOffline != null -> "$focusedOffline · sin conexión"
                loading -> "@$login · actualizando…"
                else -> "@$login"
            }
            Text(
                sub,
                color = if (focusedOffline != null) Ink else Muted,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HeaderButton("Actualizar", onRefresh, Modifier.focusRequester(refreshFocus))
        Spacer(Modifier.width(10.dp))
        HeaderButton("Cerrar sesión", onSignOut)
    }
}

@Composable
private fun HeaderButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        shape = ButtonDefaults.shape(RoundedCornerShape(4.dp)),
        colors = ButtonDefaults.colors(
            containerColor = Panel,
            contentColor = Ink,
            focusedContainerColor = Ink,
            focusedContentColor = Bg,
        ),
        scale = ButtonDefaults.scale(focusedScale = 1.05f),
    ) {
        Caps(label, Color.Unspecified, 14.sp)
    }
}

@Composable
private fun LiveCard(c: LiveChannel, loadedAt: Long, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Card(
        onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        shape = CardDefaults.shape(RoundedCornerShape(4.dp)),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = PanelRaised),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Ink), shape = RoundedCornerShape(4.dp))),
        scale = CardDefaults.scale(focusedScale = 1.06f),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            AsyncImage(
                // Twitch refreshes previews every few minutes; a new query per load fetches the current one.
                model = c.thumbnail(440, 248) + "?t=${loadedAt / 60_000}",
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            LiveTag("En vivo", Modifier.align(Alignment.TopStart).padding(8.dp))
            Text(
                viewers(c.viewerCount),
                Modifier.align(Alignment.BottomStart).padding(8.dp)
                    .background(Color(0xCC111216), RoundedCornerShape(2.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                color = Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        // Lower third: name and game always; title and on-air clock when focused.
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caps(c.displayName, Ink, 18.sp, Modifier.weight(1f, fill = false))
                if (focused) {
                    Spacer(Modifier.width(10.dp))
                    OnAirClock(c.startedAt)
                }
            }
            Text(c.gameName, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (focused) {
                Text(c.title, color = Ink, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun OnAirClock(startedAt: String) {
    val start = remember(startedAt) { parseUtc(startedAt) } ?: return
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(start) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val s = ((now - start) / 1000).coerceAtLeast(0)
    Text(
        String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60),
        color = Muted, fontSize = 14.sp, fontFamily = Display,
    )
}

@Composable
private fun EmptyState() {
    Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Caps("Directo", Ink.copy(alpha = 0.12f), 96.sp)
        Text("Ninguno de los canales que sigues está en vivo ahora.", color = Muted, fontSize = 16.sp)
    }
}

@Composable
private fun LiveTag(text: String, modifier: Modifier = Modifier) {
    Caps(
        text, Ink, 12.sp,
        modifier.background(Signal, RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
private fun Caps(text: String, color: Color, size: TextUnit, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(Locale("es")),
        modifier,
        color = color,
        fontSize = size,
        fontFamily = Display,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.04.sp * size.value,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private fun parseUtc(iso: String): Long? = runCatching {
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .parse(iso)?.time
}.getOrNull()

private fun viewers(n: Int): String = when {
    n >= 1_000 -> String.format(Locale("es"), "%.1f mil espectadores", n / 1000f)
    n == 1 -> "1 espectador"
    else -> "$n espectadores"
}
