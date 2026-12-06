package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.ttvclient.api.LiveChannel
import io.github.ttvclient.app.player.FocusPreview

class PipHost(
    val channel: String?,
    val preview: FocusPreview,
    val candidates: suspend () -> List<LiveChannel>,
    val onPick: (String) -> Unit,
    val onSwap: () -> Unit,
    val onClose: () -> Unit,
)

@Composable
internal fun PipWindow(login: String, preview: FocusPreview, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(modifier.clip(shape).background(Color.Black).border(BorderStroke(2.dp, Color(0x66F2F2EE)), shape)) {
        if (preview.channel == login) PreviewSurface(preview.player)
        if (!preview.showing) Text(t(R.string.loading), Modifier.align(Alignment.Center), color = Muted, fontSize = 14.sp)
        Text(
            login,
            Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color(0xB3000000), RoundedCornerShape(3.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            color = Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun PipPicker(channels: List<LiveChannel>?, index: Int, modifier: Modifier = Modifier) {
    Column(modifier.width(440.dp).background(Color(0xF0202024), RoundedCornerShape(8.dp)).padding(vertical = 12.dp)) {
        Caps(t(R.string.second_channel), Muted, 14.sp, Modifier.padding(horizontal = 18.dp, vertical = 4.dp))
        when {
            channels == null -> Text(t(R.string.pip_searching), Modifier.padding(18.dp), color = Muted, fontSize = 16.sp)
            channels.isEmpty() -> Text(t(R.string.pip_none), Modifier.padding(18.dp), color = Muted, fontSize = 16.sp)
            else -> {
                val first = (index - VISIBLE / 2).coerceIn(0, (channels.size - VISIBLE).coerceAtLeast(0))
                channels.drop(first).take(VISIBLE).forEachIndexed { i, c ->
                    val on = first + i == index
                    Row(
                        Modifier.padding(horizontal = 6.dp).fillMaxWidth().height(44.dp)
                            .background(if (on) Focus else Color.Transparent, RoundedCornerShape(5.dp))
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(c.displayName, Modifier.weight(1f), color = if (on) Bg else Ink, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(10.dp))
                        Text(viewers(c.viewerCount), color = if (on) Bg else Muted, fontSize = 14.sp)
                    }
                }
            }
        }
        Text(t(R.string.pip_hint), Modifier.padding(horizontal = 18.dp, vertical = 6.dp), color = Muted, fontSize = 13.sp)
    }
}

private const val VISIBLE = 6
