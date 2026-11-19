package io.github.ttvclient.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.ttvclient.api.LiveChannel

/**
 * "X acaba de entrar en vivo". Informational only: it never takes focus, so it can't steal D-pad
 * input from the player or a list. The channel shows up at the top of Siguiendo within a minute.
 */
@Composable
fun LiveBanner(channel: LiveChannel, modifier: Modifier = Modifier) {
    Row(
        modifier.background(PanelRaised, RoundedCornerShape(6.dp)).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LiveTag("En vivo")
        Spacer(Modifier.width(14.dp))
        Text(channel.displayName, color = Ink, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (channel.gameName.isNotEmpty()) {
            Text("  ·  ${channel.gameName}", color = Muted, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
