package io.github.ttvclient.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.ttvclient.app.R
import io.github.ttvclient.app.t

/** Not focusable, so it never takes the D-pad from the screen behind it. */
@Composable
fun UpdateToast(version: String, modifier: Modifier = Modifier) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(250)) }
    Column(
        modifier
            .graphicsLayer {
                alpha = appear.value
                translationY = (1f - appear.value) * 12.dp.toPx()
            }
            .clip(RoundedCornerShape(8.dp))
            .background(PanelRaised)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(t(R.string.update_available, version), color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Text(t(R.string.update_toast_hint), color = Muted, fontSize = 13.sp, maxLines = 1)
    }
}
