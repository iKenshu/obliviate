package io.github.ttvclient.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.ttvclient.api.LiveChannel
import io.github.ttvclient.api.Raid
import io.github.ttvclient.app.R
import io.github.ttvclient.app.t

/** Shown over the video when the channel goes offline or raids. Focus is [selected]: cards first, then buttons. */
@Composable
internal fun EndScreen(
    name: String,
    avatarUrl: String?,
    startedAt: String?,
    raid: Raid?,
    countdown: Int,
    channels: List<LiveChannel>,
    popular: Boolean,
    actions: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
) {
    // Fixed when the screen appears: the stream is over, the duration doesn't keep counting.
    val liveFor = remember(startedAt) {
        startedAt?.let(::parseUtc)?.let { ((System.currentTimeMillis() - it) / 60_000).coerceAtLeast(1) }
            ?.let { if (it < 60) "$it min" else "${it / 60} h ${it % 60} min" }
    }
    Column(modifier.fillMaxSize().background(Color.Black).padding(start = 32.dp, top = 36.dp, end = 32.dp, bottom = 27.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val avatar = if (raid != null) raid.targetAvatar else avatarUrl
            if (avatar != null) {
                AsyncImage(avatar, null, Modifier.size(64.dp).clip(CircleShape).background(PanelRaised), contentScale = ContentScale.Crop)
                Spacer(Modifier.width(16.dp))
            }
            Column {
                Caps(if (raid != null) t(R.string.raid_title, raid.targetName) else t(R.string.stream_ended), Ink, 32.sp)
                Text(
                    if (raid != null) t(R.string.raid_detail, name, countdown)
                    else listOfNotNull(liveFor?.let { t(R.string.end_live_for, name, it) }, t(R.string.end_resume)).joinToString(" "),
                    color = Muted, fontSize = 14.sp,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (channels.isNotEmpty()) {
            Caps(t(if (raid != null) R.string.end_or_pick else if (popular) R.string.popular_on_twitch else R.string.end_followed), Ink, 18.sp, Modifier.padding(bottom = 10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                channels.forEachIndexed { i, c -> EndCard(c, i == selected, Modifier.weight(1f)) }
                // Keeps one or two cards at the size three would have.
                repeat(3 - channels.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(14.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            actions.forEachIndexed { i, label ->
                val on = i + channels.size == selected
                Text(
                    label,
                    Modifier.background(if (on) Focus else PanelRaised, RoundedCornerShape(6.dp)).padding(horizontal = 20.dp, vertical = 11.dp),
                    color = if (on) Bg else Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun EndCard(c: LiveChannel, selected: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Column(modifier.border(3.dp, if (selected) Focus else Color.Transparent, shape).padding(3.dp).clip(shape).background(PanelRaised)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            AsyncImage(c.thumbnail(440, 248), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            LiveTag(t(R.string.live), Modifier.align(Alignment.TopStart).padding(8.dp))
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(c.displayName, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(c.gameName, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
