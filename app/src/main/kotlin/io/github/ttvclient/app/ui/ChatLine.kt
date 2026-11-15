package io.github.ttvclient.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.ttvclient.app.UiMessage
import io.github.ttvclient.app.image.AnimationBudget
import io.github.ttvclient.app.image.EmoteImage
import io.github.ttvclient.emotes.Segment

// 1.3× line height keeps wrapped lines of one message visibly together; lines holding an emote
// grow on their own to fit the placeholder, so plain-text lines stay tight.
private val ChatTextStyle = TextStyle(color = Color(0xFFEFEFF1), fontSize = 16.sp, lineHeight = 21.sp)
private val EmoteHeight: TextUnit = 24.sp

@Composable
fun ChatLine(message: UiMessage, budget: AnimationBudget, modifier: Modifier = Modifier, scale: Float = 1f) {
    val emoteHeight = EmoteHeight * scale
    val emoteHeightDp = with(LocalDensity.current) { emoteHeight.toDp() }
    val style = remember(scale) {
        ChatTextStyle.copy(fontSize = ChatTextStyle.fontSize * scale, lineHeight = ChatTextStyle.lineHeight * scale)
    }
    // Built once per message (and text size); LazyColumn keys keep this from rerunning on new arrivals.
    val (text, inline) = remember(message, scale) {
        val inline = HashMap<String, InlineTextContent>()
        val nameColor = Color(message.nameColor)
        val annotated = buildAnnotatedString {
            withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.Bold)) { append(message.name) }
            append(if (message.isAction) " " else ": ")
            val bodyStyle = if (message.isAction) SpanStyle(color = nameColor, fontStyle = FontStyle.Italic) else null
            message.segments.forEachIndexed { i, seg ->
                when (seg) {
                    is Segment.Text -> if (bodyStyle != null) withStyle(bodyStyle) { append(seg.text) } else append(seg.text)
                    is Segment.EmoteSegment -> {
                        val id = "e$i"
                        appendInlineContent(id, seg.emote.code)
                        val ratio = maxOf(seg.emote.aspectRatio, seg.overlays.maxOfOrNull { it.aspectRatio } ?: 0f)
                        inline[id] = InlineTextContent(
                            Placeholder(emoteHeight * ratio, emoteHeight, PlaceholderVerticalAlign.TextCenter),
                        ) {
                            EmoteImage(
                                emote = seg.emote,
                                overlays = seg.overlays,
                                height = emoteHeightDp,
                                budget = budget,
                                modifier = Modifier.fillMaxSize().wrapContentSize(),
                            )
                        }
                    }
                }
            }
        }
        annotated to inline
    }
    BasicText(text = text, style = style, inlineContent = inline, modifier = modifier)
}
