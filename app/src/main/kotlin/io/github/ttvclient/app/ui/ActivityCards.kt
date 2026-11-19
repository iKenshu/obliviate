package io.github.ttvclient.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.ttvclient.chat.Poll
import io.github.ttvclient.chat.Prediction
import io.github.ttvclient.chat.PredictionStatus
import kotlinx.coroutines.delay
import java.util.Locale

private val CardShape = RoundedCornerShape(4.dp)

/** Seconds left until [endsAtMs], ticking once a second; null when unknown or not [running]. */
@Composable
private fun secondsLeft(endsAtMs: Long?, running: Boolean): Long? {
    if (endsAtMs == null || !running) return null
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endsAtMs) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    return ((endsAtMs - now) / 1000).coerceAtLeast(0)
}

private fun clock(s: Long) = String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)

/** A channel poll: each choice with its share of the votes. Informational; it never takes focus. */
@Composable
internal fun PollCard(poll: Poll, scale: Float, modifier: Modifier = Modifier) {
    val left = secondsLeft(poll.endsAtMs, !poll.finished)
    val total = poll.totalVotes
    val top = poll.choices.maxOfOrNull { it.votes } ?: 0
    Column(modifier.fillMaxWidth().background(PanelRaised, CardShape).padding(horizontal = 10.dp, vertical = 8.dp)) {
        CardHeader("Encuesta", if (poll.finished) "Terminó" else left?.let { clock(it) }.orEmpty(), scale)
        Text(poll.title, color = Ink, fontSize = 14.sp * scale, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        poll.choices.take(5).forEach { c ->
            val share = if (total > 0) c.votes.toFloat() / total else 0f
            Option(c.title, "${(share * 100).toInt()}%", share, leading = poll.finished && c.votes == top && top > 0, scale)
        }
        Text(
            "${viewers(total.toInt())} votos", Modifier.padding(top = 2.dp),
            color = Muted, fontSize = 12.sp * scale,
        )
    }
}

/** A channel prediction: the outcomes with their share of the points, and the winner once resolved. */
@Composable
internal fun PredictionCard(p: Prediction, scale: Float, modifier: Modifier = Modifier) {
    val left = secondsLeft(p.locksAtMs, p.status == PredictionStatus.ACTIVE)
    val total = p.totalPoints
    val status = when (p.status) {
        PredictionStatus.ACTIVE -> left?.let { "Abierta · ${clock(it)}" } ?: "Abierta"
        PredictionStatus.LOCKED -> "Cerrada"
        PredictionStatus.RESOLVED -> "Resultado"
        PredictionStatus.CANCELED -> ""
    }
    Column(modifier.fillMaxWidth().background(PanelRaised, CardShape).padding(horizontal = 10.dp, vertical = 8.dp)) {
        CardHeader("Predicción", status, scale)
        Text(p.title, color = Ink, fontSize = 14.sp * scale, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        p.outcomes.take(5).forEach { o ->
            val share = if (total > 0) o.points.toFloat() / total else 0f
            val won = p.status == PredictionStatus.RESOLVED && o.id == p.winningOutcomeId
            Option(
                title = (if (won) "✓ " else "") + o.title,
                value = "${(share * 100).toInt()}% · ${viewers(o.points.toInt())} pts",
                share = share,
                leading = won || (p.status != PredictionStatus.RESOLVED && o.points == p.outcomes.maxOf { it.points } && total > 0),
                scale = scale,
            )
        }
    }
}

@Composable
private fun CardHeader(label: String, status: String, scale: Float) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Caps(label, Muted, 12.sp * scale, Modifier.weight(1f))
        if (status.isNotEmpty()) Text(status, color = Muted, fontSize = 12.sp * scale)
    }
}

/** One answer: name and value on a line, a thin bar under it. The leader is lavender, the rest muted. */
@Composable
private fun Option(title: String, value: String, share: Float, leading: Boolean, scale: Float) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(title, Modifier.weight(1f), color = Ink, fontSize = 13.sp * scale, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            Text(value, color = if (leading) Ink else Muted, fontSize = 13.sp * scale, fontWeight = if (leading) FontWeight.SemiBold else FontWeight.Normal)
        }
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.08f))) {
            Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).height(4.dp).background(if (leading) Focus else Muted))
        }
    }
}
