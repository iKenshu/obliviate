package io.github.ttvclient.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.ttvclient.api.ChannelHit
import io.github.ttvclient.app.search.SearchViewModel

/**
 * Channel search. The field takes focus on entry and opens the TV keyboard; results are one row
 * each (avatar, name, what they are playing). OK on a live row opens the player, OK on an offline
 * row opens the channel page with its past broadcasts. Same palette as the home: the orange tag
 * stays exclusive to live channels.
 */
@Composable
fun SearchScreen(
    vm: SearchViewModel,
    onWatch: (ChannelHit) -> Unit,
    onChannel: (ChannelHit) -> Unit,
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val fieldFocus = remember { FocusRequester() }
    val rowFocus = remember { FocusRequester() }
    val target = vm.lastFocused ?: ui.results?.firstOrNull()?.login
    // First visit: straight into the field. Coming back from a result: back onto that row.
    LaunchedEffect(Unit) {
        withFrameNanos { }
        val ok = vm.lastFocused != null && runCatching { rowFocus.requestFocus() }.isSuccess
        if (!ok) runCatching { fieldFocus.requestFocus() }
    }

    Column(Modifier.fillMaxSize().background(Bg).padding(start = 48.dp, end = 48.dp, top = 27.dp)) {
        Caps("Buscar canales", Ink, 30.sp)
        Spacer(Modifier.height(16.dp))
        SearchField(
            ui.query,
            vm::onQuery,
            Modifier.width(560.dp).focusRequester(fieldFocus).onPreviewKeyEvent { e ->
                // The text field swallows DPAD down; hand focus to the first result explicitly.
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown && !ui.results.isNullOrEmpty()) {
                    runCatching { rowFocus.requestFocus() }.isSuccess
                } else false
            },
        )
        Spacer(Modifier.height(20.dp))

        val results = ui.results
        when {
            ui.error != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("No se pudo buscar: ${ui.error}", color = Signal, fontSize = 16.sp, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(16.dp))
                HeaderButton("Reintentar", vm::retry)
            }
            ui.loading -> Text("Buscando…", color = Muted, fontSize = 18.sp)
            ui.query.trim().length < SearchViewModel.MIN_CHARS ->
                Text("Escribe al menos 2 letras del nombre del canal.", color = Muted, fontSize = 16.sp)
            results != null && results.isEmpty() ->
                Text("Ningún canal se llama \"${ui.query.trim()}\". Prueba con otra escritura.", color = Muted, fontSize = 16.sp)
            results != null -> LazyColumn(
                modifier = Modifier.width(760.dp).fillMaxHeight(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(results, key = { it.userId }) { hit ->
                    ResultRow(
                        hit,
                        Modifier
                            .then(if (hit.login == target) Modifier.focusRequester(rowFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) vm.lastFocused = hit.login },
                    ) { if (hit.isLive) onWatch(hit) else onChannel(hit) }
                }
            }
        }
    }
}

@Composable
internal fun SearchField(value: String, onValue: (String) -> Unit, modifier: Modifier, placeholder: String = "Nombre del canal") {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        value = value,
        onValueChange = onValue,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        singleLine = true,
        textStyle = TextStyle(color = Ink, fontSize = 22.sp),
        cursorBrush = SolidColor(Ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onValue(value) }),
        decorationBox = { inner ->
            Box(
                Modifier.fillMaxWidth()
                    .background(if (focused) PanelRaised else Panel, RoundedCornerShape(4.dp))
                    .border(BorderStroke(3.dp, if (focused) Focus else Panel), RoundedCornerShape(4.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            ) {
                if (value.isEmpty()) Text(placeholder, color = Muted, fontSize = 22.sp)
                inner()
            }
        },
    )
}

@Composable
private fun ResultRow(hit: ChannelHit, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(4.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(shape),
        colors = ClickableSurfaceDefaults.colors(containerColor = Panel, focusedContainerColor = PanelRaised),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Focus), shape = shape)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = hit.profileImageUrl,
                contentDescription = null,
                modifier = Modifier.size(52.dp).clip(CircleShape).background(PanelRaised),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Caps(hit.displayName, Ink, 20.sp)
                val sub = when {
                    hit.isLive && hit.gameName.isNotEmpty() -> hit.gameName
                    hit.isLive -> hit.title
                    else -> "Sin conexión · OK para ver sus videos"
                }
                Text(sub, color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (hit.isLive) {
                Spacer(Modifier.width(12.dp))
                LiveTag("En vivo")
            }
        }
    }
}
