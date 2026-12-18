package io.github.ttvclient.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import io.github.ttvclient.api.LiveChannel

data class NowInfo(val avatarUrl: String?, val live: LiveChannel?)

@Composable
internal fun NowHeader(displayName: String, info: NowInfo?, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color(0xA6000000), 1f to Color.Transparent)),
    ) {
        Row(
            Modifier.padding(start = 40.dp, end = 40.dp, top = 27.dp, bottom = 40.dp).widthIn(max = 620.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (info?.avatarUrl != null) {
                AsyncImage(
                    model = info.avatarUrl,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp).clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.size(16.dp))
            }
            Column {
                Text(displayName, color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val live = info?.live
                if (live != null) {
                    if (live.title.isNotBlank()) {
                        Text(live.title, color = Color(0xDDF2F2EE), fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(Signal, CircleShape))
                        Spacer(Modifier.size(6.dp))
                        Text(viewers(live.viewerCount), color = Muted, fontSize = 14.sp)
                        if (live.gameName.isNotBlank()) {
                            Spacer(Modifier.size(12.dp))
                            Text(live.gameName, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                        }
                        Spacer(Modifier.size(12.dp))
                        OnAirClock(live.startedAt)
                    }
                }
            }
        }
    }
}

/** Lower-third layout: channel info sits just above the control row instead of in a top header. */
@Composable
internal fun NowLowerThird(displayName: String, info: NowInfo?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (info?.avatarUrl != null) {
            AsyncImage(
                model = info.avatarUrl,
                contentDescription = null,
                modifier = Modifier.size(56.dp).clip(CircleShape),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.size(16.dp))
        }
        Column(Modifier.widthIn(max = 620.dp)) {
            Caps(displayName, Ink, 34.sp)
            val live = info?.live
            if (live != null) {
                if (live.title.isNotBlank()) {
                    Text(live.title, color = Color(0xDDF2F2EE), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(Signal, CircleShape))
                    Spacer(Modifier.size(6.dp))
                    Text(viewers(live.viewerCount), color = Muted, fontSize = 14.sp)
                    if (live.gameName.isNotBlank()) {
                        Spacer(Modifier.size(12.dp))
                        Text(live.gameName, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                    }
                    Spacer(Modifier.size(12.dp))
                    OnAirClock(live.startedAt)
                }
            }
        }
    }
}
