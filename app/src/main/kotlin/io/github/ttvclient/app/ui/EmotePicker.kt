package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.ttvclient.app.image.AnimationBudget
import io.github.ttvclient.app.image.EmoteImage
import io.github.ttvclient.emotes.Emote

private const val LEAD_SLOTS = 3

/**
 * One compact scrolling row under the chat: small emotes, the focused one ringed and named.
 * The caller owns focus ([index]) and sends the pick; the row scrolls to keep it near the start.
 */
@Composable
internal fun EmoteStrip(emotes: List<Emote>, index: Int, budget: AnimationBudget, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    val state = rememberLazyListState()
    LaunchedEffect(index) { if (emotes.isNotEmpty()) state.animateScrollToItem((index - LEAD_SLOTS).coerceAtLeast(0)) }
    val focused = emotes.getOrNull(index)
    Column(
        modifier.fillMaxWidth().background(Color(0xF2171524), shape).border(1.dp, Color(0x26FFFFFF), shape).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            focused?.let { "${it.code} · ${index + 1}/${emotes.size}" } ?: t(R.string.emotes_none),
            color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        LazyRow(Modifier.fillMaxWidth(), state = state, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(emotes, key = { _, e -> "${e.provider}:${e.id}" }) { i, e ->
                val on = i == index
                Box(
                    Modifier.size(28.dp)
                        .background(if (on) Color(0x33FFFFFF) else Color.Transparent, RoundedCornerShape(7.dp))
                        .border(if (on) 2.dp else 0.dp, if (on) Color.White else Color.Transparent, RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center,
                ) { EmoteImage(e, minOf(18f, 24f / e.aspectRatio.coerceAtLeast(0.1f)).dp, if (on) budget else null, animate = on) }
            }
        }
    }
}
