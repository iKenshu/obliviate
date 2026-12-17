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
import io.github.ttvclient.emotes.QuickCross
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn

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

/**
 * Design C: the most used emotes on the four arrows, as a small plus beside the chat so the
 * centre of the video stays clear. The same arrow again turns to the next four; OK sends the
 * chosen one, or opens the full strip when none is chosen.
 */
@Composable
internal fun QuickCrossView(cross: QuickCross, total: Int, modifier: Modifier = Modifier) {
    val slot = @Composable { k: Int ->
        val e = cross.slots[k]
        val on = e != null && cross.dir == QuickCross.ARROWS[k]
        // Static even when chosen: swapping to the animated file blanks the chip while it loads.
        CrossChip(on) { if (e != null) EmoteImage(e, minOf(40f, 52f / e.aspectRatio.coerceAtLeast(0.1f)).dp, null, animate = false) }
    }
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(CROSS_GAP)) {
            Row(horizontalArrangement = Arrangement.spacedBy(CROSS_GAP)) { Spacer(Modifier.size(CROSS_CHIP)); slot(0); Spacer(Modifier.size(CROSS_CHIP)) }
            Row(horizontalArrangement = Arrangement.spacedBy(CROSS_GAP)) {
                slot(3)
                CrossChip(false) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(t(R.string.cross_ok), color = Ink, fontSize = 16.sp)
                        if (cross.pages > 1) Text("${cross.page + 1}/${cross.pages}", color = Muted, fontSize = 13.sp)
                    }
                }
                slot(1)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(CROSS_GAP)) { Spacer(Modifier.size(CROSS_CHIP)); slot(2); Spacer(Modifier.size(CROSS_CHIP)) }
        }
        val chosen = cross.chosen
        Column(
            Modifier.widthIn(max = CROSS_CHIP * 3 + CROSS_GAP * 2).background(CrossScrim, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(chosen?.code ?: t(R.string.cross_pick), color = Ink, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (chosen != null) t(R.string.cross_send) else t(R.string.cross_all, total), color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CrossChip(on: Boolean, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.size(CROSS_CHIP)
            .background(if (on) CrossScrimOn else CrossScrim, shape)
            .border(if (on) 2.dp else 1.dp, if (on) Focus else Color(0x26FFFFFF), shape),
        contentAlignment = Alignment.Center,
    ) { content() }
}

private val CROSS_CHIP = 64.dp
private val CROSS_GAP = 12.dp
// Per-chip scrims instead of one big surface; dense enough that Muted text holds 4.5:1 over a bright frame.
private val CrossScrim = Color(0xE6171524)
private val CrossScrimOn = Color(0xF2302B4A)
