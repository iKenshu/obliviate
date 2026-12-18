package io.github.ttvclient.app.ui

import io.github.ttvclient.app.R
import io.github.ttvclient.app.t
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage

internal enum class ControlKind { SeekBack, PlayPause, SeekForward, GoLive, Quality, ChatSize, ChatText, Stats, AudioOnly, SecondChannel, Videos, Pin, Emotes, Voice, Chapters, YouTube, Sleep }

internal class Control(
    val kind: ControlKind,
    val icon: ImageVector,
    val label: String,
    val value: String? = null,
    val choices: List<String> = emptyList(),
    val selected: Int = 0,
    val on: Boolean = false,
    val enabled: Boolean = true,
    /** Optional cover per choice (same order as [choices]), e.g. game box art. */
    val choiceImages: List<String?> = emptyList(),
)

@Composable
internal fun PlayerControls(
    channel: String?,
    status: String?,
    behindLiveSec: Int?,
    controls: List<Control>,
    gapAfter: Int,
    focused: Int,
    menuIndex: Int?,
    modifier: Modifier = Modifier,
    above: (@Composable () -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color(0x80000000), 1f to Color(0xCC000000))),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, top = if (header != null) 96.dp else 56.dp, bottom = 16.dp)) {
        header?.invoke()
        if (above != null) {
            above()
            Spacer(Modifier.height(TooltipClearance))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (behindLiveSec != null) {
                ControlSlot(controls[0], focused == 0, if (focused == 0) menuIndex else null)
                Spacer(Modifier.width(8.dp))
                LivePill(behindLiveSec, focused = focused == 1)
            } else {
                for (i in 0 until gapAfter) ControlSlot(controls[i], focused == i, if (focused == i) menuIndex else null)
            }
            Spacer(Modifier.width(16.dp))
            if (channel != null) Text(
                channel, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (status != null) {
                if (channel != null) Spacer(Modifier.width(10.dp))
                Text(status, color = Muted, fontSize = 15.sp, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            controls.drop(gapAfter).forEachIndexed { j, c ->
                val i = j + gapAfter
                ControlSlot(c, i == focused, if (i == focused) menuIndex else null, alignEnd = i == controls.lastIndex)
            }
        }
        }
    }
}

@Composable
private fun ControlSlot(c: Control, focused: Boolean, menuIndex: Int?, alignEnd: Boolean = false) {
    Box {
        ControlButton(c, focused)
        when {
            menuIndex != null -> ChoiceMenu(c, menuIndex, alignEnd)
            focused -> Tooltip(if (c.value != null) "${c.label} · ${c.value}" else c.label, alignEnd)
        }
    }
}

@Composable
private fun ControlButton(c: Control, focused: Boolean) {
    val bg by animateColorAsState(if (focused) Focus else Color.Transparent, tween(120), label = "bg")
    val fg by animateColorAsState(
        when { focused -> Bg; !c.enabled -> Color(0x66F2F2EE); else -> Color(0xE6F2F2EE) }, tween(120), label = "fg",
    )
    Box(
        Modifier.padding(horizontal = 2.dp).size(BUTTON_SIZE).background(bg, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Image(c.icon, contentDescription = c.label, colorFilter = ColorFilter.tint(fg), modifier = Modifier.size(18.dp))
        if (c.on) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp).size(4.dp).background(Signal, CircleShape))
    }
}

@Composable
private fun LivePill(behindLiveSec: Int, focused: Boolean) {
    val live = behindLiveSec <= 0
    val bg by animateColorAsState(
        when { focused -> Focus; live -> Color.Transparent; else -> Color(0x26F2F2EE) }, tween(120), label = "pill",
    )
    Box {
        Row(
            Modifier.height(30.dp).background(bg, RoundedCornerShape(15.dp)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(if (live) Signal else Muted, CircleShape))
            Spacer(Modifier.width(7.dp))
            Caps(if (live) t(R.string.live) else "−${behindLiveSec} s", if (focused) Bg else Ink, 15.sp)
        }
        if (focused) Tooltip(if (live) t(R.string.you_are_live) else t(R.string.go_live), alignEnd = false)
    }
}

@Composable
private fun Tooltip(text: String, alignEnd: Boolean) {
    Text(
        text, color = Ink, fontSize = 14.sp, maxLines = 1,
        modifier = Modifier
            .floatAbove(alignEnd)
            .background(Color(0xE6202024), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private fun Modifier.floatAbove(alignEnd: Boolean) = layout { m, constraints ->
    val p = m.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = Int.MAX_VALUE, maxHeight = Int.MAX_VALUE))
    val anchor = BUTTON_SIZE.roundToPx()
    layout(0, 0) { p.place(if (alignEnd) anchor - p.width else 0, -p.height - 8.dp.roundToPx()) }
}

@Composable
private fun ChoiceMenu(c: Control, focused: Int, alignEnd: Boolean) {
    Column(
        Modifier
            .floatAbove(alignEnd)
            .widthIn(min = 160.dp)
            .background(Color(0xF0202024), RoundedCornerShape(6.dp))
            .padding(vertical = 6.dp),
    ) {
        Caps(c.label, Muted, 14.sp, Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        // Long lists (VOD chapters) don't fit the screen: scroll so the focused row stays visible.
        val scroll = rememberScrollState()
        val rowHeight = if (c.choiceImages.isEmpty()) 32.dp else 44.dp
        val rowPx = with(LocalDensity.current) { rowHeight.roundToPx() }
        LaunchedEffect(focused) { scroll.animateScrollTo((focused - 2).coerceAtLeast(0) * rowPx) }
        Column(Modifier.heightIn(max = MENU_MAX_HEIGHT).verticalScroll(scroll)) {
            c.choices.forEachIndexed { i, label ->
                val on = i == focused
                Row(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .widthIn(min = 152.dp)
                        .height(rowHeight)
                        .background(if (on) Color(0x33F2F2EE) else Color.Transparent, RoundedCornerShape(4.dp))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                        if (i == c.selected) Image(Icons.Check, null, colorFilter = ColorFilter.tint(Signal), modifier = Modifier.size(14.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    if (c.choiceImages.isNotEmpty()) {
                        AsyncImage(c.choiceImages.getOrNull(i), null, Modifier.size(30.dp, 40.dp), contentScale = ContentScale.Crop)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(label, color = if (on) Ink else Color(0xCCF2F2EE), fontSize = 14.sp, maxLines = 1)
                }
            }
        }
    }
}

private val MENU_MAX_HEIGHT = 260.dp

/** Material Symbols paths (Apache 2.0), 24-unit viewport. */
internal object Icons {
    private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.White))
        .build()

    val Pause = icon("pause", "M6 19h4V5H6v14zm8-14v14h4V5h-4z")
    val Play = icon("play", "M8 5v14l11-7z")
    val Live = icon("live", "M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z")
    val Sleep = icon("sleep", "M12 3a9 9 0 1 0 9 9c0-.46-.04-.92-.1-1.36a5.39 5.39 0 0 1-4.4 2.26 5.4 5.4 0 0 1-3.14-9.8c-.44-.06-.9-.1-1.36-.1z")
    val Quality = icon("quality", "M19 3H5c-1.11 0-2 .9-2 2v14c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-8 12H9.5v-2h-2v2H6V9h1.5v2.5h2V9H11v6zm2-6h4c.55 0 1 .45 1 1v4c0 .55-.45 1-1 1h-4V9zm1.5 4.5h2v-3h-2v3z")
    val Chat = icon("chat", "M20 2H4c-1.1 0-1.99.9-1.99 2L2 22l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM6 9h12v2H6V9zm8 5H6v-2h8v2zm4-6H6V6h12v2z")
    val TextSize = icon("text", "M2.5 4v3h5v12h3V7h5V4h-13zm19 5h-9v3h3v7h3v-7h3V9z")
    val Headphones = icon("headphones", "M12 3a9 9 0 0 0-9 9v7c0 1.1.9 2 2 2h4v-8H5v-1c0-3.87 3.13-7 7-7s7 3.13 7 7v1h-4v8h4c1.1 0 2-.9 2-2v-7a9 9 0 0 0-9-9z")
    val Stats = icon("stats", "M5 9.2h3V19H5V9.2zM10.6 5h2.8v14h-2.8V5zm5.6 8H19v6h-2.8v-6z")
    val Replay10 = icon("replay10", "M11.99 5V1l-5 5 5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6h-2c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8zm-1.1 11h-.85v-3.26l-1.01.31v-.69l1.77-.63h.09V16zm4.28-1.76c0 .32-.03.6-.1.82s-.17.42-.29.57-.28.26-.45.33-.37.1-.59.1-.41-.03-.59-.1-.33-.18-.46-.33-.23-.34-.3-.57-.11-.5-.11-.82v-.74c0-.32.03-.6.1-.82s.17-.42.29-.57.28-.26.45-.33.37-.1.59-.1.41.03.59.1.33.18.46.33.23.34.3.57.11.5.11.82v.74zm-.85-.86c0-.19-.01-.35-.04-.48s-.07-.23-.12-.31-.11-.14-.19-.17-.16-.05-.25-.05-.18.02-.25.05-.14.09-.19.17-.09.18-.12.31-.04.29-.04.48v.97c0 .19.01.35.04.48s.07.24.12.32.11.14.19.17.16.05.25.05.18-.02.25-.05.14-.09.19-.17.09-.19.11-.32.04-.29.04-.48v-.97z")
    val Forward30 = icon("forward30", "M18 13c0 3.31-2.69 6-6 6s-6-2.69-6-6 2.69-6 6-6v4l5-5-5-5v4c-4.42 0-8 3.58-8 8s3.58 8 8 8 8-3.58 8-8h-2zm-7.46 2.22c-.06.05-.12.09-.2.12s-.17.04-.27.04c-.09 0-.17-.01-.25-.04s-.14-.06-.2-.11-.1-.1-.13-.17-.05-.14-.05-.22h-.85c0 .21.04.39.12.55s.19.28.33.38.29.18.46.23.35.07.53.07c.21 0 .41-.03.6-.08s.34-.14.48-.24.24-.24.32-.39.12-.33.12-.53c0-.23-.06-.44-.18-.61s-.3-.3-.54-.39c.1-.05.2-.1.28-.17s.15-.14.2-.22.1-.16.13-.25.04-.18.04-.27c0-.2-.04-.37-.11-.53s-.17-.28-.3-.38-.28-.18-.46-.23-.37-.08-.59-.08c-.19 0-.38.03-.54.08s-.32.13-.44.23-.23.22-.3.37-.11.3-.11.48h.85c0-.07.02-.14.05-.2s.07-.11.12-.15.11-.07.18-.1.14-.03.22-.03c.1 0 .18.01.25.04s.13.06.18.11.08.11.11.17.04.14.04.22c0 .18-.05.32-.16.43s-.26.16-.48.16h-.43v.66h.45c.11 0 .2.01.29.04s.16.06.22.11.11.12.14.2.05.18.05.29c0 .09-.01.17-.04.24s-.08.11-.13.17zm3.9-3.44c-.18-.07-.37-.1-.59-.1s-.41.03-.59.1-.33.18-.45.33-.23.34-.29.57-.1.5-.1.82v.74c0 .32.04.6.11.82s.17.42.3.57.28.26.46.33.37.1.59.1.41-.03.59-.1.33-.18.45-.33.22-.34.29-.57.1-.5.1-.82v-.74c0-.32-.04-.6-.11-.82s-.17-.42-.3-.57-.29-.26-.46-.33zm.01 2.57c0 .19-.01.35-.04.48s-.06.24-.11.32-.11.14-.19.17-.16.05-.25.05-.18-.02-.25-.05-.14-.09-.19-.17-.09-.19-.12-.32-.04-.29-.04-.48v-.97c0-.19.01-.35.04-.48s.06-.23.12-.31.11-.14.19-.17.16-.05.25-.05.18.02.25.05.14.09.19.17.09.18.12.31.04.29.04.48v.97z")
    val Emote = icon("emote", "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm3.5-11c.83 0 1.5.67 1.5 1.5S16.33 12 15.5 12 14 11.33 14 10.5 14.67 9 15.5 9zm-7 0c.83 0 1.5.67 1.5 1.5S9.33 12 8.5 12 7 11.33 7 10.5 7.67 9 8.5 9zM12 17.5c-2.33 0-4.31-1.46-5.11-3.5h10.22c-.8 2.04-2.78 3.5-5.11 3.5z")
    val Mic = icon("mic", "M12 14c1.66 0 3-1.34 3-3V5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z")
    val Chapters = icon("chapters", "M3 13h2v-2H3v2zm0 4h2v-2H3v2zm0-8h2V7H3v2zm4 4h14v-2H7v2zm0 4h14v-2H7v2zM7 7v2h14V7H7z")
    val Videos = icon("videos", "M4 6H2v14c0 1.1.9 2 2 2h14v-2H4V6zm16-4H8c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-8 12.5v-9l6 4.5-6 4.5z")
    val Pin = icon("pin", "M16 9V4h1c.55 0 1-.45 1-1s-.45-1-1-1H7c-.55 0-1 .45-1 1s.45 1 1 1h1v5c0 1.66-1.34 3-3 3v2h5.97v7l1 1 1-1v-7H19v-2c-1.66 0-3-1.34-3-3z")
    val Pip = icon("pip", "M19 11h-8v6h8v-6zm4 8V4.98C23 3.88 22.1 3 21 3H3c-1.1 0-2 .88-2 1.98V19c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2zm-2 .02H3V4.97h18v14.05z")
    val YouTube = icon("youtube", "M21.58 7.19c-.23-.86-.91-1.54-1.77-1.77C18.25 5 12 5 12 5s-6.25 0-7.81.42c-.86.23-1.54.91-1.77 1.77C2 8.75 2 12 2 12s0 3.25.42 4.81c.23.86.91 1.54 1.77 1.77C5.75 19 12 19 12 19s6.25 0 7.81-.42c.86-.23 1.54-.91 1.77-1.77C22 15.25 22 12 22 12s0-3.25-.42-4.81zM10 15V9l5.2 3-5.2 3z")
    val Check = icon("check", "M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z")
}

private val BUTTON_SIZE = 34.dp
private val TooltipClearance = 38.dp
