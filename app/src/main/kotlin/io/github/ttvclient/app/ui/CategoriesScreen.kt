package io.github.ttvclient.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.ttvclient.api.Category
import io.github.ttvclient.app.categories.CategoriesViewModel
import io.github.ttvclient.app.categories.CategoryViewModel
import io.github.ttvclient.app.player.FocusPreview
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Browse by game. Top categories as box art; typing in the field searches by name. OK opens that
 * category's live streams. DOWN in the field moves focus to the grid (the text field swallows it).
 */
@Composable
fun CategoriesScreen(vm: CategoriesViewModel, onOpen: (Category) -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val fieldFocus = remember { FocusRequester() }
    val gridFocus = remember { FocusRequester() }
    val target = vm.lastFocused ?: ui.categories.firstOrNull()?.id
    LaunchedEffect(Unit) {
        withFrameNanos { }
        // Coming back from a category: onto that tile. First visit: onto the field.
        val ok = vm.lastFocused != null && runCatching { gridFocus.requestFocus() }.isSuccess
        if (!ok) runCatching { fieldFocus.requestFocus() }
    }

    Column(Modifier.fillMaxSize().background(Bg).padding(start = 48.dp, end = 48.dp, top = 27.dp)) {
        Caps("Categorías", Ink, 30.sp)
        Spacer(Modifier.height(16.dp))
        SearchField(
            ui.query, vm::onQuery,
            Modifier.width(560.dp).focusRequester(fieldFocus).onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown && ui.categories.isNotEmpty()) {
                    runCatching { gridFocus.requestFocus() }.isSuccess
                } else false
            },
            placeholder = "Nombre del juego",
        )
        Spacer(Modifier.height(20.dp))
        when {
            ui.error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("No se pudo cargar: ${ui.error}", color = Signal, fontSize = 16.sp, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(16.dp))
                HeaderButton("Reintentar", vm::retry)
            }
            ui.loading && ui.categories.isEmpty() -> SkeletonGrid(columns = 6, rows = 2, hGap = 20.dp, vGap = 24.dp, thumbAspect = 3f / 4f, radius = 6.dp, lines = 2)
            ui.categories.isEmpty() -> Text("Ninguna categoría coincide con \"${ui.query.trim()}\".", color = Muted, fontSize = 16.sp)
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(6),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                items(ui.categories, key = { it.id }) { c ->
                    CategoryTile(
                        c,
                        Modifier
                            .then(if (c.id == target) Modifier.focusRequester(gridFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) vm.lastFocused = c.id },
                    ) { onOpen(c) }
                }
            }
        }
    }
}

@Composable
private fun CategoryTile(c: Category, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)
    Card(
        onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused }.alpha(if (focused) 1f else 0.8f),
        shape = CardDefaults.shape(shape),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = PanelRaised),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Focus), shape = shape)),
        scale = CardDefaults.scale(focusedScale = 1f),
    ) {
        AsyncImage(
            model = c.boxArt(285, 380),
            contentDescription = c.name,
            modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f),
            contentScale = ContentScale.Crop,
        )
        // Two lines always reserved so focusing never reflows the grid.
        Text(
            c.name, Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Live streams in one category; OK opens the player, long press the channel page. */
@Composable
fun CategoryScreen(
    vm: CategoryViewModel,
    category: Category,
    preview: FocusPreview,
    onOpen: (String) -> Unit,
    onChannel: (io.github.ttvclient.app.channel.ChannelRef) -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleStartEffect(vm) {
        vm.start()
        onStopOrDispose { vm.stop() }
    }
    val focus = remember { FocusRequester() }
    val target = vm.lastFocused ?: ui.streams.firstOrNull()?.login
    LaunchedEffect(ui.streams.isNotEmpty()) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
    }
    Column(Modifier.fillMaxSize().background(Bg).padding(start = 48.dp, end = 48.dp, top = 27.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Caps(category.name, Ink, 30.sp, Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(14.dp))
            if (ui.streams.isNotEmpty()) Text("${ui.streams.size} en vivo", color = Muted, fontSize = 17.sp)
        }
        Spacer(Modifier.height(20.dp))
        when {
            ui.error != null && ui.streams.isEmpty() -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("No se pudo cargar: ${ui.error}", color = Signal, fontSize = 16.sp, modifier = Modifier.weight(1f, fill = false))
            }
            ui.loading && ui.streams.isEmpty() -> SkeletonGrid(columns = 3, rows = 2, hGap = 24.dp, vGap = 32.dp, thumbAspect = 16f / 9f, radius = 8.dp)
            ui.streams.isEmpty() -> Text("Nadie transmite esta categoría ahora mismo.", color = Muted, fontSize = 16.sp)
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                items(ui.streams, key = { it.userId }) { c ->
                    LiveCard(
                        c, ui.loadedAt, preview,
                        Modifier
                            .then(if (c.login == target) Modifier.focusRequester(focus) else Modifier)
                            .onFocusChanged { if (it.isFocused) vm.lastFocused = c.login },
                        showTag = false,
                        onLongClick = { onChannel(io.github.ttvclient.app.channel.ChannelRef(c.userId, c.login, c.displayName)) },
                    ) { onOpen(c.login) }
                }
            }
        }
    }
}
