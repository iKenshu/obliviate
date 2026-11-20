package io.github.ttvclient.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.ttvclient.app.player.VodProgress

/**
 * "Continuar viendo": unfinished VODs on Home, the latest first. Cards line up with the three-column
 * grid above, so it reads as one more row of it; the lavender bar is how far you got.
 */
@Composable
internal fun ResumeRail(items: List<VodProgress.Resume>, onOpen: (VodProgress.Resume) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = (maxWidth - 48.dp) / 3
        LazyRow(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            items(items, key = { it.video.id }) { r -> ResumeCard(r, Modifier.width(cardWidth)) { onOpen(r) } }
        }
    }
}

@Composable
private fun ResumeCard(r: VodProgress.Resume, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    Card(
        onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        shape = CardDefaults.shape(shape),
        colors = CardDefaults.colors(containerColor = Panel, focusedContainerColor = PanelRaised),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Focus), shape = shape)),
        scale = CardDefaults.scale(focusedScale = 1f),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            r.video.thumbnail(440, 248)?.let {
                AsyncImage(it, null, Modifier.fillMaxHeight().fillMaxWidth(), contentScale = ContentScale.Crop)
            }
            if (!focused) Box(Modifier.fillMaxSize().background(DimScrim))
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(6.dp).background(Color(0x99000000))) {
                Box(Modifier.fillMaxWidth(r.entry.fraction.coerceAtLeast(0.04f)).fillMaxHeight().background(Focus))
            }
        }
        // Same lower third as the live cards; two title lines always reserved so focus never reflows the row.
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                r.channel.displayName, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(remaining(r.entry), color = Muted, fontSize = 13.sp, maxLines = 1)
            Text(
                r.video.title.ifBlank { "Sin título" }, Modifier.padding(top = 4.dp),
                color = if (focused) Ink else Ink.copy(alpha = 0.8f),
                fontSize = 13.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun remaining(e: VodProgress.Entry): String {
    val min = ((e.durationMs - e.positionMs).coerceAtLeast(0) + 59_999) / 60_000
    val h = min / 60
    val m = min % 60
    return when {
        e.durationMs <= 0 -> "Continuar"
        h == 0L -> "Faltan $m min"
        m == 0L -> "Faltan $h h"
        else -> "Faltan $h h $m min"
    }
}
