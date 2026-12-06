package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.ttvclient.api.LiveChannel

/** A quiet corner notice: it must not cover the chat or read as an alarm over what is playing. */
@Composable
fun LiveBanner(channel: LiveChannel, actionable: Boolean, compact: Boolean, durationMs: Long, modifier: Modifier = Modifier) {
    val appear = remember(channel) { Animatable(0f) }
    val left = remember(channel) { Animatable(1f) }
    LaunchedEffect(channel) { appear.animateTo(1f, tween(250)) }
    LaunchedEffect(channel) { left.animateTo(0f, tween(durationMs.toInt(), easing = LinearEasing)) }
    Row(
        modifier
            .graphicsLayer { alpha = appear.value }
            .clip(RoundedCornerShape(8.dp))
            .background(PanelRaised)
            // Time left to press OK. Drawn, not laid out, so it never widens the notice.
            .drawWithContent {
                drawContent()
                val h = 2.dp.toPx()
                if (actionable) drawRect(Focus, Offset(0f, size.height - h), Size(size.width * left.value, h))
            }
            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!compact) AsyncImage(
            channel.thumbnail(256, 144), null,
            Modifier.size(80.dp, 45.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black),
            contentScale = ContentScale.Crop,
        )
        Column(Modifier.padding(start = if (compact) 4.dp else 12.dp).widthIn(max = 240.dp)) {
            Text(
                channel.displayName, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(Signal, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(
                    channel.title.trim().ifEmpty { channel.gameName.ifEmpty { t(R.string.live) } },
                    color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (actionable) Text(t(R.string.live_banner_ok), color = Focus, fontSize = 13.sp, maxLines = 1)
        }
    }
}
