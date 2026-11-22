package io.github.ttvclient.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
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
import io.github.ttvclient.chat.HypeTrain
import io.github.ttvclient.chat.TrainKind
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

private val Gold = Color(0xFFE8B84A)

/**
 * A hype train in two short lines: level (it bumps when it changes), and a thin progress bar.
 * Gold only for a golden train; the clock turns [Signal] in the last minute (a warning).
 */
@Composable
internal fun TrainCard(t: HypeTrain, scale: Float, modifier: Modifier = Modifier) {
    val left = secondsLeft(t.expiresAtMs, !t.ended)
    val share = if (t.ended) 1f else if (t.goal > 0) (t.value.toFloat() / t.goal).coerceIn(0f, 1f) else 0f
    val accent = if (t.golden) Gold else Focus
    val bump = remember { Animatable(1f) }
    LaunchedEffect(t.level) {
        if (bump.value == 1f && t.level == 1) return@LaunchedEffect
        bump.snapTo(1.35f)
        bump.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 220f))
    }
    Column(modifier.fillMaxWidth().background(PanelRaised, CardShape).padding(horizontal = 10.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Nivel ${t.level}", Modifier.graphicsLayer { scaleX = bump.value; scaleY = bump.value; transformOrigin = TransformOrigin(0f, 0.5f) },
                color = accent, fontWeight = FontWeight.Bold, fontSize = 15.sp * scale,
            )
            Caps(when { t.golden -> "Tren dorado"; t.kind == TrainKind.TREASURE -> "Tren del tesoro"; else -> "Tren de hype" }, Muted, 11.sp * scale, Modifier.weight(1f).padding(start = 8.dp))
            if (t.ended) Text("Terminó", color = Muted, fontSize = 12.sp * scale)
            else left?.let { Text(clock(it), color = if (it < 60) Signal else Ink, fontSize = 13.sp * scale, fontWeight = FontWeight.SemiBold) }
        }
        Spacer(Modifier.height(3.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.08f))) {
            Box(Modifier.fillMaxWidth(share).height(4.dp).background(accent))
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
