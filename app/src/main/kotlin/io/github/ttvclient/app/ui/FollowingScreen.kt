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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
import io.github.ttvclient.app.channel.ChannelRef
import io.github.ttvclient.app.following.FollowingViewModel
import io.github.ttvclient.app.player.FocusPreview
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private const val PREVIEW_DELAY_MS = 1_200L
private val LEAD_HEIGHT = 360.dp
private val RAIL_WIDTH = 64.dp

internal enum class CardSize { Regular, Lead, Compact }

private val Grayscale = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/**
 * Home. Offline followed channels sit in a left rail as avatars only (like Twitch's sidebar); the
 * main area has the followed channels that are live, then the most watched streams on Twitch, so
 * there is always something to watch. OK on a live card opens the player, a long press its channel
 * page; OK on an offline avatar opens the channel page (its past broadcasts).
 */
@Composable
fun FollowingScreen(
    vm: FollowingViewModel,
    preview: FocusPreview,
    login: String,
    resume: List<io.github.ttvclient.app.player.VodProgress.Resume>,
    onResume: (io.github.ttvclient.app.player.VodProgress.Resume) -> Unit,
    onOpen: (String) -> Unit,
    onChannel: (ChannelRef) -> Unit,
    onSearch: () -> Unit,
    onCategories: () -> Unit,
    onSettings: () -> Unit,
) {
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
    val target = vm.lastFocused ?: following?.live?.firstOrNull()?.login ?: ui.popular.firstOrNull()?.login
        ?: following?.offline?.firstOrNull()?.login
    val railIndex = following?.offline?.indexOfFirst { it.login == target } ?: -1
    val rail = rememberLazyListState(initialFirstVisibleItemIndex = if (railIndex < 0) 0 else (railIndex + (following?.live?.size ?: 0) - 3).coerceAtLeast(0))
    val cardFocus = remember { FocusRequester() }
    val accountFocus = remember { FocusRequester() }
    var accountOpen by remember { mutableStateOf(false) }
    // Put focus back on the channel the user opened (or the first one) once everything is laid out.
    LaunchedEffect(following != null) {
        withFrameNanos { }
        if (following == null || runCatching { cardFocus.requestFocus() }.isFailure) {
            runCatching { accountFocus.requestFocus() }
        }
    }

    fun Modifier.channel(login: String) = this
        .then(if (login == target) Modifier.focusRequester(cardFocus) else Modifier)
        .onFocusChanged { if (it.isFocused) vm.lastFocused = login }

    Row(Modifier.fillMaxSize().background(Bg)) {
        if (following != null && (following.live.isNotEmpty() || following.offline.isNotEmpty())) {
            FollowingRail(
                live = following.live,
                offline = following.offline,
                state = rail,
                offlineModifier = { c -> Modifier.channel(c.login) },
                onOpenLive = { c -> onOpen(c.login) },
                onOpenOffline = { c -> onChannel(ChannelRef(c.userId, c.login, c.displayName, c.profileImageUrl)) },
            )
        }

        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 32.dp, end = 48.dp, top = 27.dp)) {
            Header(
                login = login,
                avatar = ui.avatar,
                loading = ui.loading,
                liveCount = following?.live?.size,
                onAccount = { accountOpen = true },
                onSearch = onSearch,
                onCategories = onCategories,
                onSettings = onSettings,
                accountFocus = accountFocus,
            )
            Spacer(Modifier.height(20.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                // Room for the focused card to grow without clipping; bottom keeps clear of overscan.
                contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                ui.error?.let { error ->
                    fullRow("error") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(error, color = Ink, fontSize = 16.sp, modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(16.dp))
                            HeaderButton("Reintentar", vm::refresh)
                        }
                    }
                }
                when {
                    following == null -> if (ui.loading) fullRow("loading") { HomeSkeleton(LEAD_HEIGHT) }
                    following.live.isEmpty() -> fullRow("live-empty") {
                        Text("Ninguno de los canales que sigues está en vivo ahora. Mira lo más visto.", color = Muted, fontSize = 16.sp)
                    }
                    else -> {
                        // Lead row: the first live channel big, the next two stacked beside it.
                        fullRow("lead") {
                            val side = following.live.drop(1).take(2)
                            Row(Modifier.fillMaxWidth().height(LEAD_HEIGHT), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                                val first = following.live.first()
                                LiveCard(
                                    // Design decision (docs/design-decisions.md): one large card plus smaller ones beside it, never two
                                    // equal large cards. With a single compact card the lead takes 3f so that card keeps its size.
                                    first, ui.loadedAt, preview, Modifier.channel(first.login).weight(if (side.isEmpty()) 3f else 2f).fillMaxHeight(),
                                    showTag = true, size = CardSize.Lead,
                                    onLongClick = { onChannel(ChannelRef(first.userId, first.login, first.displayName)) },
                                ) { onOpen(first.login) }
                                if (side.isNotEmpty()) Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                                    side.forEach { c ->
                                        LiveCard(
                                            c, ui.loadedAt, preview, Modifier.channel(c.login).weight(1f).fillMaxWidth(),
                                            showTag = false, liveDot = true, size = CardSize.Compact,
                                            onLongClick = { onChannel(ChannelRef(c.userId, c.login, c.displayName)) },
                                        ) { onOpen(c.login) }
                                    }
                                    // A lone compact card keeps the size of one of two, instead of stretching to the whole column.
                                    if (side.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        items(following.live.drop(3), key = { "live-${it.userId}" }) { c ->
                            LiveCard(
                                c, ui.loadedAt, preview, Modifier.channel(c.login), showTag = false, liveDot = true,
                                onLongClick = { onChannel(ChannelRef(c.userId, c.login, c.displayName)) },
                            ) { onOpen(c.login) }
                        }
                    }
                }
                // After the live cards and before the generic popular ones: yours first, then the rest of Twitch.
                if (following != null && resume.isNotEmpty()) {
                    // Title and row in one item: the grid's 32 dp row gap would push the title away from its cards.
                    fullRow("resume") {
                        Column {
                            Caps("Continuar viendo", Muted, 16.sp, Modifier.padding(top = if (following.live.isEmpty()) 8.dp else 20.dp))
                            Spacer(Modifier.height(14.dp))
                            ResumeRail(resume, onResume)
                        }
                    }
                }
                if (following != null && ui.popular.isNotEmpty()) {
                    fullRow("popular-title") {
                        Caps("Populares en Twitch", Muted, 16.sp, Modifier.padding(top = if (following.live.isEmpty()) 8.dp else 20.dp))
                    }
                    items(ui.popular, key = { "pop-${it.userId}" }) { c ->
                        LiveCard(
                            c, ui.loadedAt, preview, Modifier.channel(c.login), showTag = false,
                            onLongClick = { onChannel(ChannelRef(c.userId, c.login, c.displayName)) },
                        ) { onOpen(c.login) }
                    }
                }
            }
        }
    }

    if (accountOpen) {
        AccountDialog(
            login = login,
            onDismiss = { accountOpen = false },
            onSignOut = { accountOpen = false; vm.signOut() },
        )
    }
}

private fun LazyGridScope.fullRow(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

/** Every followed channel, live first: live ones in colour with a Signal ring, offline ones greyed out. */
@Composable
private fun FollowingRail(
    live: List<LiveChannel>,
    offline: List<FollowedChannel>,
    state: androidx.compose.foundation.lazy.LazyListState,
    offlineModifier: (FollowedChannel) -> Modifier,
    onOpenLive: (LiveChannel) -> Unit,
    onOpenOffline: (FollowedChannel) -> Unit,
) {
    // Name, live flag and window y of the focused avatar; the pill is drawn outside the lazy list so it isn't clipped.
    var tip by remember { mutableStateOf<Triple<String, Boolean, Int>?>(null) }
    Box(Modifier.width(RAIL_WIDTH).zIndex(1f)) {
        Column(
            Modifier.width(RAIL_WIDTH).fillMaxHeight().background(Panel).padding(top = 27.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LazyColumn(
                state = state,
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Live avatars carry no focus-restore modifier: the same channel already has a card in the grid.
                items(live, key = { "on-${it.userId}" }) { c ->
                    RailAvatar(c.displayName, c.profileImageUrl, true, Modifier,
                        onFocus = { y -> tip = Triple(c.displayName, true, y) },
                        onBlur = { if (tip?.first == c.displayName) tip = null }) { onOpenLive(c) }
                }
                items(offline, key = { "off-${it.userId}" }) { c ->
                    RailAvatar(c.displayName, c.profileImageUrl, false, offlineModifier(c),
                        onFocus = { y -> tip = Triple(c.displayName, false, y) },
                        onBlur = { if (tip?.first == c.displayName) tip = null }) { onOpenOffline(c) }
                }
            }
        }
        tip?.let { (name, isLive, y) ->
            Column(
                Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                    .offset { IntOffset(RAIL_WIDTH.roundToPx() + 8.dp.roundToPx(), y - 8.dp.roundToPx()) }
                    .clip(RoundedCornerShape(10.dp)).background(PanelRaised).padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(name, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(if (isLive) "OK para ver el directo" else "OK para ver sus videos", color = Muted, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun RailAvatar(
    name: String, imageUrl: String?, live: Boolean, modifier: Modifier, onFocus: (Int) -> Unit, onBlur: () -> Unit, onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var y by remember { mutableStateOf(0) }
    Surface(
        onClick = onClick,
        modifier = modifier.size(40.dp)
            .onGloballyPositioned { y = it.positionInRoot().y.toInt(); if (focused) onFocus(y) }
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus(y) else onBlur() },
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = PanelRaised,
            focusedContainerColor = PanelRaised,
        ),
        border = ClickableSurfaceDefaults.border(
            border = if (live) Border(BorderStroke(2.dp, Signal), inset = 0.dp, shape = CircleShape) else Border.None,
            focusedBorder = Border(BorderStroke(3.dp, Focus), inset = 0.dp, shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.15f),
    ) {
        val colour = live || focused
        AsyncImage(
            model = imageUrl,
            contentDescription = name,
            modifier = Modifier.fillMaxSize().clip(CircleShape).alpha(if (colour) 1f else 0.7f),
            contentScale = ContentScale.Crop,
            // Offline reads as desaturated; colour comes back on focus.
            colorFilter = if (colour) null else Grayscale,
        )
    }
}

@Composable
private fun Header(
    login: String,
    avatar: String?,
    loading: Boolean,
    liveCount: Int?,
    onAccount: () -> Unit,
    onSearch: () -> Unit,
    onCategories: () -> Unit,
    onSettings: () -> Unit,
    accountFocus: FocusRequester,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caps("Siguiendo", Ink, 26.sp)
                if (liveCount != null && liveCount > 0) {
                    Spacer(Modifier.width(14.dp))
                    Text("$liveCount en vivo", color = Muted, fontSize = 15.sp)
                }
            }
            // Only says something when there is something to say; a blank line keeps the header height fixed.
            Text(
                if (loading) "Actualizando…" else " ",
                color = Muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HeaderButton("Categorías", onCategories)
        Spacer(Modifier.width(12.dp))
        HeaderButton("Buscar", onSearch)
        Spacer(Modifier.width(12.dp))
        HeaderButton("Ajustes", onSettings)
        Spacer(Modifier.width(12.dp))
        AccountAvatar(login, avatar, onAccount, Modifier.focusRequester(accountFocus))
    }
}

@Composable
private fun AccountAvatar(login: String, avatar: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(40.dp),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = PanelRaised,
            contentColor = Ink,
            focusedContainerColor = Focus,
            focusedContentColor = Bg,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(3.dp, Focus), inset = 0.dp, shape = CircleShape),
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (avatar != null) {
                AsyncImage(avatar, "@$login", Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
            } else {
                Text(login.take(1).uppercase(), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun HeaderButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        shape = ButtonDefaults.shape(RoundedCornerShape(4.dp)),
        colors = ButtonDefaults.colors(
            containerColor = Panel,
            contentColor = Ink,
            focusedContainerColor = Focus,
            focusedContentColor = Bg,
        ),
        scale = ButtonDefaults.scale(focusedScale = 1.05f),
    ) {
        Caps(label, Color.Unspecified, 14.sp)
    }
}

@Composable
internal fun LiveCard(
    c: LiveChannel, loadedAt: Long, preview: FocusPreview, modifier: Modifier, showTag: Boolean, liveDot: Boolean = false,
    size: CardSize = CardSize.Regular, onLongClick: () -> Unit, onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    // Rest on a card for a moment and it starts playing, muted. Focus is marked by the border and
    // full brightness rather than a scale, which keeps the video exactly inside the card.
    LaunchedEffect(focused) {
        if (focused) {
            delay(PREVIEW_DELAY_MS)
            preview.play(c.login)
        } else {
            preview.stop(c.login)
        }
    }
    DisposableEffect(c.login) { onDispose { preview.stop(c.login) } }
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        shape = CardDefaults.shape(shape),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = PanelRaised),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Focus), shape = shape)),
        scale = CardDefaults.scale(focusedScale = 1f, pressedScale = 0.97f),
    ) {
        Box(
            Modifier.fillMaxWidth().background(Color.Black).then(
                if (size == CardSize.Regular) Modifier.aspectRatio(16f / 9f) else Modifier.weight(1f),
            ),
        ) {
            AsyncImage(
                // Twitch refreshes previews every few minutes; a new query per load fetches the current one.
                model = (if (size == CardSize.Lead) c.thumbnail(640, 360) else c.thumbnail(440, 248)) + "?t=${loadedAt / 60_000}",
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            if (focused && preview.channel == c.login) PreviewSurface(preview.player)
            if (!focused) Box(Modifier.fillMaxSize().background(DimScrim))
            // Soft scrim so the viewer count reads on any thumbnail without a boxed pill.
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp).background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC111216))),
                ),
            )
            if (showTag) LiveTag("En vivo", Modifier.align(Alignment.TopStart).padding(10.dp))
            // Small cards: a bare dot says "live" without repeating the tag on every card.
            if (liveDot) Box(Modifier.align(Alignment.TopStart).padding(14.dp).size(12.dp).background(Signal, CircleShape))
            Row(
                Modifier.align(Alignment.BottomStart).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).background(Signal, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(viewers(c.viewerCount), color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // Lower third: fixed height so focusing never reflows the grid.
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.displayName, Modifier.weight(1f, fill = false),
                    color = Ink, fontSize = if (size == CardSize.Lead) 22.sp else if (size == CardSize.Compact) 16.sp else 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                // The lead has the room to say the game on the name line, which frees a line for the title.
                if (size == CardSize.Lead) {
                    Spacer(Modifier.width(12.dp))
                    Text(c.gameName, Modifier.weight(1f, fill = false), color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (focused) {
                    Spacer(Modifier.width(10.dp))
                    OnAirClock(c.startedAt)
                }
            }
            if (size != CardSize.Lead) Text(c.gameName, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (size != CardSize.Compact) Text(
                c.title, Modifier.padding(top = 4.dp),
                color = if (focused) Ink else Ink.copy(alpha = 0.8f),
                // Two lines always reserved (three on the lead, which has room) so focusing never reflows the grid.
                fontSize = 13.sp, minLines = 2, maxLines = if (size == CardSize.Lead) 3 else 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun OnAirClock(startedAt: String) {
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
        color = Muted, fontSize = 13.sp, fontFamily = Display,
    )
}

/** Account menu: who is signed in, and signing out behind a confirmation that defaults to Cancelar. */
@Composable
private fun AccountDialog(login: String, onDismiss: () -> Unit, onSignOut: () -> Unit) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { cancelFocus.requestFocus() }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(420.dp).background(PanelRaised, RoundedCornerShape(6.dp)).padding(28.dp),
        ) {
            Caps("Cuenta", Muted, 14.sp)
            Spacer(Modifier.height(6.dp))
            Text("Sesión iniciada como @$login", color = Ink, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Si cierras sesión tendrás que volver a vincular la TV con el código QR.",
                color = Muted, fontSize = 15.sp,
            )
            Spacer(Modifier.height(24.dp))
            Row {
                HeaderButton("Cancelar", onDismiss, Modifier.focusRequester(cancelFocus))
                Spacer(Modifier.width(12.dp))
                HeaderButton("Cerrar sesión", onSignOut)
            }
        }
    }
}

private fun parseUtc(iso: String): Long? = runCatching {
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .parse(iso)?.time
}.getOrNull()

internal fun viewers(n: Int): String = when {
    n >= 10_000 -> "${n / 1000} mil"
    n >= 1_000 -> String.format(Locale("es"), "%.1f mil", n / 1000f)
    else -> n.toString()
}
