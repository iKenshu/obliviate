package io.github.ttvclient.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.ttvclient.app.TtvApp
import io.github.ttvclient.app.image.ChatImage
import io.github.ttvclient.chat.ChatLinks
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
private val BadgeHeight: TextUnit = 18.sp

@Composable
fun ChatLine(message: UiMessage, budget: AnimationBudget, modifier: Modifier = Modifier, scale: Float = 1f) {
    val emoteHeight = EmoteHeight * scale
    val badgeHeight = BadgeHeight * scale
    val badgeHeightDp = with(LocalDensity.current) { badgeHeight.toDp() }
    val emoteHeightDp = with(LocalDensity.current) { emoteHeight.toDp() }
    val style = remember(scale) {
        ChatTextStyle.copy(fontSize = ChatTextStyle.fontSize * scale, lineHeight = ChatTextStyle.lineHeight * scale)
    }
    // Built once per message (and text size); LazyColumn keys keep this from rerunning on new arrivals.
    val (text, inline) = remember(message, scale, badgeHeight) {
        val inline = HashMap<String, InlineTextContent>()
        val nameColor = Color(message.nameColor)
        val annotated = buildAnnotatedString {
            message.badges.forEachIndexed { i, badge ->
                val id = "b$i"
                appendInlineContent(id, badge.code)
                append(' ')
                inline[id] = InlineTextContent(
                    Placeholder(badgeHeight, badgeHeight, PlaceholderVerticalAlign.TextCenter),
                ) { EmoteImage(emote = badge, height = badgeHeightDp, budget = null, modifier = Modifier.fillMaxSize().wrapContentSize()) }
            }
            withStyle(SpanStyle(color = nameColor, fontWeight = FontWeight.Bold)) { append(message.name) }
            append(if (message.isAction) " " else ": ")
            val bodyStyle = if (message.isAction) SpanStyle(color = nameColor, fontStyle = FontStyle.Italic) else null
            message.segments.forEachIndexed { i, seg ->
                when (seg) {
                    is Segment.Text -> appendWithLinks(seg.text, bodyStyle)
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
    val highlight = message.highlight
    if (highlight == null && message.gifUrls.isEmpty() && message.previewUrl == null) {
        BasicText(text = text, style = style, inlineContent = inline, modifier = modifier)
        return
    }
    val hasBody = message.segments.isNotEmpty()
    Column(if (highlight != null) modifier.highlighted(Color(highlight.accent)) else modifier) {
        if (highlight != null) {
            val labelStyle = remember(highlight.accent, scale) {
                TextStyle(
                    color = lerp(Color(highlight.accent), Color.White, 0.4f),
                    fontSize = 13.sp * scale,
                    lineHeight = 17.sp * scale,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            val hasMore = hasBody || highlight.detail != null
            BasicText(highlight.label, style = labelStyle, modifier = if (hasMore) Modifier.padding(bottom = 2.dp) else Modifier)
            highlight.detail?.let { detail ->
                val detailStyle = remember(scale) {
                    TextStyle(color = Color(0xFFB9BAC4), fontSize = 12.sp * scale, lineHeight = 16.sp * scale)
                }
                BasicText(detail, style = detailStyle, modifier = if (hasBody) Modifier.padding(bottom = 2.dp) else Modifier)
            }
        }
        // Gifts and raids usually come without a message: then the label is the whole line.
        if (hasBody || highlight == null) BasicText(text = text, style = style, inlineContent = inline)
        message.gifUrls.forEach { url ->
            ChatImage(
                url = url,
                maxWidth = GifMaxWidth * scale,
                height = GifHeight * scale,
                budget = budget,
                description = "GIF",
                modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(4.dp)),
            )
        }
        message.previewUrl?.let { LinkPreviewCard(it, budget, scale) }
    }
}

private val LinkColor = Color(0xFFBF94FF)

/**
 * Tinted background and a 3 dp accent bar on the left, drawn in one pass behind the content:
 * no extra layout nodes or intrinsic measurement, which matters on low-end TVs.
 */
private fun Modifier.highlighted(accent: Color): Modifier {
    val background = accent.copy(alpha = 0.14f)
    return drawBehind {
        drawRect(background)
        drawRect(accent, size = Size(3.dp.toPx(), size.height))
    }.padding(start = 9.dp, top = 4.dp, end = 6.dp, bottom = 4.dp)
}
private val GifHeight = 96.dp
private val GifMaxWidth = 220.dp

private fun AnnotatedString.Builder.appendWithLinks(text: String, bodyStyle: SpanStyle?) {
    var pos = 0
    for (link in ChatLinks.find(text)) {
        appendStyled(text.substring(pos, link.start), bodyStyle)
        withStyle(SpanStyle(color = LinkColor, textDecoration = TextDecoration.Underline)) {
            append(text.substring(link.start, link.endExclusive))
        }
        pos = link.endExclusive
    }
    appendStyled(text.substring(pos), bodyStyle)
}

private fun AnnotatedString.Builder.appendStyled(text: String, style: SpanStyle?) {
    if (text.isEmpty()) return
    if (style != null) withStyle(style) { append(text) } else append(text)
}

/**
 * Minimal link preview: the image for image/Gyazo links, otherwise host + page title with a
 * small thumbnail. Nothing is drawn until the link resolves, and links that yield neither a
 * title nor an image stay text-only.
 */
@Composable
private fun LinkPreviewCard(url: String, budget: AnimationBudget, scale: Float) {
    val previews = (LocalContext.current.applicationContext as TtvApp).linkPreviews
    val meta by produceState(previews.cached(url), url) { value = previews.resolve(url) }
    val m = meta ?: return
    if (m.title == null && m.imageUrl == null) return
    val imageOnly = m.title == null
    Row(
        modifier = Modifier
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF1C1D22))
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        m.imageUrl?.let { img ->
            ChatImage(
                url = img,
                maxWidth = (if (imageOnly) GifMaxWidth else 88.dp) * scale,
                height = (if (imageOnly) GifHeight else 50.dp) * scale,
                budget = budget,
                description = m.title ?: m.host,
                modifier = Modifier.clip(RoundedCornerShape(4.dp)),
            )
        }
        if (!imageOnly) {
            Column(Modifier.padding(start = if (m.imageUrl != null) 8.dp else 0.dp).widthIn(max = 260.dp * scale)) {
                BasicText(
                    m.host,
                    style = TextStyle(color = Color(0xFF9A9CA6), fontSize = 12.sp * scale),
                    maxLines = 1,
                )
                BasicText(
                    m.title!!,
                    style = TextStyle(color = Color(0xFFEFEFF1), fontSize = 14.sp * scale, fontWeight = FontWeight.SemiBold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
