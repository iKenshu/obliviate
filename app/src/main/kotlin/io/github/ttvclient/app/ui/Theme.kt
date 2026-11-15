package io.github.ttvclient.app.ui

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
import java.util.Locale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font

// «Transmisión»: graphite broadcast palette. The orange signal is reserved for EN VIVO.
internal val Bg = Color(0xFF111216)
internal val Panel = Color(0xFF1C1E25)
internal val PanelRaised = Color(0xFF262932)
/** Chat column beside the video: near-black so it recedes next to the letterboxed picture. */
internal val ChatBg = Color(0xFF0C0D10)
internal val Ink = Color(0xFFF2F2EE)
internal val Muted = Color(0xFF9A9CA6)
internal val Signal = Color(0xFFFF5A1F)

/**
 * Condensed caps for headings, tags and the lower third. Uses the system's condensed sans until
 * Saira Condensed is bundled in res/font.
 */
internal val Display: FontFamily = DeviceFontFamilyName("sans-serif-condensed").let { name ->
    FontFamily(Font(name, FontWeight.Normal), Font(name, FontWeight.Bold))
}

/** The orange signal tag. Only for EN VIVO. */
@Composable
internal fun LiveTag(text: String, modifier: Modifier = Modifier) {
    Caps(
        text, Ink, 12.sp,
        modifier.background(Signal, RoundedCornerShape(2.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
internal fun Caps(text: String, color: Color, size: TextUnit, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(Locale("es")),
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
