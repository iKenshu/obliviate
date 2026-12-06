package io.github.ttvclient.app.ui

import io.github.ttvclient.app.t
import io.github.ttvclient.app.AppText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.ttvclient.app.R
import java.util.Locale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Font

internal val Bg = Color(0xFF0F0E17)
internal val Panel = Color(0xFF191726)
internal val PanelRaised = Color(0xFF25223A)
internal val ChatBg = Color(0xFF0A0910)
internal val Ink = Color(0xFFF2F2EE)
internal val Muted = Color(0xFF9D9AB3)
internal val DimScrim = Color(0x38000000)
internal val Signal = Color(0xFFFF4D8D)
internal val Focus = Color(0xFFB8A8FF)

/** Barlow Condensed (OFL, see docs/OFL-BarlowCondensed.txt): condensed caps for headings, tags and the lower third. */
internal val Display: FontFamily = FontFamily(
    Font(R.font.barlow_condensed_regular, FontWeight.Normal),
    Font(R.font.barlow_condensed_bold, FontWeight.Bold),
)

@Composable
internal fun LiveTag(text: String, modifier: Modifier = Modifier) {
    Caps(
        text, Bg, 13.sp,
        modifier.background(Signal, RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
internal fun Caps(text: String, color: Color, size: TextUnit, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(AppText.locale),
        modifier,
        color = color,
        fontSize = size,
        fontFamily = Display,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.04.sp * size.value,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
