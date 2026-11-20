package io.github.ttvclient.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Placeholders shown while a list loads, shaped like the cards that replace them so the layout
// doesn't jump. One alpha pulse per skeleton, read in the draw phase: no recomposition, no shader.

@Composable
private fun rememberPulse(): State<Float> =
    rememberInfiniteTransition(label = "skeleton").animateFloat(
        initialValue = 0.45f, targetValue = 1f, label = "pulse",
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
    )

@Composable
private fun Block(pulse: State<Float>, modifier: Modifier) {
    Box(modifier.graphicsLayer { alpha = pulse.value }.background(PanelRaised))
}

@Composable
private fun Bars(pulse: State<Float>, lines: Int) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Block(pulse, Modifier.fillMaxWidth(0.55f).height(16.dp).clip(RoundedCornerShape(3.dp)))
        repeat(lines) { Block(pulse, Modifier.fillMaxWidth(if (it == 0) 0.35f else 0.8f).height(12.dp).clip(RoundedCornerShape(3.dp))) }
    }
}

@Composable
private fun SkeletonCard(pulse: State<Float>, radius: Dp, modifier: Modifier, thumb: Modifier, lines: Int) {
    val shape = RoundedCornerShape(radius)
    Column(modifier.clip(shape).background(Panel)) {
        Block(pulse, thumb.fillMaxWidth())
        if (lines > 0) Bars(pulse, lines)
    }
}

/** [rows] x [columns] cards, [thumbAspect] wide-to-tall thumbnails, [lines] of text under each. */
@Composable
internal fun SkeletonGrid(
    columns: Int, rows: Int, hGap: Dp, vGap: Dp, thumbAspect: Float, radius: Dp, lines: Int = 2, modifier: Modifier = Modifier,
) {
    val pulse = rememberPulse()
    Column(modifier.fillMaxSize().padding(top = 8.dp, start = 4.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(vGap)) {
        repeat(rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(hGap)) {
                repeat(columns) { SkeletonCard(pulse, radius, Modifier.weight(1f), Modifier.aspectRatio(thumbAspect), lines) }
            }
        }
    }
}

/** Home while the followed list loads: the lead row (one big card, two stacked) and a row of regular ones. */
@Composable
internal fun HomeSkeleton(leadHeight: Dp) {
    val pulse = rememberPulse()
    Column(verticalArrangement = Arrangement.spacedBy(32.dp)) {
        Row(Modifier.fillMaxWidth().height(leadHeight), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            SkeletonCard(pulse, 8.dp, Modifier.weight(2f).fillMaxHeight(), Modifier.weight(1f), 2)
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                repeat(2) { SkeletonCard(pulse, 8.dp, Modifier.weight(1f).fillMaxWidth(), Modifier.weight(1f), 1) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            repeat(3) { SkeletonCard(pulse, 8.dp, Modifier.weight(1f), Modifier.aspectRatio(16f / 9f), 2) }
        }
        Spacer(Modifier.height(1.dp))
    }
}

/** Search while a query runs: rows shaped like [ResultRow] (avatar, name, subtitle). */
@Composable
internal fun SearchSkeleton() {
    val pulse = rememberPulse()
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(5) {
            Row(
                Modifier.width(760.dp).clip(RoundedCornerShape(4.dp)).background(Panel).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Block(pulse, Modifier.size(52.dp).clip(CircleShape))
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Block(pulse, Modifier.width(180.dp).height(18.dp).clip(RoundedCornerShape(3.dp)))
                    Block(pulse, Modifier.width(280.dp).height(13.dp).clip(RoundedCornerShape(3.dp)))
                }
            }
        }
    }
}

/** Login while the device code is requested: title, instructions and the code panel, as [CodePanel] lays them out. */
@Composable
internal fun LoginSkeleton() {
    val pulse = rememberPulse()
    Column {
        Block(pulse, Modifier.width(520.dp).height(36.dp).clip(RoundedCornerShape(3.dp)))
        Spacer(Modifier.height(14.dp))
        Block(pulse, Modifier.width(640.dp).height(16.dp).clip(RoundedCornerShape(3.dp)))
        Spacer(Modifier.height(20.dp))
        Block(pulse, Modifier.width(520.dp).height(120.dp).clip(RoundedCornerShape(4.dp)))
    }
}
