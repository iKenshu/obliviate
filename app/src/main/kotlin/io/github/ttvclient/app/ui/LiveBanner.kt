package io.github.ttvclient.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.ttvclient.api.LiveChannel

/**
 * "X acaba de entrar en vivo". It never takes focus, so it can't steal D-pad input from the player
 * or a list. When [actionable] (the viewer is in a player), OK jumps to the channel: the activity
 * handles that key while the banner is up, and the OK chip says so. The bar along the bottom
 * drains over [durationMs], the time left to act.
 */
@Composable
fun LiveBanner(channel: LiveChannel, actionable: Boolean, durationMs: Long, modifier: Modifier = Modifier) {
    val left = remember(channel) { Animatable(1f) }
    LaunchedEffect(channel) { left.animateTo(0f, tween(durationMs.toInt(), easing = LinearEasing)) }
    val shape = RoundedCornerShape(8.dp)
    Column(modifier.clip(shape).background(PanelRaised)) {
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                channel.thumbnail(256, 144), null,
                Modifier.fillMaxHeight().aspectRatio(16f / 9f).background(androidx.compose.ui.graphics.Color.Black),
                contentScale = ContentScale.Crop,
            )
            Column(Modifier.padding(start = 18.dp, end = 22.dp, top = 12.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveTag("En vivo")
                    Spacer(Modifier.width(12.dp))
                    Text(
                        channel.displayName, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(IntrinsicSize.Max),
                    )
                }
                if (channel.gameName.isNotEmpty()) {
                    Text(channel.gameName, color = Muted, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (actionable) {
                // The remote's centre key, as a keycap: lavender is the app's focus colour, here "this is the action".
                Caps(
                    "OK  Ver ahora", Bg, 16.sp,
                    Modifier.padding(end = 20.dp).background(Focus, RoundedCornerShape(4.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(4.dp).graphicsLayer { scaleX = left.value; transformOrigin = TransformOrigin(0f, 0.5f) }.background(Focus))
    }
}
